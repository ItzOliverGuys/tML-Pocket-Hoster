using System;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameContent.Generation;
using Terraria.ID;
using Terraria.IO;
using Terraria.Localization;
using Terraria.ModLoader;
using Terraria.WorldBuilding;

namespace PocketHosterAwgBridge
{
    /// <summary>
    /// Temporary server-side bridge mod used during headless world generation:
    /// keeps vanilla passes intact during ModifyWorldGenTasks so mods loaded alphabetically after
    /// this bridge (Q-Z) can still anchor onto vanilla passes via FindIndex(), then at execution
    /// time disables vanilla terrain/biome passes via GenPass.Disable(), loads a Terra AWG .wld
    /// into Main.tile, reconstructs GenVars (including shimmerPosition so Final Cleanup's
    /// ShimmerCleanUp() never throws IndexOutOfRangeException), and lets all selected content mods
    /// run their own GenPass hooks and PostWorldGen() on top of the AWG world.
    /// </summary>
    public class AwgBridgeSystem : ModSystem
    {
        private const string EnvAwgWldPath = "POCKET_HOSTER_AWG_WLD";
        private const string EnvSkipPasses = "POCKET_HOSTER_AWG_SKIP_PASSES";
        private const string BridgePassName = "PocketHoster: Load Terra AWG Base World";

        private static readonly FieldInfo PassLegacyMethodField =
            typeof(PassLegacy).GetField("_method", BindingFlags.Instance | BindingFlags.NonPublic);

        private static volatile bool _inAwgWorldGen;
        private static bool _netHookInstalled;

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
