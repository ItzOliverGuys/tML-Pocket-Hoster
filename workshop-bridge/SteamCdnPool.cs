using System.Collections.Concurrent;
using System.Net;
using SteamKit2;
using SteamKit2.CDN;

namespace PocketHoster.Workshop;

internal sealed class SteamCdnPool(SteamContent content, uint appId, Server[] servers)
{
    private const int MaxPasses = 2;
    private static readonly TimeSpan PerAttemptTimeout = TimeSpan.FromSeconds(45);

    private readonly ConcurrentDictionary<(uint Depot, string Host), string> tokens = new();
    private int cursor = -1;

    internal static async Task<SteamCdnPool> CreateAsync(SteamClient client, uint appId, CancellationToken ct)
    {
        var content = client.GetHandler<SteamContent>() ?? throw new IOException("SteamContent handler unavailable");
        var candidates = await content.GetServersForSteamPipe(client.CellID, 30).WaitAsync(ct);
        var servers = candidates
            .Where(s => s.Type is "CDN" or "SteamCache" && !s.UseAsProxy && !string.IsNullOrEmpty(s.Host))
            .Where(s => s.AllowedAppIds is not { Length: > 0 } || s.AllowedAppIds.Contains(appId))
            .OrderBy(s => s.WeightedLoad)
            .DistinctBy(s => s.Host)
            .Take(12)
            .ToArray();
        if (servers.Length == 0)
            throw new IOException("Steam returned no available content servers");
        return new SteamCdnPool(content, appId, servers);
    }

    internal async Task<T> FetchAsync<T>(uint depot, Func<Server, string?, Task<T>> download, CancellationToken ct)
    {
        uint start = unchecked((uint)Interlocked.Increment(ref cursor));
        Exception? last = null;

        for (int pass = 0; pass < MaxPasses; pass++)
        {
            if (pass > 0)
            {
                await Task.Delay(TimeSpan.FromMilliseconds(400), ct);
            }

            for (uint attempt = 0; attempt < servers.Length; attempt++)
            {
                ct.ThrowIfCancellationRequested();
                var server = servers[unchecked(start + attempt) % (uint)servers.Length];
                var key = (Depot: depot, Host: server.Host!);
                tokens.TryGetValue(key, out var auth);
                try
                {
                    try
                    {
                        return await download(server, auth).WaitAsync(PerAttemptTimeout, ct);
                    }
                    catch (SteamKitWebRequestException error) when (
                        error.StatusCode is HttpStatusCode.Forbidden or HttpStatusCode.Unauthorized)
                    {
                        tokens.TryRemove(key, out _);
                        var ticket = await content.GetCDNAuthToken(appId, depot, key.Host)
                            .WaitAsync(TimeSpan.FromSeconds(20), ct);
                        if (ticket.Result != EResult.OK || string.IsNullOrEmpty(ticket.Token))
                            throw;
                        tokens[key] = ticket.Token;
                        return await download(server, ticket.Token).WaitAsync(PerAttemptTimeout, ct);
                    }
                }
                catch (Exception error) when (!ct.IsCancellationRequested)
                {
                    last = error;
                }
            }
        }
        throw new IOException($"All Steam CDN servers failed: {last?.Message}", last);
    }
}
