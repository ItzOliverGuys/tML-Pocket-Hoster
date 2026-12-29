using System;
using System.Globalization;
using System.IO;
using System.Text.RegularExpressions;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.Chat;
using Terraria.ID;
using Terraria.Localization;
using Terraria.ModLoader;
using Terraria.Utilities;

namespace PocketHosterHardmode
{
    /// <summary>
    /// Server-only companion mod (side = Server, zero client download required) that customizes
    /// Terraria Hardmode biome generation when Wall of Flesh is defeated and optional Hardmode
    /// ore tiers when altars are smashed.
    ///
    /// Dormant unless a matching `&lt;WorldName&gt;.hardmode.json` sidecar file exists next to
    /// the loaded `.wld` file.
    /// </summary>
    public sealed class HardmodeWorldgenSystem : ModSystem
    {
        private sealed class HardmodeSettings
        {
            public string Pattern = "vanilla_v";
            public float WidthScale = 1.0f;
            public bool ProtectSpawn;
            public bool ProtectJungle;
            public bool ProtectSnow;
            public bool ProtectDesert;
            public bool ProtectDungeonTemple = true;
            public bool ProtectModded = true;
            public string Ores = "vanilla";

            public bool HasCustomStripeOrProtection =>
                !string.Equals(Pattern, "vanilla_v", StringComparison.OrdinalIgnoreCase) ||
                Math.Abs(WidthScale - 1.0f) > 0.04f ||
                ProtectSpawn ||
                ProtectJungle ||
                ProtectSnow ||
                ProtectDesert ||
                ProtectDungeonTemple ||
                ProtectModded;

            public bool IsActive =>
                HasCustomStripeOrProtection ||
                !string.Equals(Ores, "vanilla", StringComparison.OrdinalIgnoreCase);
        }

        private static HardmodeSettings _activeConfig;
        private static bool _hooksInstalled;
        private static bool _inCustomHardmode;
        private static bool _inExtraAltarOre;

        private static int _tileCorruptJungleGrass = -1;
        private static int _tileCrimsonJungleGrass = -1;
        private static int _tileDesertFossil = -1;
        private static int _wallLihzahrdUnsafe = -1;
        private static int _wallStone = -1;
        private static int _wallEbonstoneUnsafe = -1;
        private static int _wallCrimstoneUnsafe = -1;
        private static int _wallPearlstoneUnsafe = -1;
        private static int _wallHardenedSand = -1;
        private static int _wallCorruptHardenedSand = -1;
        private static int _wallCrimsonHardenedSand = -1;
        private static int _wallHallowHardenedSand = -1;
        private static int _wallSandstone = -1;
        private static int _wallCorruptSandstone = -1;
        private static int _wallCrimsonSandstone = -1;
        private static int _wallHallowSandstone = -1;
        private static int _wallGrassUnsafe = -1;
        private static int _wallCorruptGrassUnsafe = -1;
        private static int _wallCrimsonGrassUnsafe = -1;
        private static int _wallHallowedGrassUnsafe = -1;
        private static bool _idsResolved;

        private static int TryTileId(params string[] names)
        {
            foreach (string name in names)
            {
                if (TileID.Search.TryGetId(name, out int id))
                    return id;
            }
            return -1;
        }

        private static int TryWallId(params string[] names)
        {
            foreach (string name in names)
            {
                if (WallID.Search.TryGetId(name, out int id))
                    return id;
            }
            return -1;
        }

        private static void EnsureIdsResolved()
        {
            if (_idsResolved)
                return;
            _idsResolved = true;

            _tileCorruptJungleGrass = TryTileId("CorruptJungleGrass");
            _tileCrimsonJungleGrass = TryTileId("CrimsonJungleGrass");
            _tileDesertFossil = TryTileId("DesertFossil");

            _wallLihzahrdUnsafe = TryWallId("LihzahrdBrickUnsafe");
            _wallStone = TryWallId("Stone");
            _wallEbonstoneUnsafe = TryWallId("EbonstoneUnsafe");
            _wallCrimstoneUnsafe = TryWallId("CrimstoneUnsafe");
            _wallPearlstoneUnsafe = TryWallId("PearlstoneBrickUnsafe", "HallowCavernUnsafe1", "PearlstoneBrick");
            _wallHardenedSand = TryWallId("HardenedSand");
            _wallCorruptHardenedSand = TryWallId("CorruptHardenedSand");
            _wallCrimsonHardenedSand = TryWallId("CrimsonHardenedSand");
            _wallHallowHardenedSand = TryWallId("HallowHardenedSand");
            _wallSandstone = TryWallId("Sandstone");
            _wallCorruptSandstone = TryWallId("CorruptSandstone");
            _wallCrimsonSandstone = TryWallId("CrimsonSandstone");
            _wallHallowSandstone = TryWallId("HallowSandstone");
            _wallGrassUnsafe = TryWallId("GrassUnsafe");
            _wallCorruptGrassUnsafe = TryWallId("CorruptGrassUnsafe");
            _wallCrimsonGrassUnsafe = TryWallId("CrimsonGrassUnsafe");
            _wallHallowedGrassUnsafe = TryWallId("HallowedGrassUnsafe");
        }

        public override void Load()
        {
            EnsureIdsResolved();
            if (!_hooksInstalled)
            {
                On_WorldGen.StartHardmode += InterceptStartHardmode;
                On_WorldGen.SmashAltar += InterceptSmashAltar;
                _hooksInstalled = true;
            }
        }

        public override void Unload()
        {
            _activeConfig = null;
            _inCustomHardmode = false;
            _inExtraAltarOre = false;
            if (_hooksInstalled)
            {
                On_WorldGen.StartHardmode -= InterceptStartHardmode;
                On_WorldGen.SmashAltar -= InterceptSmashAltar;
                _hooksInstalled = false;
            }
        }

        public override void OnWorldLoad()
        {
            EnsureIdsResolved();
            _activeConfig = LoadSidecarConfig();
            if (_activeConfig != null && _activeConfig.IsActive)
            {
                string msg =
                    $"[PocketHoster Hardmode] Active for '{Main.worldName}': pattern={_activeConfig.Pattern}, " +
                    $"width={_activeConfig.WidthScale:0.00}x, ores={_activeConfig.Ores}, " +
                    $"protect=[spawn={_activeConfig.ProtectSpawn},jungle={_activeConfig.ProtectJungle}," +
                    $"snow={_activeConfig.ProtectSnow},desert={_activeConfig.ProtectDesert}," +
                    $"dungeon={_activeConfig.ProtectDungeonTemple},modded={_activeConfig.ProtectModded}]";
                Mod.Logger.Info(msg);
                Console.WriteLine(msg);
            }
        }

        public override void OnWorldUnload()
        {
            _activeConfig = null;
        }

        private static HardmodeSettings LoadSidecarConfig()
        {
            try
            {
                string worldPath = Main.worldPathName;
                if (string.IsNullOrWhiteSpace(worldPath))
                    worldPath = Main.ActiveWorldFileData?.Path;
                if (string.IsNullOrWhiteSpace(worldPath))
                    return null;

                string jsonPath = Path.ChangeExtension(worldPath, ".hardmode.json");
                if (!File.Exists(jsonPath))
                    return null;

                string raw = File.ReadAllText(jsonPath);
                if (string.IsNullOrWhiteSpace(raw))
                    return null;

                var cfg = new HardmodeSettings
                {
                    Pattern = ReadJsonString(raw, "pattern", "vanilla_v").Trim().ToLowerInvariant(),
                    WidthScale = Math.Clamp(ReadJsonFloat(raw, "widthScale", 1.0f), 0.3f, 2.0f),
                    ProtectSpawn = ReadJsonBool(raw, "protectSpawn", false),
                    ProtectJungle = ReadJsonBool(raw, "protectJungle", false),
                    ProtectSnow = ReadJsonBool(raw, "protectSnow", false),
                    ProtectDesert = ReadJsonBool(raw, "protectDesert", false),
                    ProtectDungeonTemple = ReadJsonBool(raw, "protectDungeonTemple", true),
                    ProtectModded = ReadJsonBool(raw, "protectModded", true),
                    Ores = ReadJsonString(raw, "ores", "vanilla").Trim().ToLowerInvariant(),
                };
                return cfg.IsActive ? cfg : null;
            }
            catch (Exception ex)
            {
                Console.WriteLine($"[PocketHoster Hardmode] Failed to read sidecar config: {ex.Message}");
                return null;
            }
        }

        private void InterceptStartHardmode(On_WorldGen.orig_StartHardmode orig)
        {
            HardmodeSettings cfg = _activeConfig ?? LoadSidecarConfig();
            if (cfg == null || !cfg.IsActive || _inCustomHardmode)
            {
                orig();
                return;
            }

            if (Main.hardMode)
                return;

            _inCustomHardmode = true;
            try
            {
                EnsureIdsResolved();

                if (!cfg.HasCustomStripeOrProtection)
                {
                    orig();
                    if (cfg.Ores == "auto_wof")
                    {
                        SpawnAllHardmodeOres(allSixTiers: true);
                        BroadcastInfo("All 6 Hardmode ore tiers have blessed your world!");
                    }
                    return;
                }

                Main.hardMode = true;
                if (Main.ActiveWorldFileData != null)
                    Main.ActiveWorldFileData.IsHardMode = true;

                EnsureSavedHardmodeOres();

                if (cfg.Pattern == "disabled")
                {
                    Mod.Logger.Info("[PocketHoster Hardmode] Hardmode activated with V-stripe disabled.");
                    BroadcastInfo("Hardmode has begun! (Hallow/Evil V-stripe disabled by world config.)");
                }
                else
                {
                    int converted = ApplyCustomHardmodePattern(cfg);
                    Mod.Logger.Info(
                        $"[PocketHoster Hardmode] Applied pattern '{cfg.Pattern}' ({cfg.WidthScale:0.00}x) -> {converted} tiles converted.");
                    BroadcastInfo($"The ancient spirits of light and dark have been released ({cfg.Pattern.Replace('_', ' ')}).");
                }

                if (cfg.Ores == "auto_wof")
                {
                    SpawnAllHardmodeOres(allSixTiers: true);
                    BroadcastInfo("All 6 Hardmode ore tiers have blessed your world!");
                }

                if (Main.netMode == NetmodeID.Server)
                {
                    NetMessage.SendData(MessageID.WorldData);
                }
            }
            catch (Exception ex)
            {
                Mod.Logger.Error($"[PocketHoster Hardmode] Custom StartHardmode failed, falling back to vanilla: {ex}");
                Main.hardMode = false;
                orig();
            }
            finally
            {
                _inCustomHardmode = false;
            }
        }

        private void InterceptSmashAltar(On_WorldGen.orig_SmashAltar orig, int i, int j)
        {
            orig(i, j);

            if (_inExtraAltarOre)
                return;

            HardmodeSettings cfg = _activeConfig;
            if (cfg == null || cfg.Ores != "all6" || !Main.hardMode)
                return;

            _inExtraAltarOre = true;
            try
            {
                int tierIndex = (WorldGen.altarCount - 1) % 3;
                if (tierIndex < 0)
                    tierIndex = 0;

                int altOre = tierIndex switch
                {
                    0 => WorldGen.SavedOreTiers.Cobalt == TileID.Cobalt ? TileID.Palladium : TileID.Cobalt,
                    1 => WorldGen.SavedOreTiers.Mythril == TileID.Mythril ? TileID.Orichalcum : TileID.Mythril,
                    _ => WorldGen.SavedOreTiers.Adamantite == TileID.Adamantite ? TileID.Titanium : TileID.Adamantite,
                };

                int cycle = Math.Max(1, (WorldGen.altarCount - 1) / 3 + 1);
                SpawnHardmodeOreTier(altOre, tierIndex, cycle);
            }
            catch (Exception ex)
            {
                Mod.Logger.Warn($"[PocketHoster Hardmode] All-6-ores altar hook warning: {ex.Message}");
            }
            finally
            {
                _inExtraAltarOre = false;
            }
        }

        private static void EnsureSavedHardmodeOres()
        {
            UnifiedRandom rng = WorldGen.genRand ?? Main.rand ?? new UnifiedRandom();
            if (WorldGen.SavedOreTiers.Cobalt <= 0)
                WorldGen.SavedOreTiers.Cobalt = rng.Next(2) == 0 ? TileID.Cobalt : TileID.Palladium;
            if (WorldGen.SavedOreTiers.Mythril <= 0)
                WorldGen.SavedOreTiers.Mythril = rng.Next(2) == 0 ? TileID.Mythril : TileID.Orichalcum;
            if (WorldGen.SavedOreTiers.Adamantite <= 0)
                WorldGen.SavedOreTiers.Adamantite = rng.Next(2) == 0 ? TileID.Adamantite : TileID.Titanium;
        }

        private static void SpawnAllHardmodeOres(bool allSixTiers)
        {
            EnsureSavedHardmodeOres();
            if (allSixTiers)
            {
                SpawnHardmodeOreTier(TileID.Cobalt, 0, 1);
                SpawnHardmodeOreTier(TileID.Palladium, 0, 1);
                SpawnHardmodeOreTier(TileID.Mythril, 1, 1);
                SpawnHardmodeOreTier(TileID.Orichalcum, 1, 1);
                SpawnHardmodeOreTier(TileID.Adamantite, 2, 1);
                SpawnHardmodeOreTier(TileID.Titanium, 2, 1);
            }
            else
            {
                SpawnHardmodeOreTier(WorldGen.SavedOreTiers.Cobalt, 0, 1);
                SpawnHardmodeOreTier(WorldGen.SavedOreTiers.Mythril, 1, 1);
                SpawnHardmodeOreTier(WorldGen.SavedOreTiers.Adamantite, 2, 1);
            }
        }

        private static void SpawnHardmodeOreTier(int tileType, int tierIndex, int cycle)
        {
            UnifiedRandom rng = WorldGen.genRand ?? Main.rand ?? new UnifiedRandom();
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            double scale = w / 4200.0;
            double baseCount = tierIndex switch
            {
                0 => 220.0,
                1 => 170.0,
                _ => 125.0,
            };
            int veins = Math.Max(15, (int)(baseCount * scale / Math.Max(1, cycle)));

            int minY = tierIndex switch
            {
                0 => Math.Max(80, (int)Main.worldSurface + 20),
                1 => Math.Max(120, (int)Main.rockLayer),
                _ => Math.Max(160, (int)((Main.rockLayer + (h - 200)) * 0.5)),
            };
            int maxY = Math.Max(minY + 40, h - 220);

            for (int k = 0; k < veins; k++)
            {
                int x = rng.Next(100, Math.Max(101, w - 100));
                int y = rng.Next(minY, maxY);
                if (Main.tile[x, y].HasTile && Main.tile[x, y].TileType == TileID.Stone)
                {
                    WorldGen.OreRunner(x, y, rng.Next(4, 8), rng.Next(4, 8), (ushort)tileType);
                }
            }
        }

        private static int ApplyCustomHardmodePattern(HardmodeSettings cfg)
        {
            UnifiedRandom rng = WorldGen.genRand ?? Main.rand ?? new UnifiedRandom();
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            bool hallowOnLeft = rng.Next(2) == 0;
            bool isCrimson = WorldGen.crimson;

            int converted = 0;
            int baseHalfWidth = Math.Max(18, (int)(w * 0.032f * cfg.WidthScale));

            if (cfg.Pattern == "pockets")
            {
                int pocketRx = Math.Max(60, (int)(w * 0.055f * cfg.WidthScale));
                int pocketRy = Math.Max(55, (int)(h * 0.11f * Math.Clamp(cfg.WidthScale, 0.5f, 1.6f)));
                int cy = Math.Clamp((int)((Main.rockLayer + (h - 220)) * 0.48), (int)Main.worldSurface + 80, h - 260);
                int leftCx = Math.Clamp((int)(w * 0.27), pocketRx + 80, w / 2 - 140);
                int rightCx = Math.Clamp((int)(w * 0.73), w / 2 + 140, w - pocketRx - 80);

                converted += PaintOvalBiome(hallowOnLeft ? leftCx : rightCx, cy, pocketRx, pocketRy, isHallow: true, isCrimson: isCrimson, cfg: cfg);
                converted += PaintOvalBiome(hallowOnLeft ? rightCx : leftCx, cy, pocketRx, pocketRy, isHallow: false, isCrimson: isCrimson, cfg: cfg);
                return converted;
            }

            if (cfg.Pattern == "columns")
            {
                int colHalf = Math.Max(30, (int)(w * 0.028f * cfg.WidthScale));
                int leftX = Math.Clamp((int)(w * 0.26), colHalf + 90, w / 2 - 160);
                int rightX = Math.Clamp((int)(w * 0.74), w / 2 + 160, w - colHalf - 90);

                converted += PaintBand(leftX, leftX, colHalf, isHallow: hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
                converted += PaintBand(rightX, rightX, colHalf, isHallow: !hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
                return converted;
            }

            if (cfg.Pattern == "outer_edges")
            {
                int edgeHalf = Math.Max(28, (int)(w * 0.026f * cfg.WidthScale));
                int leftX = Math.Clamp((int)(w * 0.14), edgeHalf + 140, w / 3);
                int rightX = Math.Clamp((int)(w * 0.86), (w * 2) / 3, w - edgeHalf - 140);

                converted += PaintBand(leftX, leftX + (int)(w * 0.03), edgeHalf, isHallow: hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
                converted += PaintBand(rightX, rightX - (int)(w * 0.03), edgeHalf, isHallow: !hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
                return converted;
            }

            float widthMult = cfg.Pattern switch
            {
                "narrow_v" => 0.55f,
                "wide_v" => 1.45f,
                _ => 1.0f,
            };
            float spreadFrac = cfg.Pattern switch
            {
                "narrow_v" => 0.18f,
                "wide_v" => 0.30f,
                _ => 0.24f,
            };

            int halfW = Math.Max(16, (int)(baseHalfWidth * widthMult));
            int bottomCenter = w / 2 + rng.Next(-w / 24, w / 24 + 1);
            int topLeft = Math.Clamp(bottomCenter - (int)(w * spreadFrac), 160, w / 2 - 120);
            int topRight = Math.Clamp(bottomCenter + (int)(w * spreadFrac), w / 2 + 120, w - 160);

            converted += PaintBand(topLeft, bottomCenter - halfW / 2, halfW, isHallow: hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
            converted += PaintBand(topRight, bottomCenter + halfW / 2, halfW, isHallow: !hallowOnLeft, isCrimson: isCrimson, cfg: cfg);
            return converted;
        }

        private static int PaintBand(int topX, int bottomX, int halfWidth, bool isHallow, bool isCrimson, HardmodeSettings cfg)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            int yStart = 20;
            int yEnd = Math.Max(yStart + 50, h - 195);
            int converted = 0;

            for (int y = yStart; y < yEnd; y++)
            {
                float t = (float)(y - yStart) / Math.Max(1, yEnd - yStart);
                int cx = (int)Math.Round(topX + (bottomX - topX) * t);
                int jitter = (int)(Math.Sin(y * 0.035) * 6.0 + Math.Cos(y * 0.017) * 4.0);
                int x0 = Math.Max(42, cx - halfWidth + jitter);
                int x1 = Math.Min(w - 42, cx + halfWidth + jitter);

                for (int x = x0; x <= x1; x++)
                {
                    if (TryConvertTile(x, y, isHallow, isCrimson, cfg))
                        converted++;
                }
            }
            return converted;
        }

        private static int PaintOvalBiome(int cx, int cy, int rx, int ry, bool isHallow, bool isCrimson, HardmodeSettings cfg)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            int x0 = Math.Max(45, cx - rx);
            int x1 = Math.Min(w - 45, cx + rx);
            int y0 = Math.Max(45, cy - ry);
            int y1 = Math.Min(h - 205, cy + ry);
            int converted = 0;

            double invRx2 = 1.0 / Math.Max(1, rx * rx);
            double invRy2 = 1.0 / Math.Max(1, ry * ry);

            for (int x = x0; x <= x1; x++)
            {
                double dx2 = (x - cx) * (double)(x - cx) * invRx2;
                for (int y = y0; y <= y1; y++)
                {
                    double dy2 = (y - cy) * (double)(y - cy) * invRy2;
                    double edgeNoise = 0.08 * Math.Sin(x * 0.06 + y * 0.04);
                    if (dx2 + dy2 <= 1.0 + edgeNoise)
                    {
                        if (TryConvertTile(x, y, isHallow, isCrimson, cfg))
                            converted++;
                    }
                }
            }
            return converted;
        }

        private static bool TryConvertTile(int x, int y, bool isHallow, bool isCrimson, HardmodeSettings cfg)
        {
            if (cfg.ProtectSpawn && Math.Abs(x - Main.spawnTileX) <= 140)
                return false;

            Tile tile = Main.tile[x, y];
            ushort wall = tile.WallType;
            bool hasTile = tile.HasTile;
            ushort tt = hasTile ? tile.TileType : (ushort)0;

            if (cfg.ProtectModded && ((hasTile && tt >= TileID.Count) || wall >= WallID.Count))
                return false;

            if (cfg.ProtectDungeonTemple && (IsDungeonOrTempleTile(tt, hasTile) || IsDungeonOrTempleWall(wall)))
                return false;

            if (cfg.ProtectJungle && hasTile && (tt == TileID.JungleGrass || tt == TileID.Mud || tt == TileID.Hive || tt == TileID.CrispyHoneyBlock))
                return false;

            if (cfg.ProtectSnow && hasTile && (tt == TileID.SnowBlock || tt == TileID.IceBlock || tt == TileID.BreakableIce || tt == TileID.Slush || tt == TileID.CorruptIce || tt == TileID.FleshIce || tt == TileID.HallowedIce))
                return false;

            if (cfg.ProtectDesert && hasTile && (tt == TileID.Sand || tt == TileID.HardenedSand || tt == TileID.Sandstone || tt == TileID.Ebonsand || tt == TileID.Crimsand || tt == TileID.Pearlsand || (_tileDesertFossil > 0 && tt == _tileDesertFossil)))
                return false;

            bool changed = false;
            if (hasTile)
            {
                ushort target = tt;
                if (isHallow)
                {
                    target = tt switch
                    {
                        TileID.Stone or TileID.Ebonstone or TileID.Crimstone => TileID.Pearlstone,
                        TileID.Sand or TileID.Ebonsand or TileID.Crimsand => TileID.Pearlsand,
                        TileID.HardenedSand or TileID.CorruptHardenedSand or TileID.CrimsonHardenedSand => TileID.HallowHardenedSand,
                        TileID.Sandstone or TileID.CorruptSandstone or TileID.CrimsonSandstone => TileID.HallowSandstone,
                        TileID.IceBlock or TileID.CorruptIce or TileID.FleshIce => TileID.HallowedIce,
                        TileID.Grass or TileID.CorruptGrass or TileID.CrimsonGrass => TileID.HallowedGrass,
                        _ => tt,
                    };
                }
                else if (isCrimson)
                {
                    if (tt == TileID.JungleGrass && _tileCrimsonJungleGrass > 0)
                        target = (ushort)_tileCrimsonJungleGrass;
                    else
                        target = tt switch
                        {
                            TileID.Stone or TileID.Ebonstone or TileID.Pearlstone => TileID.Crimstone,
                            TileID.Sand or TileID.Ebonsand or TileID.Pearlsand => TileID.Crimsand,
                            TileID.HardenedSand or TileID.CorruptHardenedSand or TileID.HallowHardenedSand => TileID.CrimsonHardenedSand,
                            TileID.Sandstone or TileID.CorruptSandstone or TileID.HallowSandstone => TileID.CrimsonSandstone,
                            TileID.IceBlock or TileID.CorruptIce or TileID.HallowedIce => TileID.FleshIce,
                            TileID.Grass or TileID.CorruptGrass or TileID.HallowedGrass => TileID.CrimsonGrass,
                            _ => tt,
                        };
                }
                else
                {
                    if (tt == TileID.JungleGrass && _tileCorruptJungleGrass > 0)
                        target = (ushort)_tileCorruptJungleGrass;
                    else
                        target = tt switch
                        {
                            TileID.Stone or TileID.Crimstone or TileID.Pearlstone => TileID.Ebonstone,
                            TileID.Sand or TileID.Crimsand or TileID.Pearlsand => TileID.Ebonsand,
                            TileID.HardenedSand or TileID.CrimsonHardenedSand or TileID.HallowHardenedSand => TileID.CorruptHardenedSand,
                            TileID.Sandstone or TileID.CrimsonSandstone or TileID.HallowSandstone => TileID.CorruptSandstone,
                            TileID.IceBlock or TileID.FleshIce or TileID.HallowedIce => TileID.CorruptIce,
                            TileID.Grass or TileID.CrimsonGrass or TileID.HallowedGrass => TileID.CorruptGrass,
                            _ => tt,
                        };
                }

                if (target != tt)
                {
                    tile.TileType = target;
                    changed = true;
                }
            }

            if (wall > 0 && wall < WallID.Count)
            {
                int targetWall = ConvertWallId(wall, isHallow, isCrimson);
                if (targetWall > 0 && targetWall != wall)
                {
                    tile.WallType = (ushort)targetWall;
                    changed = true;
                }
            }

            return changed;
        }

        private static int ConvertWallId(int wall, bool isHallow, bool isCrimson)
        {
            if (isHallow)
            {
                if (_wallPearlstoneUnsafe > 0 && (wall == _wallStone || wall == _wallEbonstoneUnsafe || wall == _wallCrimstoneUnsafe))
                    return _wallPearlstoneUnsafe;
                if (_wallHallowHardenedSand > 0 && (wall == _wallHardenedSand || wall == _wallCorruptHardenedSand || wall == _wallCrimsonHardenedSand))
                    return _wallHallowHardenedSand;
                if (_wallHallowSandstone > 0 && (wall == _wallSandstone || wall == _wallCorruptSandstone || wall == _wallCrimsonSandstone))
                    return _wallHallowSandstone;
                if (_wallHallowedGrassUnsafe > 0 && (wall == _wallGrassUnsafe || wall == _wallCorruptGrassUnsafe || wall == _wallCrimsonGrassUnsafe))
                    return _wallHallowedGrassUnsafe;
            }
            else if (isCrimson)
            {
                if (_wallCrimstoneUnsafe > 0 && (wall == _wallStone || wall == _wallEbonstoneUnsafe || wall == _wallPearlstoneUnsafe))
                    return _wallCrimstoneUnsafe;
                if (_wallCrimsonHardenedSand > 0 && (wall == _wallHardenedSand || wall == _wallCorruptHardenedSand || wall == _wallHallowHardenedSand))
                    return _wallCrimsonHardenedSand;
                if (_wallCrimsonSandstone > 0 && (wall == _wallSandstone || wall == _wallCorruptSandstone || wall == _wallHallowSandstone))
                    return _wallCrimsonSandstone;
                if (_wallCrimsonGrassUnsafe > 0 && (wall == _wallGrassUnsafe || wall == _wallCorruptGrassUnsafe || wall == _wallHallowedGrassUnsafe))
                    return _wallCrimsonGrassUnsafe;
            }
            else
            {
                if (_wallEbonstoneUnsafe > 0 && (wall == _wallStone || wall == _wallCrimstoneUnsafe || wall == _wallPearlstoneUnsafe))
                    return _wallEbonstoneUnsafe;
                if (_wallCorruptHardenedSand > 0 && (wall == _wallHardenedSand || wall == _wallCrimsonHardenedSand || wall == _wallHallowHardenedSand))
                    return _wallCorruptHardenedSand;
                if (_wallCorruptSandstone > 0 && (wall == _wallSandstone || wall == _wallCrimsonSandstone || wall == _wallHallowSandstone))
                    return _wallCorruptSandstone;
                if (_wallCorruptGrassUnsafe > 0 && (wall == _wallGrassUnsafe || wall == _wallCrimsonGrassUnsafe || wall == _wallHallowedGrassUnsafe))
                    return _wallCorruptGrassUnsafe;
            }
            return wall;
        }

        private static bool IsDungeonOrTempleTile(ushort tt, bool hasTile) =>
            hasTile && (
                tt == TileID.BlueDungeonBrick || tt == TileID.GreenDungeonBrick || tt == TileID.PinkDungeonBrick ||
                tt == TileID.CrackedBlueDungeonBrick || tt == TileID.CrackedGreenDungeonBrick || tt == TileID.CrackedPinkDungeonBrick ||
                tt == TileID.LihzahrdBrick);

        private static bool IsDungeonOrTempleWall(ushort wall) =>
            wall == WallID.BlueDungeonUnsafe || wall == WallID.GreenDungeonUnsafe || wall == WallID.PinkDungeonUnsafe ||
            wall == WallID.BlueDungeonSlabUnsafe || wall == WallID.GreenDungeonSlabUnsafe || wall == WallID.PinkDungeonSlabUnsafe ||
            wall == WallID.BlueDungeonTileUnsafe || wall == WallID.GreenDungeonTileUnsafe || wall == WallID.PinkDungeonTileUnsafe ||
            (_wallLihzahrdUnsafe > 0 && wall == _wallLihzahrdUnsafe);

        private static void BroadcastInfo(string text)
        {
            if (Main.netMode == NetmodeID.Server)
            {
                ChatHelper.BroadcastChatMessage(NetworkText.FromLiteral(text), new Color(255, 220, 120));
            }
            Console.WriteLine($"[PocketHoster Hardmode] {text}");
        }

        private static string ReadJsonString(string json, string key, string fallback)
        {
            Match m = Regex.Match(json, $"\"{Regex.Escape(key)}\"\\s*:\\s*\"([^\"]*)\"", RegexOptions.IgnoreCase);
            return m.Success ? m.Groups[1].Value : fallback;
        }

        private static bool ReadJsonBool(string json, string key, bool fallback)
        {
            Match m = Regex.Match(json, $"\"{Regex.Escape(key)}\"\\s*:\\s*(true|false)", RegexOptions.IgnoreCase);
            return m.Success ? m.Groups[1].Value.Equals("true", StringComparison.OrdinalIgnoreCase) : fallback;
        }

        private static float ReadJsonFloat(string json, string key, float fallback)
        {
            Match m = Regex.Match(json, $"\"{Regex.Escape(key)}\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)", RegexOptions.IgnoreCase);
            return m.Success && float.TryParse(m.Groups[1].Value, NumberStyles.Float, CultureInfo.InvariantCulture, out float v)
                ? v
                : fallback;
        }
    }
}
