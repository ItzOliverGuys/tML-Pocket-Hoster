using System;
using System.Collections.Generic;
using System.IO;
using System.Reflection;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.GameContent.Generation;
using Terraria.ID;
using Terraria.IO;
using Terraria.ModLoader;
using Terraria.WorldBuilding;

namespace PocketHosterAwgBridge
{
    /// <summary>
    /// Temporary server-side bridge mod used during headless world generation:
    /// strips vanilla terrain/biome passes, loads a Terra AWG .wld into Main.tile,
    /// reconstructs GenVars from the loaded tiles, and lets selected content mods
    /// run their own GenPass hooks and PostWorldGen() on top of the AWG world.
    /// </summary>
    public class AwgBridgeSystem : ModSystem
    {
        private const string EnvAwgWldPath = "POCKET_HOSTER_AWG_WLD";
        private const string EnvSkipPasses = "POCKET_HOSTER_AWG_SKIP_PASSES";

        private static readonly FieldInfo PassLegacyMethodField =
            typeof(PassLegacy).GetField("_method", BindingFlags.Instance | BindingFlags.NonPublic);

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
            var kept = new List<GenPass>();
            int removedVanilla = 0;
            int skippedCustom = 0;

            foreach (GenPass pass in tasks)
            {
                if (skipSet.Contains(pass.Name))
                {
                    skippedCustom++;
                    continue;
                }

                bool isVanillaPass = IsVanillaPass(pass, terrariaAssembly);
                if (!isVanillaPass || pass.Name == "Final Cleanup")
                {
                    kept.Add(pass);
                }
                else
                {
                    removedVanilla++;
                }
            }

            tasks.Clear();
            tasks.Add(new PassLegacy("PocketHoster: Load Terra AWG Base World", (progress, _) =>
            {
                progress.Message = "Loading Terra AWG base world into memory...";
                LoadAwgWorldAndPopulateGenVars(awgPath);
            }));
            tasks.AddRange(kept);

            totalWeight = 0.0;
            foreach (GenPass p in tasks)
                totalWeight += p.Weight;

            Mod.Logger.Info(
                $"[AWG Bridge] Replaced {removedVanilla} vanilla passes (skipped {skippedCustom}) with '{Path.GetFileName(awgPath)}'; running {kept.Count} modded/cleanup passes.");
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
            string originalWorldPath = Main.worldPathName;
            WorldFileData originalFileData = Main.ActiveWorldFileData;

            try
            {
                Main.worldPathName = awgWldPath;
                WorldFileData meta = WorldFile.GetAllMetadata(awgWldPath, false);
                if (meta != null)
                    Main.ActiveWorldFileData = meta;

                InvokeLoadWorld();
            }
            finally
            {
                Main.worldPathName = originalWorldPath;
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

            int dungeonSide = Main.dungeonX < w / 2 ? -1 : 1;
            SetGenVar("dungeonX", Main.dungeonX);
            SetGenVar("dungeonY", Main.dungeonY);
            SetGenVar("dungeonLocation", Main.dungeonX);
            SetGenVar("dungeonSide", dungeonSide);
            SetGenVar("leftBeachEnd", 380);
            SetGenVar("rightBeachStart", w - 380);

            int snowMinX = w, snowMaxX = 0;
            int jungleMinX = w, jungleMaxX = 0;
            int desertMinX = w, desertMaxX = 0, desertMinY = h, desertMaxY = 0;
            int templeMinX = w, templeMaxX = 0, templeMinY = h, templeMaxY = 0;

            for (int x = 50; x < w - 50; x += 4)
            {
                for (int y = 40; y < h - 200; y += 4)
                {
                    Tile tile = Main.tile[x, y];
                    if (!tile.HasTile)
                        continue;

                    ushort t = tile.TileType;
                    if (t == TileID.SnowBlock || t == TileID.IceBlock)
                    {
                        if (x < snowMinX) snowMinX = x;
                        if (x > snowMaxX) snowMaxX = x;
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
            }
            SetGenVar("snowOriginLeft", snowMinX);
            SetGenVar("snowOriginRight", snowMaxX);

            if (jungleMinX >= jungleMaxX)
            {
                jungleMinX = dungeonSide < 0 ? (int)(w * 0.62) : (int)(w * 0.18);
                jungleMaxX = jungleMinX + w / 5;
            }
            SetGenVar("jungleMinX", jungleMinX);
            SetGenVar("jungleMaxX", jungleMaxX);
            SetGenVar("jungleOriginX", (jungleMinX + jungleMaxX) / 2);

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
            SetGenVar("structures", structures);

            if (WorldGen.SavedOreTiers.Copper > 0) SetGenVar("copper", WorldGen.SavedOreTiers.Copper);
            if (WorldGen.SavedOreTiers.Iron > 0) SetGenVar("iron", WorldGen.SavedOreTiers.Iron);
            if (WorldGen.SavedOreTiers.Silver > 0) SetGenVar("silver", WorldGen.SavedOreTiers.Silver);
            if (WorldGen.SavedOreTiers.Gold > 0) SetGenVar("gold", WorldGen.SavedOreTiers.Gold);

            Mod.Logger.Info(
                $"[AWG Bridge] Reconstructed GenVars: size={w}x{h}, dungeonSide={dungeonSide} ({Main.dungeonX},{Main.dungeonY}), " +
                $"jungle=[{jungleMinX}..{jungleMaxX}], desert={desertRect}");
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
