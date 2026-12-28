using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameContent.Generation;
using Terraria.ID;
using Terraria.IO;
using Terraria.Localization;
using Terraria.Map;
using Terraria.ModLoader;
using Terraria.ModLoader.IO;
using Terraria.WorldBuilding;

namespace PocketHosterAwgBridge
{
    /// <summary>
    /// Temporary server-side bridge mod used during headless world generation:
    /// keeps vanilla passes intact during ModifyWorldGenTasks so mods loaded alphabetically after
    /// this bridge (Q-Z) can still anchor onto vanilla passes via FindIndex(), then at execution
    /// time disables vanilla terrain/biome passes via GenPass.Disable(), loads a Terra AWG .wld
    /// into Main.tile, reconstructs GenVars (including shimmerPosition so Final Cleanup's
    /// ShimmerCleanUp() never throws IndexOutOfRangeException), suppresses NetMessage.SendData
    /// during headless WorldGen (preventing StructureHelper/Remnants >64KB packet overflows),
    /// lets all selected content mods run their own GenPass hooks + PostWorldGen(), and optionally
    /// renders a post-mod full-world RGB PNG preview to POCKET_HOSTER_AWG_MAP_OUT.
    /// </summary>
    public class AwgBridgeSystem : ModSystem
    {
        private const string EnvAwgWldPath = "POCKET_HOSTER_AWG_WLD";
        private const string EnvSkipPasses = "POCKET_HOSTER_AWG_SKIP_PASSES";
        private const string EnvMapOutPath = "POCKET_HOSTER_AWG_MAP_OUT";
        private const string BridgePassName = "PocketHoster: Load Terra AWG Base World";

        private static readonly FieldInfo PassLegacyMethodField =
            typeof(PassLegacy).GetField("_method", BindingFlags.Instance | BindingFlags.NonPublic);

        private static volatile bool _inAwgWorldGen;
        private static bool _netHookInstalled;
        private static string _pendingMapOutputPath;

        public override void Load()
        {
            string awgPath = Environment.GetEnvironmentVariable(EnvAwgWldPath);
            if (string.IsNullOrWhiteSpace(awgPath))
                return;

            On_NetMessage.SendData += SuppressSendDataDuringWorldGen;
            _netHookInstalled = true;
        }

        public override void Unload()
        {
            _inAwgWorldGen = false;
            _pendingMapOutputPath = null;
            if (_netHookInstalled)
            {
                On_NetMessage.SendData -= SuppressSendDataDuringWorldGen;
                _netHookInstalled = false;
            }
        }

        public override void OnWorldLoad()
        {
            _inAwgWorldGen = false;
        }

        public override void SaveWorldData(TagCompound tag)
        {
            // SaveWorldData runs inside WorldFile.SaveWorld() right after EVERY mod's GenPass
            // and PostWorldGen() have completed, while Main.tile holds the final modded world.
            string outPath = _pendingMapOutputPath;
            if (string.IsNullOrWhiteSpace(outPath))
                return;

            _pendingMapOutputPath = null;
            try
            {
                RenderPostModMapPng(outPath);
            }
            catch (Exception ex)
            {
                Mod.Logger.Warn($"[AWG Bridge] Failed to render post-mod map preview: {ex.Message}");
            }
        }

        private static void SuppressSendDataDuringWorldGen(
            On_NetMessage.orig_SendData orig,
            int msgType,
            int remoteClient,
            int ignoreClient,
            NetworkText text,
            int number,
            float number2,
            float number3,
            float number4,
            int number5,
            int number6,
            int number7)
        {
            // During offline headless AWG worldgen no clients are connected. Mods such as
            // Remnants / StructureHelper can call NetMessage.SendTileSquare for large structures
            // (>64 KB), which overflows Terraria's 65535-byte packet buffer and aborts WorldGen.
            if (WorldGen.gen || _inAwgWorldGen)
                return;

            orig(msgType, remoteClient, ignoreClient, text, number, number2, number3, number4, number5, number6, number7);
        }

        public override void ModifyWorldGenTasks(List<GenPass> tasks, ref double totalWeight)
        {
            string awgPath = Environment.GetEnvironmentVariable(EnvAwgWldPath);
            if (string.IsNullOrWhiteSpace(awgPath) || !File.Exists(awgPath))
                return;

            string mapOut = Environment.GetEnvironmentVariable(EnvMapOutPath);
            _pendingMapOutputPath = string.IsNullOrWhiteSpace(mapOut) ? null : mapOut.Trim();

            var skipSet = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            string skipRaw = Environment.GetEnvironmentVariable(EnvSkipPasses);
            if (!string.IsNullOrWhiteSpace(skipRaw))
            {
                foreach (string part in skipRaw.Split(',', StringSplitOptions.RemoveEmptyEntries))
                {
                    string cleaned = part.Trim();
                    if (cleaned.Length > 0)
                        skipSet.Add(cleaned);
                }
            }

            var terrariaAssembly = typeof(Main).Assembly;
            _inAwgWorldGen = true;
            var bridgePass = new PassLegacy(BridgePassName, (progress, _) =>
            {
                _inAwgWorldGen = true;
                int disabledVanilla = 0;
                int disabledSkipped = 0;
                int activeModded = 0;

                // All mods (A-Z) have finished ModifyWorldGenTasks by the time WorldGenerator
                // runs pass 0. Disable vanilla/skipped passes in place without mutating `tasks`
                // so WorldGenerator's enumerator never throws InvalidOperationException.
                for (int i = 0; i < tasks.Count; i++)
                {
                    GenPass pass = tasks[i];
                    if (pass == null || pass.Name == BridgePassName)
                        continue;

                    if (skipSet.Contains(pass.Name))
                    {
                        pass.Disable();
                        disabledSkipped++;
                        continue;
                    }

                    bool isVanillaPass = IsVanillaPass(pass, terrariaAssembly);
                    if (isVanillaPass && pass.Name != "Final Cleanup")
                    {
                        pass.Disable();
                        disabledVanilla++;
                    }
                    else if (pass.Enabled)
                    {
                        activeModded++;
                    }
                }

                Mod.Logger.Info(
                    $"[AWG Bridge] Disabled {disabledVanilla} vanilla passes (skipped {disabledSkipped}) for '{Path.GetFileName(awgPath)}'; running {activeModded} modded/cleanup passes.");

                progress.Message = "Loading Terra AWG base world into memory...";
                LoadAwgWorldAndPopulateGenVars(awgPath);
            });

            tasks.Insert(0, bridgePass);
            totalWeight += bridgePass.Weight;
        }

        private static bool IsVanillaPass(GenPass pass, Assembly terrariaAssembly)
        {
            if (pass is PassLegacy legacy && PassLegacyMethodField != null)
            {
                if (PassLegacyMethodField.GetValue(legacy) is Delegate del)
                    return del.Method.DeclaringType?.Assembly == terrariaAssembly;
            }
            return pass.GetType().Assembly == terrariaAssembly;
        }

        private void LoadAwgWorldAndPopulateGenVars(string awgWldPath)
        {
            WorldFileData originalFileData = Main.ActiveWorldFileData;
            bool wasGen = WorldGen.gen;

            try
            {
                WorldFileData meta = WorldFile.GetAllMetadata(awgWldPath, false);
                Main.ActiveWorldFileData = meta ?? new WorldFileData(awgWldPath, false);

                InvokeLoadWorld();
            }
            finally
            {
                WorldGen.gen = wasGen || _inAwgWorldGen;
                if (originalFileData != null)
                {
                    originalFileData.Name = Main.worldName;
                    SetMemberValue(originalFileData, "WorldSizeX", Main.maxTilesX);
                    SetMemberValue(originalFileData, "WorldSizeY", Main.maxTilesY);
                    SetMemberValue(originalFileData, "GameMode", Main.GameMode);
                    SetMemberValue(originalFileData, "HasCorruption", !WorldGen.crimson);
                    SetMemberValue(originalFileData, "IsHardMode", Main.hardMode);
                    Main.ActiveWorldFileData = originalFileData;
                }
            }

            PopulateGenVarsFromLoadedTiles();
        }

        private static void InvokeLoadWorld()
        {
            MethodInfo withBool = typeof(WorldFile).GetMethod(
                "LoadWorld",
                BindingFlags.Public | BindingFlags.Static,
                null,
                new[] { typeof(bool) },
                null);
            if (withBool != null)
            {
                withBool.Invoke(null, new object[] { false });
                return;
            }

            MethodInfo noArgs = typeof(WorldFile).GetMethod(
                "LoadWorld",
                BindingFlags.Public | BindingFlags.Static,
                null,
                Type.EmptyTypes,
                null);
            if (noArgs != null)
            {
                noArgs.Invoke(null, null);
                return;
            }

            throw new MissingMethodException("Could not locate Terraria.IO.WorldFile.LoadWorld");
        }

        private void PopulateGenVarsFromLoadedTiles()
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;

            SetGenVar("worldSurface", Main.worldSurface);
            SetGenVar("worldSurfaceLow", Math.Max(40.0, Main.worldSurface - 40.0));
            SetGenVar("worldSurfaceHigh", Main.worldSurface + 40.0);
            SetGenVar("rockLayer", Main.rockLayer);
            SetGenVar("rockLayerLow", Math.Max(Main.worldSurface + 50.0, Main.rockLayer - 30.0));
            SetGenVar("rockLayerHigh", Main.rockLayer + 30.0);
            SetGenVar("waterLine", (int)Main.rockLayer);
            SetGenVar("lavaLine", (int)((Main.rockLayer + Math.Max(Main.rockLayer + 100.0, h - 200)) * 0.5));

            int dungeonSide = Main.dungeonX < w / 2 ? -1 : 1;
            SetGenVar("dungeonX", Main.dungeonX);
            SetGenVar("dungeonY", Main.dungeonY);
            SetGenVar("dungeonLocation", Main.dungeonX);
            SetGenVar("dungeonSide", dungeonSide);
            SetGenVar("beachBordersWidth", 275);
            SetGenVar("oceanDistance", 380);
            SetGenVar("leftBeachEnd", 380);
            SetGenVar("rightBeachStart", w - 380);
            SetGenVar("numIslandHouses", 0);
            SetGenVar("skyLakes", 0);

            int snowMinX = w, snowMaxX = 0, snowMinY = h, snowMaxY = 0;
            int jungleMinX = w, jungleMaxX = 0;
            int desertMinX = w, desertMaxX = 0, desertMinY = h, desertMaxY = 0;
            int templeMinX = w, templeMaxX = 0, templeMinY = h, templeMaxY = 0;
            int shimmerMinX = w, shimmerMaxX = 0, shimmerMinY = h, shimmerMaxY = 0;

            for (int x = 50; x < w - 50; x += 4)
            {
                for (int y = 40; y < h - 200; y += 4)
                {
                    Tile tile = Main.tile[x, y];
                    if (tile.LiquidAmount > 0 && tile.LiquidType == LiquidID.Shimmer)
                    {
                        if (x < shimmerMinX) shimmerMinX = x;
                        if (x > shimmerMaxX) shimmerMaxX = x;
                        if (y < shimmerMinY) shimmerMinY = y;
                        if (y > shimmerMaxY) shimmerMaxY = y;
                    }

                    if (!tile.HasTile)
                        continue;

                    ushort t = tile.TileType;
                    if (t == TileID.SnowBlock || t == TileID.IceBlock)
                    {
                        if (x < snowMinX) snowMinX = x;
                        if (x > snowMaxX) snowMaxX = x;
                        if (y < snowMinY) snowMinY = y;
                        if (y > snowMaxY) snowMaxY = y;
                    }
                    else if (t == TileID.JungleGrass || t == TileID.LihzahrdBrick)
                    {
                        if (x < jungleMinX) jungleMinX = x;
                        if (x > jungleMaxX) jungleMaxX = x;
                        if (t == TileID.LihzahrdBrick)
                        {
                            if (x < templeMinX) templeMinX = x;
                            if (x > templeMaxX) templeMaxX = x;
                            if (y < templeMinY) templeMinY = y;
                            if (y > templeMaxY) templeMaxY = y;
                        }
                    }
                    else if (y > (int)Main.worldSurface && (t == TileID.Sandstone || t == TileID.HardenedSand))
                    {
                        if (x < desertMinX) desertMinX = x;
                        if (x > desertMaxX) desertMaxX = x;
                        if (y < desertMinY) desertMinY = y;
                        if (y > desertMaxY) desertMaxY = y;
                    }
                }
            }

            if (snowMinX >= snowMaxX)
            {
                snowMinX = dungeonSide < 0 ? w / 5 : (int)(w * 0.65);
                snowMaxX = snowMinX + w / 6;
                snowMinY = (int)Main.worldSurface;
                snowMaxY = Math.Min(h - 220, (int)Main.rockLayer + 200);
            }
            SetGenVar("snowOriginLeft", snowMinX);
            SetGenVar("snowOriginRight", snowMaxX);
            SetGenVar("snowTop", snowMinY);
            SetGenVar("snowBottom", snowMaxY);

            if (jungleMinX >= jungleMaxX)
            {
                jungleMinX = dungeonSide < 0 ? (int)(w * 0.62) : (int)(w * 0.18);
                jungleMaxX = jungleMinX + w / 5;
            }
            SetGenVar("jungleMinX", jungleMinX);
            SetGenVar("jungleMaxX", jungleMaxX);
            SetGenVar("jungleOriginX", (jungleMinX + jungleMaxX) / 2);

            if (templeMinX < templeMaxX && templeMinY < templeMaxY)
            {
                SetGenVar("tLeft", templeMinX);
                SetGenVar("tRight", templeMaxX);
                SetGenVar("tTop", templeMinY);
                SetGenVar("tBottom", templeMaxY);
            }

            // Reconstruct GenVars.shimmerPosition so vanilla Final Cleanup's WorldGen.ShimmerCleanUp()
            // never indexes negative tiles around (0, 0) and crashes with IndexOutOfRangeException.
            int shimmerMarginX = Math.Min(220, Math.Max(40, w / 2 - 1));
            int shimmerMarginY = Math.Min(220, Math.Max(40, h / 2 - 1));
            double shimmerX = (shimmerMinX < shimmerMaxX)
                ? (shimmerMinX + shimmerMaxX) * 0.5
                : (dungeonSide < 0 ? w - 350.0 : 350.0);
            double shimmerY = (shimmerMinY < shimmerMaxY)
                ? (shimmerMinY + shimmerMaxY) * 0.5
                : Math.Min(h - shimmerMarginY, Main.rockLayer + 100.0);
            shimmerX = Math.Clamp(shimmerX, shimmerMarginX, w - shimmerMarginX);
            shimmerY = Math.Clamp(shimmerY, shimmerMarginY, h - shimmerMarginY);
            SetGenVarVector2D("shimmerPosition", shimmerX, shimmerY);

            Rectangle desertRect = (desertMinX < desertMaxX && desertMinY < desertMaxY)
                ? new Rectangle(desertMinX, desertMinY, desertMaxX - desertMinX, desertMaxY - desertMinY)
                : new Rectangle(
                    dungeonSide < 0 ? (int)(w * 0.55) : (int)(w * 0.30),
                    (int)Main.worldSurface + 20,
                    w / 8,
                    Math.Max(180, (int)(Main.rockLayer - Main.worldSurface) + 180));

            SetGenVar("UndergroundDesertLocation", desertRect);
            SetGenVar("UndergroundDesertHiveLocation", desertRect);

            var structures = new StructureMap();
            structures.AddProtectedStructure(new Rectangle(Main.spawnTileX - 40, Main.spawnTileY - 40, 80, 80), 8);
            structures.AddProtectedStructure(new Rectangle(Main.dungeonX - 60, Main.dungeonY - 40, 120, 120), 8);
            if (templeMinX < templeMaxX && templeMinY < templeMaxY)
            {
                structures.AddProtectedStructure(
                    new Rectangle(templeMinX, templeMinY, templeMaxX - templeMinX, templeMaxY - templeMinY), 10);
            }
            if (shimmerMinX < shimmerMaxX && shimmerMinY < shimmerMaxY)
            {
                structures.AddProtectedStructure(
                    new Rectangle(
                        Math.Max(0, shimmerMinX - 20),
                        Math.Max(0, shimmerMinY - 20),
                        (shimmerMaxX - shimmerMinX) + 40,
                        (shimmerMaxY - shimmerMinY) + 40),
                    8);
            }
            SetGenVar("structures", structures);

            if (WorldGen.SavedOreTiers.Copper > 0) SetGenVar("copper", WorldGen.SavedOreTiers.Copper);
            if (WorldGen.SavedOreTiers.Iron > 0) SetGenVar("iron", WorldGen.SavedOreTiers.Iron);
            if (WorldGen.SavedOreTiers.Silver > 0) SetGenVar("silver", WorldGen.SavedOreTiers.Silver);
            if (WorldGen.SavedOreTiers.Gold > 0) SetGenVar("gold", WorldGen.SavedOreTiers.Gold);

            Mod.Logger.Info(
                $"[AWG Bridge] Reconstructed GenVars: size={w}x{h}, dungeonSide={dungeonSide} ({Main.dungeonX},{Main.dungeonY}), " +
                $"jungle=[{jungleMinX}..{jungleMaxX}], shimmer=({(int)shimmerX},{(int)shimmerY}), desert={desertRect}");
        }

        // =========================================================================
        // Post-Mod Full-World Map Preview PNG Renderer (Low-RAM Streaming Encoder)
        // =========================================================================

        private void RenderPostModMapPng(string outputPath)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            if (w <= 0 || h <= 0)
                return;

            var sw = Stopwatch.StartNew();
            bool useMapHelper = TryInitMapHelper();

            int tileCount = Math.Max(TileID.Count, TileLoader.TileCount);
            int wallCount = Math.Max(WallID.Count, WallLoader.WallCount);
            var modTileColors = new Color[tileCount];
            var modTileHasColor = new bool[tileCount];
            var modWallColors = new Color[wallCount];
            var modWallHasColor = new bool[wallCount];

            // Precompute distinct biome-harmonious colors for modded tiles/walls (used when
            // MapHelper has no entry because dedicated server skipped ModTile.AddMapEntry).
            for (int t = TileID.Count; t < tileCount; t++)
            {
                if (!useMapHelper || !MapHelperHasTile(t))
                {
                    modTileColors[t] = ComputeModTileColor(t);
                    modTileHasColor[t] = true;
                }
            }
            for (int wl = WallID.Count; wl < wallCount; wl++)
            {
                if (!useMapHelper || !MapHelperHasWall(wl))
                {
                    modWallColors[wl] = ComputeModWallColor(wl);
                    modWallHasColor[wl] = true;
                }
            }

            string dir = Path.GetDirectoryName(outputPath);
            if (!string.IsNullOrEmpty(dir))
                Directory.CreateDirectory(dir);

            string idatTemp = outputPath + ".idat.tmp";
            string pngTemp = outputPath + ".tmp";
            int moddedTilesSeen = 0;

            try
            {
                byte[] scanline = new byte[w * 3 + 1];
                scanline[0] = 0; // PNG filter type 0 (None)

                using (var idatFs = new FileStream(idatTemp, FileMode.Create, FileAccess.Write, FileShare.None, 65536))
                using (var zlib = new ZLibStream(idatFs, CompressionLevel.Fastest, leaveOpen: false))
                {
                    int surfaceY = (int)Main.worldSurface;
                    int rockY = (int)Main.rockLayer;
                    int hellY = Math.Max(rockY + 50, h - 200);

                    for (int y = 0; y < h; y++)
                    {
                        Color bg = ComputeBackgroundColor(y, surfaceY, rockY, hellY, h);
                        int pos = 1;

                        for (int x = 0; x < w; x++)
                        {
                            Tile tile = Main.tile[x, y];
                            Color c = bg;
                            bool resolved = false;

                            if (tile.HasTile)
                            {
                                ushort tt = tile.TileType;
                                if (tt >= TileID.Count)
                                    moddedTilesSeen++;

                                if (tt < tileCount && modTileHasColor[tt])
                                {
                                    c = modTileColors[tt];
                                    resolved = true;
                                }
                                else if (useMapHelper)
                                {
                                    MapTile mt = MapHelper.CreateMapTile(x, y, 255);
                                    if (mt.Type > 0)
                                    {
                                        c = MapHelper.GetMapTileXnaColor(ref mt);
                                        resolved = true;
                                    }
                                }
                                if (!resolved)
                                {
                                    c = FallbackVanillaTileColor(tt);
                                    resolved = true;
                                }
                            }
                            else if (tile.LiquidAmount > 0)
                            {
                                c = tile.LiquidType switch
                                {
                                    LiquidID.Lava => new Color(245, 76, 30),
                                    LiquidID.Honey => new Color(245, 190, 35),
                                    LiquidID.Shimmer => new Color(215, 115, 255),
                                    _ => new Color(36, 110, 215),
                                };
                                resolved = true;
                            }
                            else if (tile.WallType > 0)
                            {
                                ushort wt = tile.WallType;
                                if (wt < wallCount && modWallHasColor[wt])
                                {
                                    c = modWallColors[wt];
                                    resolved = true;
                                }
                                else if (useMapHelper)
                                {
                                    MapTile mt = MapHelper.CreateMapTile(x, y, 255);
                                    if (mt.Type > 0)
                                    {
                                        c = MapHelper.GetMapTileXnaColor(ref mt);
                                        resolved = true;
                                    }
                                }
                                if (!resolved)
                                {
                                    c = FallbackVanillaWallColor(wt);
                                }
                            }
                            else if (useMapHelper)
                            {
                                MapTile mt = MapHelper.CreateMapTile(x, y, 255);
                                if (mt.Type > 0)
                                {
                                    Color mc = MapHelper.GetMapTileXnaColor(ref mt);
                                    if (mc.A > 0)
                                        c = mc;
                                }
                            }

                            scanline[pos++] = c.R;
                            scanline[pos++] = c.G;
                            scanline[pos++] = c.B;
                        }

                        zlib.Write(scanline, 0, scanline.Length);
                    }
                }

                WritePngFromIdatFile(pngTemp, w, h, idatTemp);
                File.Move(pngTemp, outputPath, overwrite: true);
                sw.Stop();

                long sizeBytes = new FileInfo(outputPath).Length;
                Mod.Logger.Info(
                    $"[AWG Bridge] Rendered post-mod map preview ({w}x{h}, {sizeBytes / 1024} KB, {moddedTilesSeen} modded tiles, mapHelper={useMapHelper}) in {sw.ElapsedMilliseconds}ms.");
            }
            finally
            {
                try { if (File.Exists(idatTemp)) File.Delete(idatTemp); } catch { }
                try { if (File.Exists(pngTemp)) File.Delete(pngTemp); } catch { }
            }
        }

        private static bool TryInitMapHelper()
        {
            try
            {
                FieldInfo colorLookupField = typeof(MapHelper).GetField("colorLookup", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
                if (colorLookupField?.GetValue(null) == null)
                {
                    MethodInfo initMethod = typeof(MapHelper).GetMethod("Initialize", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static, null, Type.EmptyTypes, null);
                    initMethod?.Invoke(null, null);
                }
                return colorLookupField?.GetValue(null) != null;
            }
            catch
            {
                return false;
            }
        }

        private static bool MapHelperHasTile(int tileType)
        {
            try
            {
                FieldInfo tileLookupField = typeof(MapHelper).GetField("tileLookup", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
                if (tileLookupField?.GetValue(null) is ushort[] lookup && tileType >= 0 && tileType < lookup.Length)
                    return lookup[tileType] > 0;
            }
            catch
            {
            }
            return false;
        }

        private static bool MapHelperHasWall(int wallType)
        {
            try
            {
                FieldInfo wallLookupField = typeof(MapHelper).GetField("wallLookup", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
                if (wallLookupField?.GetValue(null) is ushort[] lookup && wallType >= 0 && wallType < lookup.Length)
                    return lookup[wallType] > 0;
            }
            catch
            {
            }
            return false;
        }

        private static Color ComputeBackgroundColor(int y, int surfaceY, int rockY, int hellY, int h)
        {
            if (y < surfaceY)
            {
                float t = surfaceY > 0 ? Math.Clamp(y / (float)surfaceY, 0f, 1f) : 0f;
                return new Color(
                    (int)(36 + t * 94),
                    (int)(64 + t * 124),
                    (int)(135 + t * 105));
            }
            if (y < rockY)
                return new Color(88, 62, 46);
            if (y < hellY)
                return new Color(62, 62, 68);
            float ht = Math.Clamp((y - hellY) / (float)Math.Max(1, h - hellY), 0f, 1f);
            return new Color(
                (int)(56 + ht * 50),
                (int)(26 + ht * 10),
                (int)(26 + ht * 6));
        }

        private static Color ComputeModTileColor(int tileType)
        {
            ModTile mt = ModContent.GetModTile(tileType);
            string fullName = mt?.FullName ?? ("ModTile_" + tileType);
            string name = (mt?.Name ?? fullName).ToLowerInvariant();
            uint hash = Fnv1a(fullName);

            bool isOre = tileType < TileID.Sets.Ore.Length && TileID.Sets.Ore[tileType];
            if (isOre || name.Contains("ore") || name.Contains("crystal") || name.Contains("gem") || name.Contains("bar"))
            {
                return HsvToColor((hash % 360) / 360f, 0.78f, 0.96f);
            }
            if (name.Contains("chest") || name.Contains("crate") || name.Contains("relic") || name.Contains("trophy"))
                return new Color(245, 202, 66);
            if (name.Contains("ice") || name.Contains("snow") || name.Contains("frost") || name.Contains("cryo") || name.Contains("glacier"))
                return JitterColor(new Color(168, 220, 242), hash, 16);
            if (name.Contains("sand") || name.Contains("desert") || name.Contains("dune") || name.Contains("pyramid") || name.Contains("sunken"))
                return JitterColor(new Color(214, 184, 114), hash, 18);
            if (name.Contains("jungle") || name.Contains("moss") || name.Contains("vine") || name.Contains("grass") || name.Contains("leaf") || name.Contains("flora") || name.Contains("root"))
                return JitterColor(new Color(62, 174, 88), hash, 20);
            if (name.Contains("crimson") || name.Contains("blood") || name.Contains("flesh") || name.Contains("brimstone") || name.Contains("hell") || name.Contains("lava"))
                return JitterColor(new Color(192, 58, 68), hash, 18);
            if (name.Contains("corrupt") || name.Contains("astral") || name.Contains("void") || name.Contains("abyss") || name.Contains("shadow") || name.Contains("nebula") || name.Contains("aether"))
                return JitterColor(new Color(120, 82, 188), hash, 22);
            if (name.Contains("wood") || name.Contains("plank") || name.Contains("timber") || name.Contains("tree") || name.Contains("beam"))
                return JitterColor(new Color(156, 110, 72), hash, 16);
            if (name.Contains("brick") || name.Contains("temple") || name.Contains("dungeon") || name.Contains("ruin") || name.Contains("vault") || name.Contains("marble") || name.Contains("granite") || name.Contains("slab") || name.Contains("stone") || name.Contains("obsidian"))
                return JitterColor(new Color(138, 134, 158), hash, 22);

            float hue = (hash % 360) / 360f;
            float sat = Main.tileSolid[tileType] ? 0.55f : 0.68f;
            float val = Main.tileSolid[tileType] ? 0.78f : 0.88f;
            return HsvToColor(hue, sat, val);
        }

        private static Color ComputeModWallColor(int wallType)
        {
            ModWall mw = ModContent.GetModWall(wallType);
            string fullName = mw?.FullName ?? ("ModWall_" + wallType);
            string name = (mw?.Name ?? fullName).ToLowerInvariant();
            uint hash = Fnv1a(fullName);

            Color baseCol;
            if (name.Contains("ice") || name.Contains("snow") || name.Contains("frost"))
                baseCol = new Color(92, 128, 148);
            else if (name.Contains("sand") || name.Contains("desert") || name.Contains("pyramid"))
                baseCol = new Color(128, 108, 66);
            else if (name.Contains("jungle") || name.Contains("moss") || name.Contains("leaf") || name.Contains("grass"))
                baseCol = new Color(46, 98, 56);
            else if (name.Contains("crimson") || name.Contains("blood") || name.Contains("brimstone") || name.Contains("hell"))
                baseCol = new Color(110, 38, 44);
            else if (name.Contains("corrupt") || name.Contains("astral") || name.Contains("void") || name.Contains("abyss"))
                baseCol = new Color(72, 50, 112);
            else if (name.Contains("wood") || name.Contains("plank"))
                baseCol = new Color(96, 68, 46);
            else
                baseCol = HsvToColor((hash % 360) / 360f, 0.36f, 0.44f);

            return JitterColor(baseCol, hash, 12);
        }

        private static Color FallbackVanillaTileColor(ushort t) => t switch
        {
            TileID.Dirt => new Color(151, 107, 75),
            TileID.Stone => new Color(128, 128, 128),
            TileID.Grass => new Color(28, 216, 94),
            TileID.Sand or TileID.HardenedSand => new Color(211, 198, 111),
            TileID.Sandstone => new Color(178, 140, 88),
            TileID.SnowBlock => new Color(211, 236, 241),
            TileID.IceBlock => new Color(144, 195, 232),
            TileID.Mud => new Color(92, 68, 73),
            TileID.JungleGrass => new Color(143, 215, 29),
            TileID.Ash => new Color(68, 68, 76),
            TileID.Ebonstone or TileID.CorruptGrass => new Color(108, 92, 148),
            TileID.Crimstone or TileID.CrimsonGrass => new Color(176, 56, 64),
            TileID.BlueDungeonBrick => new Color(66, 86, 134),
            TileID.GreenDungeonBrick => new Color(62, 114, 92),
            TileID.PinkDungeonBrick => new Color(138, 74, 124),
            TileID.LihzahrdBrick => new Color(141, 56, 0),
            TileID.Cloud or TileID.RainCloud => new Color(235, 242, 250),
            TileID.Containers or TileID.Containers2 => new Color(245, 200, 58),
            _ => new Color(150, 142, 134),
        };

        private static Color FallbackVanillaWallColor(ushort wt) => new Color(76, 66, 62);

        private static uint Fnv1a(string s)
        {
            uint h = 2166136261u;
            for (int i = 0; i < s.Length; i++)
            {
                h ^= s[i];
                h *= 16777619u;
            }
            return h;
        }

        private static Color JitterColor(Color baseCol, uint hash, int delta)
        {
            int dr = (int)(hash % (uint)(delta * 2 + 1)) - delta;
            int dg = (int)((hash >> 8) % (uint)(delta * 2 + 1)) - delta;
            int db = (int)((hash >> 16) % (uint)(delta * 2 + 1)) - delta;
            return new Color(
                Math.Clamp(baseCol.R + dr, 0, 255),
                Math.Clamp(baseCol.G + dg, 0, 255),
                Math.Clamp(baseCol.B + db, 0, 255));
        }

        private static Color HsvToColor(float h, float s, float v)
        {
            float c = v * s;
            float x = c * (1f - MathF.Abs(((h * 6f) % 2f) - 1f));
            float m = v - c;
            float r, g, b;
            float h6 = h * 6f;
            if (h6 < 1f) { r = c; g = x; b = 0; }
            else if (h6 < 2f) { r = x; g = c; b = 0; }
            else if (h6 < 3f) { r = 0; g = c; b = x; }
            else if (h6 < 4f) { r = 0; g = x; b = c; }
            else if (h6 < 5f) { r = x; g = 0; b = c; }
            else { r = c; g = 0; b = x; }
            return new Color(
                (int)Math.Clamp((r + m) * 255f, 0f, 255f),
                (int)Math.Clamp((g + m) * 255f, 0f, 255f),
                (int)Math.Clamp((b + m) * 255f, 0f, 255f));
        }

        private static readonly uint[] CrcTable = BuildCrcTable();

        private static uint[] BuildCrcTable()
        {
            var table = new uint[256];
            for (uint n = 0; n < 256; n++)
            {
                uint c = n;
                for (int k = 0; k < 8; k++)
                    c = (c & 1u) != 0 ? (0xEDB88320u ^ (c >> 1)) : (c >> 1);
                table[n] = c;
            }
            return table;
        }

        private static uint UpdateCrc(uint crc, byte[] buf, int offset, int count)
        {
            for (int i = 0; i < count; i++)
                crc = CrcTable[(crc ^ buf[offset + i]) & 0xFF] ^ (crc >> 8);
            return crc;
        }

        private static void WriteBigEndianUInt32(Stream s, uint val)
        {
            s.WriteByte((byte)(val >> 24));
            s.WriteByte((byte)(val >> 16));
            s.WriteByte((byte)(val >> 8));
            s.WriteByte((byte)val);
        }

        private static void WriteChunk(Stream s, byte[] type4, byte[] data)
        {
            WriteBigEndianUInt32(s, (uint)data.Length);
            s.Write(type4, 0, 4);
            if (data.Length > 0)
                s.Write(data, 0, data.Length);
            uint crc = UpdateCrc(0xFFFFFFFFu, type4, 0, 4);
            crc = UpdateCrc(crc, data, 0, data.Length) ^ 0xFFFFFFFFu;
            WriteBigEndianUInt32(s, crc);
        }

        private static void WritePngFromIdatFile(string pngPath, int width, int height, string idatPath)
        {
            byte[] sig = { 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A };
            byte[] ihdrType = { (byte)'I', (byte)'H', (byte)'D', (byte)'R' };
            byte[] idatType = { (byte)'I', (byte)'D', (byte)'A', (byte)'T' };
            byte[] iendType = { (byte)'I', (byte)'E', (byte)'N', (byte)'D' };

            byte[] ihdr = new byte[13];
            ihdr[0] = (byte)(width >> 24);
            ihdr[1] = (byte)(width >> 16);
            ihdr[2] = (byte)(width >> 8);
            ihdr[3] = (byte)width;
            ihdr[4] = (byte)(height >> 24);
            ihdr[5] = (byte)(height >> 16);
            ihdr[6] = (byte)(height >> 8);
            ihdr[7] = (byte)height;
            ihdr[8] = 8; // bit depth
            ihdr[9] = 2; // RGB color type
            ihdr[10] = 0;
            ihdr[11] = 0;
            ihdr[12] = 0;

            using var outFs = new FileStream(pngPath, FileMode.Create, FileAccess.Write, FileShare.None, 65536);
            outFs.Write(sig, 0, sig.Length);
            WriteChunk(outFs, ihdrType, ihdr);

            // Stream compressed IDAT chunk directly from disk to keep RAM overhead minimal.
            long idatLen = new FileInfo(idatPath).Length;
            WriteBigEndianUInt32(outFs, (uint)idatLen);
            outFs.Write(idatType, 0, 4);
            uint crc = UpdateCrc(0xFFFFFFFFu, idatType, 0, 4);
            byte[] copyBuf = new byte[65536];
            using (var idatIn = new FileStream(idatPath, FileMode.Open, FileAccess.Read, FileShare.Read, 65536))
            {
                int read;
                while ((read = idatIn.Read(copyBuf, 0, copyBuf.Length)) > 0)
                {
                    outFs.Write(copyBuf, 0, read);
                    crc = UpdateCrc(crc, copyBuf, 0, read);
                }
            }
            WriteBigEndianUInt32(outFs, crc ^ 0xFFFFFFFFu);

            WriteChunk(outFs, iendType, Array.Empty<byte>());
        }

        private static void SetGenVar(string name, object value)
        {
            FieldInfo f = typeof(GenVars).GetField(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (f != null && f.FieldType.IsInstanceOfType(value))
            {
                f.SetValue(null, value);
                return;
            }
            PropertyInfo p = typeof(GenVars).GetProperty(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (p != null && p.CanWrite && p.PropertyType.IsInstanceOfType(value))
            {
                p.SetValue(null, value);
            }
        }

        private static void SetGenVarVector2D(string name, double x, double y)
        {
            FieldInfo f = typeof(GenVars).GetField(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (f != null)
            {
                object vec = f.FieldType == typeof(Vector2)
                    ? (object)new Vector2((float)x, (float)y)
                    : Activator.CreateInstance(f.FieldType, new object[] { x, y });
                if (vec != null && f.FieldType.IsInstanceOfType(vec))
                {
                    f.SetValue(null, vec);
                    return;
                }
            }
            PropertyInfo p = typeof(GenVars).GetProperty(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (p != null && p.CanWrite)
            {
                object vec = p.PropertyType == typeof(Vector2)
                    ? (object)new Vector2((float)x, (float)y)
                    : Activator.CreateInstance(p.PropertyType, new object[] { x, y });
                if (vec != null && p.PropertyType.IsInstanceOfType(vec))
                {
                    p.SetValue(null, vec);
                }
            }
        }

        private static void SetMemberValue(object target, string name, object value)
        {
            Type t = target.GetType();
            FieldInfo f = t.GetField(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance);
            if (f != null && f.FieldType.IsInstanceOfType(value))
            {
                f.SetValue(target, value);
                return;
            }
            PropertyInfo p = t.GetProperty(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance);
            if (p != null && p.CanWrite && p.PropertyType.IsInstanceOfType(value))
            {
                p.SetValue(target, value);
            }
        }
    }
}
