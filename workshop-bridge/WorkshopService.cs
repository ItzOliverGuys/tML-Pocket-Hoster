using System.Buffers;
using System.Diagnostics;
using System.IO.Compression;
using System.Security.Cryptography;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using SteamKit2;
using SteamKit2.CDN;
using SteamKit2.Internal;

namespace PocketHoster.Workshop;

internal sealed record WorkshopQuery(
    uint AppId,
    string Sort,
    uint Page,
    uint PageSize,
    string? Search = null,
    string? Category = null,
    string? Version = null,
    uint Days = 90);

internal static class WorkshopService
{
    private const long MaximumFileSize = 2048L * 1024 * 1024;
    private static readonly HashSet<uint> SupportedApps = [105600, 1281930];
    private static readonly Regex CompactNonWord = new(@"[^\p{L}\p{N}]+", RegexOptions.Compiled);
    private static readonly HashSet<string> VersionTags = new(StringComparer.OrdinalIgnoreCase)
        { "1.3", "1.4.3", "1.4.4", "1.4.4-Transitive" };
    private static readonly HashSet<string> SideTags = new(StringComparer.OrdinalIgnoreCase)
        { "Both", "Client", "Server", "NoSync" };

    private static readonly Dictionary<string, uint> SortTypes = new(StringComparer.OrdinalIgnoreCase)
    {
        ["popular"] = 3,
        ["highestRated"] = 0,
        ["newest"] = 1,
        ["updated"] = 19,
        ["subscriptions"] = 12,
    };

    internal static CPublishedFile_QueryFiles_Request BuildQueryRequest(WorkshopQuery query)
    {
        if (!SupportedApps.Contains(query.AppId))
            throw new ArgumentOutOfRangeException(nameof(query.AppId), "Unsupported Steam Workshop AppId");
        var queryType = SortTypes.GetValueOrDefault(query.Sort, 3u);
        var hasSearch = !string.IsNullOrWhiteSpace(query.Search);

        var request = new CPublishedFile_QueryFiles_Request
        {
            query_type = (hasSearch && query.Sort == "popular") ? 12u : queryType,
            days = hasSearch ? 0u : query.Days,
            page = Math.Clamp(query.Page, 1u, 10000u),
            numperpage = Math.Clamp(query.PageSize, 1u, 30u),
            creator_appid = query.AppId,
            appid = query.AppId,
            filetype = 0,
            return_vote_data = true,
            return_tags = true,
            return_kv_tags = true,
            return_previews = true,
            return_metadata = true,
            return_short_description = true,
            search_text = query.Search?.Trim() ?? "",
        };

        // Terraria (App 105600) uses union-of-tags groups; tModLoader (App 1281930) intersects
        // the version tag ("1.4.4") with the selected category tag ("Utilities", "Server", "Library").
        string[]? terrariaGroup = (query.AppId, query.Category) switch
        {
            (105600, "@terraria-packs") => [
                "From Terraria Mods", "Popular Culture", "Fun/Silly", "Music",
                "Language/Translations", "High Resolution", "Overhaul", "Tweaks", "Other Packs",
            ],
            (105600, "@terraria-worlds") => [
                "Adventure Worlds", "Golf Worlds", "All Items Worlds", "Starter Worlds",
                "Journey Worlds", "Classic Worlds", "Expert Worlds", "Master Worlds",
                "Challenge Worlds", "Corruption Worlds", "Crimson Worlds",
                "Small Worlds", "Medium Worlds", "Large Worlds", "Other Worlds",
            ],
            _ => null,
        };

        if (terrariaGroup is not null)
        {
            request.match_all_tags = false;
            request.requiredtags.AddRange(terrariaGroup);
        }
        else
        {
            request.match_all_tags = true;
            var normalizedCategory = (query.AppId, query.Category?.Trim()) switch
            {
                (1281930, "@server-plugins") => "Utilities",
                (_, var cat) => cat,
            };
            if (!string.IsNullOrWhiteSpace(normalizedCategory))
            {
                request.requiredtags.Add(normalizedCategory);
            }
            if (query.AppId == 1281930 && !string.IsNullOrWhiteSpace(query.Version))
            {
                request.requiredtags.Add(query.Version.Trim());
            }
        }

        return request;
    }

    private static double SearchRelevanceScore(PublishedFileDetails item, string term, string compactTerm, string[] tokens)
    {
        var rawTitle = (item.title ?? "").ToLowerInvariant().Trim();
        var compactTitle = CompactNonWord.Replace(rawTitle, "");
        var internalName = (item.kvtags?.FirstOrDefault(t => string.Equals(t.key, "name", StringComparison.OrdinalIgnoreCase))?.value ?? "")
            .ToLowerInvariant().Trim();
        var compactInternal = CompactNonWord.Replace(internalName, "");

        double titleScore = 0.0;
        if (rawTitle == term || (compactTerm.Length > 0 && (compactTitle == compactTerm || compactInternal == compactTerm)))
            titleScore = 50.0;
        else if (compactTerm.Length > 0 && (compactTitle.StartsWith(compactTerm, StringComparison.Ordinal) || rawTitle.StartsWith(term, StringComparison.Ordinal) || compactInternal.StartsWith(compactTerm, StringComparison.Ordinal)))
            titleScore = 40.0;
        else if (tokens.Length > 0 && tokens.All(tok => rawTitle.Contains(tok, StringComparison.Ordinal)))
            titleScore = 30.0;
        else if (compactTerm.Length > 0 && (compactTitle.Contains(compactTerm, StringComparison.Ordinal) || compactInternal.Contains(compactTerm, StringComparison.Ordinal)))
            titleScore = 20.0;

        return titleScore + Math.Log(1.0 + item.subscriptions) * 3.5 + Math.Log(1.0 + (item.vote_data?.votes_up ?? 0)) * 1.5;
    }

    internal static async Task<JsonObject> QueryAsync(SteamClient client, WorkshopQuery query, CancellationToken ct)
    {
        var unified = client.GetHandler<SteamUnifiedMessages>() ?? throw new IOException("SteamUnifiedMessages unavailable");
        var service = unified.CreateService<PublishedFile>();
        var hasSearch = !string.IsNullOrWhiteSpace(query.Search);

        if (hasSearch && query.Sort == "popular" && query.Page == 1)
        {
            var subReq = BuildQueryRequest(query with { PageSize = 25 });
            subReq.query_type = 12u;
            subReq.days = 0u;
            var textReq = BuildQueryRequest(query with { PageSize = 25 });
            textReq.query_type = 11u;
            textReq.days = 0u;

            var subTask = service.QueryFiles(subReq).ToTask().WaitAsync(ct);
            var textTask = service.QueryFiles(textReq).ToTask().WaitAsync(ct);
            await Task.WhenAll(subTask, textTask);

            var subResp = subTask.Result;
            var textResp = textTask.Result;
            if (subResp.Result != EResult.OK && textResp.Result != EResult.OK)
                throw new IOException($"Steam Workshop query failed: {subResp.Result}");

            var merged = new Dictionary<ulong, PublishedFileDetails>();
            if (subResp.Result == EResult.OK)
                foreach (var d in subResp.Body.publishedfiledetails) merged.TryAdd(d.publishedfileid, d);
            if (textResp.Result == EResult.OK)
                foreach (var d in textResp.Body.publishedfiledetails) merged.TryAdd(d.publishedfileid, d);

            var term = query.Search!.Trim().ToLowerInvariant();
            var compactTerm = CompactNonWord.Replace(term, "");
            var tokens = term.Split(' ', StringSplitOptions.RemoveEmptyEntries);
            var ranked = merged.Values
                .OrderByDescending(d => SearchRelevanceScore(d, term, compactTerm, tokens))
                .ThenByDescending(d => d.subscriptions)
                .ToList();

            var items = new JsonArray();
            foreach (var item in ranked) items.Add(MapItem(query.AppId, item));

            var total = Math.Max(
                subResp.Result == EResult.OK ? subResp.Body.total : 0u,
                textResp.Result == EResult.OK ? textResp.Body.total : 0u);
            return new JsonObject
            {
                ["appId"] = query.AppId,
                ["items"] = items,
                ["total"] = total,
            };
        }

        var response = await service.QueryFiles(BuildQueryRequest(query)).ToTask().WaitAsync(ct);
        if (response.Result != EResult.OK)
            throw new IOException($"Steam Workshop query failed: {response.Result}");

        var outItems = new JsonArray();
        foreach (var item in response.Body.publishedfiledetails)
            outItems.Add(MapItem(query.AppId, item));

        return new JsonObject
        {
            ["appId"] = query.AppId,
            ["items"] = outItems,
            ["total"] = response.Body.total,
        };
    }

    internal static async Task<JsonObject> DetailsAsync(SteamClient client, uint appId, ulong publishedFileId, CancellationToken ct) =>
        MapItem(appId, await GetDetailsAsync(client, appId, publishedFileId, ct));

    internal static async Task<JsonObject> BatchDetailsAsync(
        SteamClient client,
        uint appId,
        IReadOnlyList<ulong> publishedFileIds,
        CancellationToken ct)
    {
        if (!SupportedApps.Contains(appId))
            throw new ArgumentOutOfRangeException(nameof(appId), "Unsupported Steam Workshop AppId");
        var outItems = new JsonArray();
        var ids = publishedFileIds.Where(id => id != 0).Distinct().Take(64).ToList();
        if (ids.Count > 0)
        {
            var unified = client.GetHandler<SteamUnifiedMessages>() ?? throw new IOException("SteamUnifiedMessages unavailable");
            var service = unified.CreateService<PublishedFile>();
            var request = new CPublishedFile_GetDetails_Request
            {
                appid = appId,
                includeadditionalpreviews = false,
                includechildren = true,
                includekvtags = true,
                includemetadata = true,
                includevotes = false,
                short_description = true,
            };
            foreach (var id in ids) request.publishedfileids.Add(id);
            var response = await service.GetDetails(request).ToTask().WaitAsync(ct);
            if (response.Result != EResult.OK)
                throw new IOException($"Steam BatchDetails failed: {response.Result}");
            foreach (var item in response.Body.publishedfiledetails)
            {
                if (item.result == (uint)EResult.OK && !item.banned)
                    outItems.Add(MapItem(appId, item));
            }
        }
        return new JsonObject
        {
            ["appId"] = appId,
            ["items"] = outItems,
        };
    }

    internal static async Task<JsonObject?> FindModAsync(SteamClient client, string internalName, CancellationToken ct)
    {
        var unified = client.GetHandler<SteamUnifiedMessages>() ?? throw new IOException("SteamUnifiedMessages unavailable");
        var service = unified.CreateService<PublishedFile>();
        var request = new CPublishedFile_QueryFiles_Request
        {
            appid = 1281930,
            creator_appid = 1281930,
            page = 1,
            numperpage = 3,
            filetype = 0,
            return_details = true,
            return_kv_tags = true,
            return_metadata = true,
            return_previews = true,
            return_vote_data = true,
        };
        request.required_kv_tags.Add(new() { key = "name", value = internalName.Trim() });
        var response = await service.QueryFiles(request).ToTask().WaitAsync(ct);
        if (response.Result != EResult.OK)
            throw new IOException($"Steam lookup failed: {response.Result}");
        var match = response.Body.publishedfiledetails.FirstOrDefault(d =>
            !d.banned && d.kvtags.Any(kv => kv.key == "name" && string.Equals(kv.value, internalName.Trim(), StringComparison.OrdinalIgnoreCase)));
        if (match is null) return null;
        var full = await GetDetailsAsync(client, 1281930, match.publishedfileid, ct);
        return MapItem(1281930, full);
    }

    private static async Task<PublishedFileDetails> GetDetailsAsync(SteamClient client, uint appId, ulong publishedFileId, CancellationToken ct)
    {
        if (!SupportedApps.Contains(appId))
            throw new ArgumentOutOfRangeException(nameof(appId), "Unsupported Steam Workshop AppId");
        var unified = client.GetHandler<SteamUnifiedMessages>() ?? throw new IOException("SteamUnifiedMessages unavailable");
        var service = unified.CreateService<PublishedFile>();
        var request = new CPublishedFile_GetDetails_Request
        {
            appid = appId,
            includeadditionalpreviews = true,
            includechildren = true,
            includekvtags = true,
            includemetadata = true,
            includevotes = true,
            short_description = false,
        };
        request.publishedfileids.Add(publishedFileId);
        var response = await service.GetDetails(request).ToTask().WaitAsync(ct);
        if (response.Result != EResult.OK)
            throw new IOException($"Steam GetDetails failed: {response.Result}");
        var item = response.Body.publishedfiledetails.SingleOrDefault()
            ?? throw new IOException("Steam returned no item for this Workshop ID");
        if ((EResult)item.result != EResult.OK)
            throw new IOException($"Workshop item unavailable: {(EResult)item.result}");
        return item;
    }

    internal static async Task<JsonObject> DownloadAsync(
        SteamClient client,
        uint appId,
        ulong publishedFileId,
        string downloadDir,
        Action<string, int> progress,
        CancellationToken ct)
    {
        Directory.CreateDirectory(downloadDir);
        var outputFile = Path.Combine(downloadDir, "content.bin");

        long lastProgressMs = 0;
        int lastProgressPct = -1;
        var progressClock = Stopwatch.StartNew();
        void EmitProgress(string msg, int pct, bool force = false)
        {
            long now = progressClock.ElapsedMilliseconds;
            if (!force && pct == lastProgressPct && now - lastProgressMs < 250)
                return;
            if (!force && now - lastProgressMs < 180)
                return;
            lastProgressMs = now;
            lastProgressPct = pct;
            progress(msg, pct);
        }

        EmitProgress("Fetching Steam Workshop item details...", 5, force: true);
        var detail = await GetDetailsAsync(client, appId, publishedFileId, ct);

        long transferred;
        if (!string.IsNullOrWhiteSpace(detail.file_url))
        {
            if (detail.file_size > (ulong)MaximumFileSize)
                throw new InvalidDataException("Workshop item exceeds 2 GB limit");
            EmitProgress("Downloading Workshop file...", 10, force: true);
            transferred = await DownloadDirectHttpAsync(detail.file_url, outputFile, (long)detail.file_size, (m, p) => EmitProgress(m, p), ct);
        }
        else if (detail.hcontent_file != 0)
        {
            EmitProgress("Fetching Steam UGC depot manifest...", 12, force: true);
            (transferred, outputFile) = await DownloadManifestContentAsync(
                client, appId, detail.hcontent_file, downloadDir, outputFile, (m, p) => EmitProgress(m, p), ct);
        }
        else
        {
            throw new IOException("Workshop item has no downloadable content payload");
        }

        EmitProgress("Download complete, installing...", 96, force: true);
        return new JsonObject
        {
            ["appId"] = appId,
            ["id"] = publishedFileId.ToString(),
            ["title"] = detail.title ?? "",
            ["fileName"] = detail.filename ?? "",
            ["downloadedBytes"] = transferred,
            ["file"] = outputFile,
        };
    }

    private static bool IsAllowedSteamDownloadUri(Uri uri)
    {
        if (!uri.IsAbsoluteUri || !uri.Scheme.Equals(Uri.UriSchemeHttps, StringComparison.OrdinalIgnoreCase))
            return false;
        if (!string.IsNullOrEmpty(uri.UserInfo))
            return false;
        var host = uri.Host.ToLowerInvariant();
        return host == "steamusercontent.com"
            || host.EndsWith(".steamusercontent.com", StringComparison.Ordinal)
            || host == "steamstatic.com"
            || host.EndsWith(".steamstatic.com", StringComparison.Ordinal)
            || host == "steampowered.com"
            || host.EndsWith(".steampowered.com", StringComparison.Ordinal)
            || host == "steamcdn-a.akamaihd.net"
            || host == "steamuserimages-a.akamaihd.net"
            || host == "steamusercontent-a.akamaihd.net";
    }

    private static async Task<long> DownloadDirectHttpAsync(
        string url,
        string destination,
        long expectedSize,
        Action<string, int> progress,
        CancellationToken ct)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var currentUri) || !IsAllowedSteamDownloadUri(currentUri))
            throw new InvalidDataException($"Refused Workshop download URL outside Steam HTTPS hosts: {url}");

        using var handler = new HttpClientHandler { AllowAutoRedirect = false };
        using var http = new HttpClient(handler) { Timeout = TimeSpan.FromMinutes(20) };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("tML-Pocket-Hoster/0.7");

        HttpResponseMessage? resp = null;
        try
        {
            for (int hop = 0; hop <= 5; hop++)
            {
                if (!IsAllowedSteamDownloadUri(currentUri))
                    throw new InvalidDataException($"Refused redirect to non-Steam or insecure URL: {currentUri.Host}");

                resp?.Dispose();
                resp = await http.GetAsync(currentUri, HttpCompletionOption.ResponseHeadersRead, ct);
                int status = (int)resp.StatusCode;
                if (status is 301 or 302 or 303 or 307 or 308)
                {
                    var location = resp.Headers.Location
                        ?? throw new IOException("Workshop redirect missing Location header");
                    currentUri = location.IsAbsoluteUri ? location : new Uri(currentUri, location);
                    continue;
                }
                break;
            }

            if (resp is null)
                throw new IOException("Workshop download failed: no HTTP response");
            if ((int)resp.StatusCode is 301 or 302 or 303 or 307 or 308)
                throw new IOException("Too many redirects while downloading Workshop item");

            resp.EnsureSuccessStatusCode();
            var contentLen = resp.Content.Headers.ContentLength;
            if (contentLen.HasValue && contentLen.Value > MaximumFileSize)
                throw new InvalidDataException("Workshop download Content-Length exceeds 2 GB limit");

            var total = contentLen ?? expectedSize;
            await using var input = await resp.Content.ReadAsStreamAsync(ct);
            long received = 0;
            try
            {
                await using var output = File.Create(destination);
                var buffer = new byte[64 * 1024];
                while (true)
                {
                    int read = await input.ReadAsync(buffer, ct);
                    if (read == 0) break;
                    received += read;
                    if (received > MaximumFileSize)
                        throw new InvalidDataException("Workshop download stream exceeded 2 GB limit");
                    await output.WriteAsync(buffer.AsMemory(0, read), ct);
                    if (total > 0)
                    {
                        int pct = Math.Clamp((int)(10 + (received * 85L / total)), 10, 95);
                        progress($"Downloading... {received / (1024 * 1024.0):F1} / {total / (1024 * 1024.0):F1} MB", pct);
                    }
                }
            }
            catch
            {
                try { if (File.Exists(destination)) File.Delete(destination); } catch { /* ignore */ }
                throw;
            }
            return received;
        }
        finally
        {
            resp?.Dispose();
        }
    }

    private static async Task<(long Transferred, string OutputPath)> DownloadManifestContentAsync(
        SteamClient client,
        uint appId,
        ulong manifestId,
        string downloadDir,
        string defaultZipDestination,
        Action<string, int> progress,
        CancellationToken ct)
    {
        var apps = client.GetHandler<SteamApps>() ?? throw new IOException("SteamApps handler unavailable");
        var access = await apps.PICSGetAccessTokens(appId, null).ToTask().WaitAsync(ct);
        var product = await apps.PICSGetProductInfo(
            new SteamApps.PICSRequest(appId, access.AppTokens.GetValueOrDefault(appId)), null).ToTask().WaitAsync(ct);
        var info = product.Results?.SelectMany(r => r.Apps).FirstOrDefault(p => p.Key == appId).Value;
        var depot = info?.KeyValues["depots"]["workshopdepot"].AsUnsignedInteger() ?? 0;
        if (depot == 0) depot = appId;

        var content = client.GetHandler<SteamContent>() ?? throw new IOException("SteamContent handler unavailable");
        var key = await apps.GetDepotDecryptionKey(depot, appId).ToTask().WaitAsync(ct);
        if (key.Result != EResult.OK)
            throw new IOException($"Steam depot key denied: {key.Result}");
        var code = await content.GetManifestRequestCode(depot, appId, manifestId).WaitAsync(ct);
        if (code == 0)
            throw new IOException("Steam denied manifest access code");

        var servers = await SteamCdnPool.CreateAsync(client, appId, ct);
        using var cdn = new Client(client);
        var manifest = await servers.FetchAsync(depot,
            (server, auth) => cdn.DownloadManifestAsync(depot, manifestId, code, server, key.DepotKey, cdnAuthToken: auth), ct);

        var allFiles = manifest.Files?.Where(f => !f.Flags.HasFlag(EDepotFileFlag.Directory)).ToArray()
            ?? throw new InvalidDataException("Steam Workshop manifest contains no files");
        if (allFiles.Length is 0 or > 20_000)
            throw new InvalidDataException("Invalid file count in Workshop manifest");

        // Large tModLoader mods (like Calamity Mod) ship multiple historical tML version folders
        // inside one depot (e.g. 2022.9/, 2023.6/, 2024.3/, 2026.1/). Downloading only the newest
        // .tmod cuts bandwidth, download time, and temporary disk usage by 3x-5x.
        var files = SelectManifestFiles(appId, allFiles);
        if (files.Length < allFiles.Length)
        {
            Console.WriteLine(
                $"[WorkshopService] Selected {files.Length}/{allFiles.Length} manifest file(s) for App {appId}: {string.Join(", ", files.Select(f => f.FileName))}");
        }

        ulong total = 0;
        foreach (var f in files)
        {
            if (f.TotalSize > (ulong)MaximumFileSize - total)
                throw new InvalidDataException("Workshop payload exceeds 2 GB limit");
            total += f.TotalSize;
        }
        if (total == 0)
            throw new InvalidDataException("Workshop manifest is empty");

        long downloadedBytes = 0;

        // Direct single-.tmod write avoids creating & unpacking a redundant 200+ MB ZIP wrapper.
        if (appId == 1281930 && files.Length == 1 && files[0].FileName.EndsWith(".tmod", StringComparison.OrdinalIgnoreCase))
        {
            var single = files[0];
            var entryPath = NormalizeArchivePath(single.FileName);
            var safeLeaf = Path.GetFileName(entryPath);
            if (string.IsNullOrWhiteSpace(safeLeaf)) safeLeaf = "mod.tmod";
            var directPath = Path.Combine(downloadDir, safeLeaf);
            if (File.Exists(directPath)) File.Delete(directPath);

            try
            {
                await using var fileOut = new FileStream(directPath, FileMode.Create, FileAccess.Write, FileShare.None, 65536, useAsync: true);
                await StreamDepotFileAsync(single, fileOut, depot, key.DepotKey, servers, cdn, total,
                    delta =>
                    {
                        long cur = Interlocked.Add(ref downloadedBytes, delta);
                        int pct = Math.Clamp((int)(15 + (cur * 80L / (long)total)), 15, 95);
                        progress($"Downloading... {cur / (1024 * 1024.0):F1} / {total / (1024 * 1024.0):F1} MB", pct);
                    }, ct);
                return (downloadedBytes, directPath);
            }
            catch
            {
                try { if (File.Exists(directPath)) File.Delete(directPath); } catch { /* ignore */ }
                throw;
            }
        }

        File.Delete(defaultZipDestination);
        try
        {
            using var archive = ZipFile.Open(defaultZipDestination, ZipArchiveMode.Create);
            foreach (var file in files)
            {
                ct.ThrowIfCancellationRequested();
                var entryPath = NormalizeArchivePath(file.FileName);
                await using var entryOut = archive.CreateEntry(entryPath, CompressionLevel.NoCompression).Open();
                await StreamDepotFileAsync(file, entryOut, depot, key.DepotKey, servers, cdn, total,
                    delta =>
                    {
                        long cur = Interlocked.Add(ref downloadedBytes, delta);
                        int pct = Math.Clamp((int)(15 + (cur * 80L / (long)total)), 15, 95);
                        progress($"Downloading... {cur / (1024 * 1024.0):F1} / {total / (1024 * 1024.0):F1} MB", pct);
                    }, ct);
            }
            return (downloadedBytes, defaultZipDestination);
        }
        catch
        {
            try { if (File.Exists(defaultZipDestination)) File.Delete(defaultZipDestination); } catch { /* ignore */ }
            throw;
        }
    }

    private static DepotManifest.FileData[] SelectManifestFiles(uint appId, DepotManifest.FileData[] allFiles)
    {
        if (appId != 1281930) return allFiles;
        var tmods = allFiles
            .Where(f => f.FileName.EndsWith(".tmod", StringComparison.OrdinalIgnoreCase))
            .ToArray();
        if (tmods.Length == 0) return allFiles;
        if (tmods.Length == 1) return tmods;

        var best = tmods
            .OrderByDescending(f => ExtractVersionTuple(f.FileName), VersionTupleComparer.Instance)
            .ThenByDescending(f => f.TotalSize)
            .First();
        return [best];
    }

    private static int[] ExtractVersionTuple(string rawPath)
    {
        var normalized = rawPath.Replace('\', '/').TrimStart('/');
        var parts = normalized.Split('/', StringSplitOptions.RemoveEmptyEntries);
        // Check directory segments (e.g. "2026.1/CalamityMod.tmod", "1.4.4/MyMod.tmod")
        int[] best = [];
        for (int i = 0; i < parts.Length - 1; i++)
        {
            var seg = parts[i].TrimStart('v', 'V');
            var nums = seg.Split('.', StringSplitOptions.RemoveEmptyEntries);
            if (nums.Length >= 2 && nums.All(n => int.TryParse(n, out _)))
            {
                var parsed = nums.Select(int.Parse).ToArray();
                if (VersionTupleComparer.Instance.Compare(parsed, best) > 0)
                    best = parsed;
            }
        }
        return best;
    }

    private sealed class VersionTupleComparer : IComparer<int[]>
    {
        public static readonly VersionTupleComparer Instance = new();

        public int Compare(int[]? x, int[]? y)
        {
            int lenX = x?.Length ?? 0;
            int lenY = y?.Length ?? 0;
            int max = Math.Max(lenX, lenY);
            for (int i = 0; i < max; i++)
            {
                int vx = i < lenX ? x![i] : 0;
                int vy = i < lenY ? y![i] : 0;
                if (vx != vy) return vx.CompareTo(vy);
            }
            return lenX.CompareTo(lenY);
        }
    }

    private static async Task StreamDepotFileAsync(
        DepotManifest.FileData file,
        Stream destination,
        uint depot,
        byte[] depotKey,
        SteamCdnPool servers,
        Client cdn,
        ulong totalExpectedBytes,
        Action<long> onChunkProgress,
        CancellationToken ct)
    {
        var orderedChunks = file.Chunks.OrderBy(c => c.Offset).ToArray();
        ulong expectedOffset = 0;
        uint maxChunkLen = 0;
        foreach (var ch in orderedChunks)
        {
            if (ch.Offset != expectedOffset || ch.UncompressedLength is 0 or > 16 * 1024 * 1024)
                throw new InvalidDataException("Invalid chunk bounds in Workshop manifest");
            expectedOffset += ch.UncompressedLength;
            if (ch.UncompressedLength > maxChunkLen) maxChunkLen = ch.UncompressedLength;
        }
        if (expectedOffset != file.TotalSize)
            throw new InvalidDataException("Workshop manifest chunk layout does not match file size");

        // Keep peak memory safely inside the 160-192 MiB .NET GC cap by bounding prefetch concurrency
        // and pooling chunk arrays via ArrayPool<byte>.Shared.
        int prefetchWindow = maxChunkLen > 4 * 1024 * 1024 ? 2 : 3;
        using var hash = IncrementalHash.CreateHash(HashAlgorithmName.SHA1);
        var inFlight = new Queue<(DepotManifest.ChunkData Chunk, Task<(byte[] Buffer, int Written)> Task)>();
        int nextIndex = 0;

        Task<(byte[] Buffer, int Written)> StartChunk(DepotManifest.ChunkData chunk)
        {
            return Task.Run(async () =>
            {
                int chunkLen = checked((int)chunk.UncompressedLength);
                var rented = ArrayPool<byte>.Shared.Rent(chunkLen);
                try
                {
                    int written = await servers.FetchAsync(depot,
                        (server, auth) => cdn.DownloadDepotChunkAsync(depot, chunk, server, rented, depotKey, cdnAuthToken: auth), ct);
                    if (written != chunkLen)
                        throw new InvalidDataException("Short Steam CDN chunk read");
                    return (rented, written);
                }
                catch
                {
                    ArrayPool<byte>.Shared.Return(rented);
                    throw;
                }
            }, ct);
        }

        try
        {
            while (nextIndex < orderedChunks.Length && inFlight.Count < prefetchWindow)
            {
                var ch = orderedChunks[nextIndex++];
                inFlight.Enqueue((ch, StartChunk(ch)));
            }

            while (inFlight.Count > 0)
            {
                var (_, task) = inFlight.Dequeue();
                var (buf, written) = await task;
                try
                {
                    await destination.WriteAsync(buf.AsMemory(0, written), ct);
                    hash.AppendData(buf, 0, written);
                    onChunkProgress(written);
                }
                finally
                {
                    ArrayPool<byte>.Shared.Return(buf);
                }

                if (nextIndex < orderedChunks.Length)
                {
                    var ch = orderedChunks[nextIndex++];
                    inFlight.Enqueue((ch, StartChunk(ch)));
                }
            }
        }
        finally
        {
            // Return any already-completed prefetched buffers if an error/cancellation occurred.
            while (inFlight.Count > 0)
            {
                var (_, pending) = inFlight.Dequeue();
                _ = pending.ContinueWith(t =>
                {
                    if (t.IsCompletedSuccessfully)
                        ArrayPool<byte>.Shared.Return(t.Result.Buffer);
                }, TaskScheduler.Default);
            }
        }

        if (!CryptographicOperations.FixedTimeEquals(hash.GetHashAndReset(), file.FileHash))
            throw new InvalidDataException("Workshop file SHA-1 verification failed");
    }

    private static string NormalizeArchivePath(string raw)
    {
        var normalized = raw.Replace('\\', '/').TrimStart('/');
        var parts = normalized.Split('/', StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length == 0 || parts.Any(p => p is "." or ".."))
            throw new InvalidDataException($"Unsafe Workshop archive path: {raw}");
        return string.Join('/', parts);
    }

    private static JsonObject MapItem(uint appId, PublishedFileDetails item)
    {
        var tags = new JsonArray();
        var tmlVersions = new JsonArray();
        string? modSideFromTag = null;

        foreach (var t in item.tags ?? [])
        {
            var tag = t.tag?.Trim();
            if (string.IsNullOrWhiteSpace(tag)) continue;
            tags.Add(tag);
            if (VersionTags.Contains(tag)) tmlVersions.Add(tag);
            else if (SideTags.Contains(tag)) modSideFromTag ??= tag;
        }

        var kvTags = new JsonObject();
        foreach (var kv in item.kvtags ?? [])
        {
            if (!string.IsNullOrWhiteSpace(kv.key)) kvTags[kv.key] = kv.value;
        }

        var modSide = kvTags["modside"]?.GetValue<string>() ?? modSideFromTag ?? "Both";
        var internalName = kvTags["name"]?.GetValue<string>() ?? "";
        var author = kvTags["author"]?.GetValue<string>() ?? "";
        var modReferences = kvTags["modreferences"]?.GetValue<string>() ?? "";

        var dependencyIds = new JsonArray();
        if (appId == 1281930)
        {
            foreach (var childId in item.children.Select(c => c.publishedfileid)
                .Where(id => id != 0 && id != item.publishedfileid)
                .Distinct()
                .Take(64))
            {
                dependencyIds.Add(childId.ToString());
            }
        }

        var bannerUrl = item.previews?
            .FirstOrDefault(p => p.preview_type == 0 && !string.IsNullOrWhiteSpace(p.url))?.url
            ?? item.preview_url
            ?? "";

        return new JsonObject
        {
            ["appId"] = appId,
            ["id"] = item.publishedfileid.ToString(),
            ["internalName"] = internalName,
            ["title"] = item.title ?? "",
            ["author"] = author,
            ["description"] = string.IsNullOrWhiteSpace(item.short_description)
                ? (item.file_description ?? "")
                : item.short_description,
            ["fullDescription"] = item.file_description ?? item.short_description ?? "",
            ["previewUrl"] = item.preview_url ?? "",
            ["bannerUrl"] = bannerUrl,
            ["fileName"] = item.filename ?? "",
            ["fileSize"] = item.file_size,
            ["subscriptions"] = item.subscriptions,
            ["votesUp"] = item.vote_data?.votes_up ?? 0,
            ["timeUpdated"] = item.time_updated,
            ["version"] = kvTags["version"]?.GetValue<string>() ?? "",
            ["modSide"] = modSide,
            ["modReferences"] = modReferences,
            ["tmlVersions"] = tmlVersions,
            ["tags"] = tags,
            ["dependencyIds"] = dependencyIds,
        };
    }
}
