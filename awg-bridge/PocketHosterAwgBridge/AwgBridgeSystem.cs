using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Linq.Expressions;
using System.Reflection;
using System.Runtime.CompilerServices;
using Microsoft.Xna.Framework;
using Terraria;
using Terraria.DataStructures;
using Terraria.GameContent.Generation;
using Terraria.ID;
using Terraria.IO;
using Terraria.Localization;
using Terraria.ModLoader;
using Terraria.ModLoader.IO;
using Terraria.Utilities;
using Terraria.WorldBuilding;

namespace PocketHosterAwgBridge
{
    /// <summary>
    /// Universal server-side bridge mod making Terra AWG base worlds fully compatible with
    /// modded WorldGen structures and biomes (Thorium, Calamity, Remnants, Lunar Veil/Stellamod,
    /// Split, Starlight River, Stars Above, SubworldLibrary, StructureHelper, etc.):
    ///
    /// 1. Pass Ordering & Isolation:
    ///    - Keeps vanilla passes in `tasks` during ModifyWorldGenTasks so every A-Z mod's
    ///      `tasks.FindIndex(...)` anchor resolves identically to vanilla WorldGen.
    ///    - Hooks `WorldGenerator.GenerateWorld` via MonoModHooks to promote our base-load pass
    ///      strictly to index 0 (ahead of any S-Z mod that inserted at index 0) and our
    ///      finalization pass strictly to the end.
    ///    - Wraps every non-bridge pass in a fault-isolating GenPass so a single incompatible
    ///      pass in one mod logs a warning and NEVER aborts all remaining mods, Final Cleanup,
    ///      liquid settlement, or PostWorldGen.
    ///
    /// 2. Full Engine & GenVars Reconstruction:
    ///    - Loads the Terra AWG .wld into Main.tile while guarding `_inAwgWorldGen` against
    ///      LoadWorld's internal `OnWorldLoad()`.
    ///    - Scans the loaded Terra AWG world to reconstruct complete `GenVars` and `StructureMap`:
    ///      real surface elevation profile, ocean beach borders, full Dungeon bounds + brick/wall,
    ///      per-row snowMinX[]/snowMaxX[], Jungle + Temple, Underground Desert (including evil
    ///      sandstone), real Floating Islands & Sky Lakes, Pyramids, Shimmer position,
    ///      `WorldGen.SetupStatueList()`, and ore bar tiers.
    ///    - Re-runs `SystemLoader.PreWorldGen()` on top of the reconstructed Terra AWG world so
    ///      every mod restores state wiped by `WorldFile.LoadWorld()`'s `ClearWorld()`.
    ///
    /// 3. Post-Mod World Integrity & 60 FPS Performance:
    ///    - Keeps vanilla "Settle Liquids Again" and "Final Cleanup" active, then runs a final
    ///      post-mod pass that settles all modded liquids twice, frames solid non-frame-important
    ///      tiles cleanly, prunes orphaned chests/signs overwritten by modded biomes, and clamps
    ///      spawn & Town NPCs inside safe tile bounds.
    ///
    /// 4. Accurate Post-Mod Map PNG + Per-Mod Diagnostics:
    ///    - Implements both `SaveWorldData` and `LoadWorldData` (required pair by tML).
    ///    - Uses registered `MapLoader` colors with distinct per-mod fallbacks and logs per-mod
    ///      placed tile counts.
    /// </summary>
    public class AwgBridgeSystem : ModSystem
    {
        private const string EnvAwgWldPath = "POCKET_HOSTER_AWG_WLD";
        private const string EnvSkipPasses = "POCKET_HOSTER_AWG_SKIP_PASSES";
        private const string EnvMapOutPath = "POCKET_HOSTER_AWG_MAP_OUT";
        private const string EnvHellConfig = "POCKET_HOSTER_AWG_HELL_CONFIG";
        private const string EnvHardmodeConfig = "POCKET_HOSTER_AWG_HARDMODE_CONFIG";
        private const string BridgePassName = "PocketHoster: Load Terra AWG Base World";
        private const string FinalizePassName = "PocketHoster: Finalize Modded World";

        private static readonly FieldInfo PassLegacyMethodField =
            typeof(PassLegacy).GetField("_method", BindingFlags.Instance | BindingFlags.NonPublic);

        private static readonly MethodInfo GenPassApplyPassMethod =
            typeof(GenPass).GetMethod("ApplyPass", BindingFlags.Instance | BindingFlags.NonPublic);

        private static readonly FieldInfo WorldGeneratorPassesField =
            typeof(WorldGenerator)
                .GetFields(BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic)
                .FirstOrDefault(f => f.FieldType == typeof(List<GenPass>));

        private static volatile bool _inAwgWorldGen;
        private static volatile bool _loadingBaseAwgWorld;
        private static bool _netHookInstalled;
        private static bool _placeTileHookInstalled;
        private static bool _tileFrameHookInstalled;

        private const int MaxTileFrameDepth = 10;
        private const int MaxTileFrameVisits = 64;

        [ThreadStatic]
        private static int _tileFrameDepth;

        [ThreadStatic]
        private static int _tileFrameVisitCount;

        [ThreadStatic]
        private static long[] _tileFrameVisited;
        private const long MaxPassDurationMs = 150_000;
        private const int CanPlaceSoftRelaxRejects = 40;
        private const int CanPlaceHardRelaxRejects = 5_000;
        private const int CanPlaceTimedRelaxRejects = 400;
        private const long CanPlaceTimedRelaxMs = 30_000;
        private const int CanPlaceTileRelaxRejects = 1_500;
        private const int CanPlaceTileTimedRejects = 250;
        private const long CanPlaceTileTimedMs = 15_000;

        private static bool _genWorldHookInstalled;
        private static bool _subworldHookInstalled;
        private static bool _canPlaceHookInstalled;
        private static bool _rngWatchdogHookInstalled;
        private static bool _stellamodShimInstalled;
        private static bool _hasExistingTemple;

        [ThreadStatic]
        private static Stopwatch _activePassStopwatch;

        [ThreadStatic]
        private static string _activePassName;

        [ThreadStatic]
        private static int _activePassRngCalls;

        [ThreadStatic]
        private static int _activePassCanPlaceRejects;

        [ThreadStatic]
        private static int _activePassCanPlaceSoftRelaxCount;

        [ThreadStatic]
        private static int _activePassCanPlaceHardRelaxCount;

        [ThreadStatic]
        private static int _activePassCanPlaceTileRejects;

        [ThreadStatic]
        private static int _activePassCanPlaceTileRelaxCount;

        [ThreadStatic]
        private static bool _inCanPlaceHook;

        private static bool[] _allValidTiles;
        private static bool _hasExistingShimmer;
        private static string _pendingMapOutputPath;
        private static readonly List<string> _isolatedFailures = new();

        // Exact vanilla base-terrain pass names that Terra AWG already builds.
        // If a mod wraps or replaces one of these exact vanilla passes with a delegate inside
        // its own assembly, running it on top of Terra AWG duplicates landmarks or hangs.
        private static readonly HashSet<string> AlwaysDuplicateVanillaPasses = new(StringComparer.OrdinalIgnoreCase)
        {
            "Reset",
            "Terrain",
            "Tunnels",
            "Sand",
            "Underworld",
            "Dungeon",
            "Oceans",
            "Beaches",
            "Floating Islands",
            "Floating Island Houses",
            "Pyramids",
            "Living Trees",
        };

        public override void Load()
        {
            string awgPath = Environment.GetEnvironmentVariable(EnvAwgWldPath);
            if (string.IsNullOrWhiteSpace(awgPath))
                return;

            On_NetMessage.SendData += SuppressSendDataDuringWorldGen;
            _netHookInstalled = true;
            On_WorldGen.PlaceTile += GuardPlaceTileBoundsDuringAwg;
            _placeTileHookInstalled = true;
            On_WorldGen.TileFrame += GuardTileFrameRecursionDuringAwg;
            _tileFrameHookInstalled = true;
            TryInstallGenerateWorldOrderHook();
            TrySuppressSubworldPreloadDuringAwg();
            TryInstallCanPlaceRelaxationHook();
            TryInstallRngWatchdogHooks();
        }

        public override void Unload()
        {
            _inAwgWorldGen = false;
            _loadingBaseAwgWorld = false;
            _pendingMapOutputPath = null;
            _genWorldHookInstalled = false;
            _subworldHookInstalled = false;
            _canPlaceHookInstalled = false;
            _rngWatchdogHookInstalled = false;
            _stellamodShimInstalled = false;
            _allValidTiles = null;
            _isolatedFailures.Clear();
            _hasExistingTemple = false;
            _hasExistingShimmer = false;
            if (_netHookInstalled)
            {
                On_NetMessage.SendData -= SuppressSendDataDuringWorldGen;
                _netHookInstalled = false;
            }
            if (_placeTileHookInstalled)
            {
                On_WorldGen.PlaceTile -= GuardPlaceTileBoundsDuringAwg;
                _placeTileHookInstalled = false;
            }
            if (_tileFrameHookInstalled)
            {
                On_WorldGen.TileFrame -= GuardTileFrameRecursionDuringAwg;
                _tileFrameHookInstalled = false;
            }
        }

        public override void OnWorldLoad()
        {
            if (_loadingBaseAwgWorld)
                return;

            _inAwgWorldGen = false;
        }

        private void LogInfo(string message)
        {
            Mod.Logger.Info(message);
            Console.WriteLine(message);
        }

        private void LogWarn(string message)
        {
            Mod.Logger.Warn(message);
            Console.WriteLine(message);
        }

        public override void SaveWorldData(TagCompound tag)
        {
            string outPath = _pendingMapOutputPath;
            if (string.IsNullOrWhiteSpace(outPath))
                return;

            try
            {
                RenderPostModMapPng(outPath);
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Failed to render post-mod map preview: {ex.GetType().Name}: {ex.Message}");
            }
        }

        public override void LoadWorldData(TagCompound tag)
        {
            // Required pair for SaveWorldData by tModLoader's ModSystem.ValidateType()
            // (LoaderUtils.MustOverrideTogether(SaveWorldData, LoadWorldData)).
        }

        private sealed class FaultTolerantGenPass : GenPass
        {
            private readonly GenPass _inner;
            private readonly Mod _bridgeMod;

            public GenPass Inner => _inner;

            public FaultTolerantGenPass(GenPass inner, Mod bridgeMod) : base(inner.Name, inner.Weight)
            {
                _inner = inner;
                _bridgeMod = bridgeMod;
                if (!inner.Enabled)
                    Disable();
            }

            protected override void ApplyPass(GenerationProgress progress, GameConfiguration configuration)
            {
                if (!Enabled || !_inner.Enabled)
                    return;

                var sw = Stopwatch.StartNew();
                Stopwatch prevSw = _activePassStopwatch;
                string prevName = _activePassName;
                int prevRng = _activePassRngCalls;
                int prevRejects = _activePassCanPlaceRejects;
                int prevSoft = _activePassCanPlaceSoftRelaxCount;
                int prevHard = _activePassCanPlaceHardRelaxCount;
                int prevTileRej = _activePassCanPlaceTileRejects;
                int prevTileRel = _activePassCanPlaceTileRelaxCount;

                _activePassStopwatch = sw;
                _activePassName = _inner.Name;
                _activePassRngCalls = 0;
                _activePassCanPlaceRejects = 0;
                _activePassCanPlaceSoftRelaxCount = 0;
                _activePassCanPlaceHardRelaxCount = 0;
                _activePassCanPlaceTileRejects = 0;
                _activePassCanPlaceTileRelaxCount = 0;
                try
                {
                    if (GenPassApplyPassMethod != null)
                    {
                        GenPassApplyPassMethod.Invoke(_inner, new object[] { progress, configuration });
                    }
                    else
                    {
                        _inner.Apply(progress, configuration);
                    }
                }
                catch (TargetInvocationException tie)
                {
                    Exception root = tie.InnerException ?? tie;
                    if (root is OutOfMemoryException || root is StackOverflowException)
                        throw root;

                    string msg = $"{_inner.Name}: {root.GetType().Name} - {root.Message}";
                    _isolatedFailures.Add(msg);
                    string warn = $"[AWG Bridge] Isolated failure in pass '{_inner.Name}': {root.GetType().Name}: {root.Message}";
                    _bridgeMod.Logger.Warn(warn);
                    Console.WriteLine(warn);
                }
                catch (Exception ex) when (ex is not OutOfMemoryException && ex is not StackOverflowException)
                {
                    string msg = $"{_inner.Name}: {ex.GetType().Name} - {ex.Message}";
                    _isolatedFailures.Add(msg);
                    string warn = $"[AWG Bridge] Isolated failure in pass '{_inner.Name}': {ex.GetType().Name}: {ex.Message}";
                    _bridgeMod.Logger.Warn(warn);
                    Console.WriteLine(warn);
                }
                finally
                {
                    sw.Stop();
                    int softUsed = _activePassCanPlaceSoftRelaxCount;
                    int hardUsed = _activePassCanPlaceHardRelaxCount;
                    int tileUsed = _activePassCanPlaceTileRelaxCount;

                    _activePassStopwatch = prevSw;
                    _activePassName = prevName;
                    _activePassRngCalls = prevRng;
                    _activePassCanPlaceRejects = prevRejects;
                    _activePassCanPlaceSoftRelaxCount = prevSoft;
                    _activePassCanPlaceHardRelaxCount = prevHard;
                    _activePassCanPlaceTileRejects = prevTileRej;
                    _activePassCanPlaceTileRelaxCount = prevTileRel;

                    if (softUsed > 0 || hardUsed > 0 || tileUsed > 0)
                    {
                        string relMsg = $"[AWG Bridge] Relaxed StructureMap.CanPlace in '{_inner.Name}' (soft={softUsed}, tileFilter={tileUsed}, anti-hang={hardUsed}) in {sw.ElapsedMilliseconds}ms.";
                        _bridgeMod.Logger.Info(relMsg);
                        Console.WriteLine(relMsg);
                    }
                    else if (sw.ElapsedMilliseconds >= 4000)
                    {
                        string slow = $"[AWG Bridge] Pass '{_inner.Name}' completed in {sw.ElapsedMilliseconds}ms.";
                        _bridgeMod.Logger.Info(slow);
                        Console.WriteLine(slow);
                    }
                    WorldGen.gen = true;
                    WorldGen.noTileActions = false;
                }
            }
        }

        private static bool IsAreaSafeFallback(Rectangle area)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            if (area.X < 45 || area.Y < 45 || area.Right > w - 45 || area.Bottom > h - 45)
                return false;
            Rectangle spawnSafe = new Rectangle(Main.spawnTileX - 25, Main.spawnTileY - 25, 50, 50);
            return !area.Intersects(spawnSafe);
        }

        private static bool[] GetAllValidTiles()
        {
            int count = Math.Max(TileLoader.TileCount, TileID.Count) + 16;
            bool[] arr = _allValidTiles;
            if (arr == null || arr.Length < count)
            {
                arr = new bool[count];
                Array.Fill(arr, true);
                _allValidTiles = arr;
            }
            return arr;
        }

        private void TryInstallCanPlaceRelaxationHook()
        {
            if (_canPlaceHookInstalled)
                return;

            try
            {
                MethodInfo canPlace2 = typeof(StructureMap).GetMethod(
                    "CanPlace",
                    BindingFlags.Public | BindingFlags.Instance,
                    null,
                    new[] { typeof(Rectangle), typeof(int) },
                    null);
                if (canPlace2 != null)
                {
                    Func<Func<StructureMap, Rectangle, int, bool>, StructureMap, Rectangle, int, bool> hook2 =
                        (orig, self, area, padding) =>
                        {
                            if (!_inAwgWorldGen || _activePassStopwatch == null || _inCanPlaceHook)
                                return orig(self, area, padding);

                            _inCanPlaceHook = true;
                            try
                            {
                                if (orig(self, area, padding))
                                {
                                    _activePassCanPlaceRejects = 0;
                                    return true;
                                }

                                int rejects = ++_activePassCanPlaceRejects;

                                // Tier 1: Drop extra structure padding to 0 after 40 rejects.
                                if (padding > 0 && rejects >= CanPlaceSoftRelaxRejects)
                                {
                                    if (orig(self, area, 0))
                                    {
                                        _activePassCanPlaceSoftRelaxCount++;
                                        _activePassCanPlaceRejects = 0;
                                        return true;
                                    }
                                }

                                // Tier 2: Break infinite while(!CanPlace) placement loops cleanly while still
                                // protecting world edges and the spawn area.
                                if (rejects >= CanPlaceHardRelaxRejects ||
                                    (rejects >= CanPlaceTimedRelaxRejects && _activePassStopwatch.ElapsedMilliseconds >= CanPlaceTimedRelaxMs))
                                {
                                    if (IsAreaSafeFallback(area))
                                    {
                                        _activePassCanPlaceHardRelaxCount++;
                                        _activePassCanPlaceRejects = 0;
                                        return true;
                                    }
                                }

                                return false;
                            }
                            finally
                            {
                                _inCanPlaceHook = false;
                            }
                        };

                    MonoModHooks.Add(canPlace2, hook2);
                }

                // Hook the 3-argument overload CanPlace(Rectangle, bool[] validTiles, int padding)
                // with strict _inCanPlaceHook re-entrancy protection and _allValidTiles (zero recursion).
                MethodInfo canPlace3 = typeof(StructureMap).GetMethod(
                    "CanPlace",
                    BindingFlags.Public | BindingFlags.Instance,
                    null,
                    new[] { typeof(Rectangle), typeof(bool[]), typeof(int) },
                    null);
                if (canPlace3 != null)
                {
                    Func<Func<StructureMap, Rectangle, bool[], int, bool>, StructureMap, Rectangle, bool[], int, bool> hook3 =
                        (orig, self, area, validTiles, padding) =>
                        {
                            if (!_inAwgWorldGen || _activePassStopwatch == null || _inCanPlaceHook)
                                return orig(self, area, validTiles, padding);

                            _inCanPlaceHook = true;
                            try
                            {
                                if (orig(self, area, validTiles, padding))
                                {
                                    _activePassCanPlaceTileRejects = 0;
                                    return true;
                                }

                                int rejects = ++_activePassCanPlaceTileRejects;

                                // Tier 1: Drop extra padding to 0 while keeping validTiles[] strict.
                                if (padding > 0 && rejects >= CanPlaceSoftRelaxRejects)
                                {
                                    if (orig(self, area, validTiles, 0))
                                    {
                                        _activePassCanPlaceSoftRelaxCount++;
                                        _activePassCanPlaceTileRejects = 0;
                                        return true;
                                    }
                                }

                                // Tier 2: Relax strict validTiles[] whitelist via _allValidTiles while still
                                // enforcing StructureMap's protected-structure overlap check (zero recursion).
                                if (rejects >= CanPlaceTileRelaxRejects ||
                                    (rejects >= CanPlaceTileTimedRejects && _activePassStopwatch.ElapsedMilliseconds >= CanPlaceTileTimedMs))
                                {
                                    if (IsAreaSafeFallback(area) && orig(self, area, GetAllValidTiles(), 0))
                                    {
                                        _activePassCanPlaceTileRelaxCount++;
                                        _activePassCanPlaceTileRejects = 0;
                                        return true;
                                    }
                                }

                                // Tier 3: Break hard infinite loops cleanly outside Spawn and world borders.
                                if (rejects >= CanPlaceHardRelaxRejects ||
                                    (rejects >= CanPlaceTimedRelaxRejects && _activePassStopwatch.ElapsedMilliseconds >= CanPlaceTimedRelaxMs))
                                {
                                    if (IsAreaSafeFallback(area))
                                    {
                                        _activePassCanPlaceHardRelaxCount++;
                                        _activePassCanPlaceTileRejects = 0;
                                        return true;
                                    }
                                }

                                return false;
                            }
                            finally
                            {
                                _inCanPlaceHook = false;
                            }
                        };

                    MonoModHooks.Add(canPlace3, hook3);
                }

                _canPlaceHookInstalled = true;
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Could not hook StructureMap.CanPlace: {ex.Message}");
            }
        }

        private void TryInstallRngWatchdogHooks()
        {
            if (_rngWatchdogHookInstalled)
                return;

            try
            {
                MethodInfo next2 = typeof(UnifiedRandom).GetMethod(
                    "Next",
                    BindingFlags.Public | BindingFlags.Instance,
                    null,
                    new[] { typeof(int), typeof(int) },
                    null);
                if (next2 != null)
                {
                    Func<Func<UnifiedRandom, int, int, int>, UnifiedRandom, int, int, int> hook2 =
                        (orig, self, minValue, maxValue) =>
                        {
                            Stopwatch sw = _activePassStopwatch;
                            if (sw != null && (++_activePassRngCalls & 0xFFFF) == 0 && sw.ElapsedMilliseconds >= MaxPassDurationMs)
                            {
                                throw new TimeoutException(
                                    $"Pass '{_activePassName}' exceeded {MaxPassDurationMs / 1000}s watchdog limit (infinite placement loop broken).");
                            }
                            return orig(self, minValue, maxValue);
                        };
                    MonoModHooks.Add(next2, hook2);
                }

                MethodInfo next1 = typeof(UnifiedRandom).GetMethod(
                    "Next",
                    BindingFlags.Public | BindingFlags.Instance,
                    null,
                    new[] { typeof(int) },
                    null);
                if (next1 != null)
                {
                    Func<Func<UnifiedRandom, int, int>, UnifiedRandom, int, int> hook1 =
                        (orig, self, maxValue) =>
                        {
                            Stopwatch sw = _activePassStopwatch;
                            if (sw != null && (++_activePassRngCalls & 0xFFFF) == 0 && sw.ElapsedMilliseconds >= MaxPassDurationMs)
                            {
                                throw new TimeoutException(
                                    $"Pass '{_activePassName}' exceeded {MaxPassDurationMs / 1000}s watchdog limit (infinite placement loop broken).");
                            }
                            return orig(self, maxValue);
                        };
                    MonoModHooks.Add(next1, hook1);
                }

                _rngWatchdogHookInstalled = true;
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Could not install per-pass RNG watchdog: {ex.Message}");
            }
        }

        private void TryInstallGenerateWorldOrderHook()
        {
            if (_genWorldHookInstalled || WorldGeneratorPassesField == null)
                return;

            try
            {
                MethodInfo genWorld = typeof(WorldGenerator).GetMethod(
                    "GenerateWorld",
                    BindingFlags.Public | BindingFlags.Instance);
                if (genWorld == null)
                    return;

                ParameterInfo[] pars = genWorld.GetParameters();
                if (pars.Length != 1 || pars[0].ParameterType != typeof(GenerationProgress))
                    return;

                Action<Action<WorldGenerator, GenerationProgress>, WorldGenerator, GenerationProgress> hook =
                    (orig, self, progress) =>
                    {
                        PrepareGeneratorPasses(self);
                        orig(self, progress);
                    };

                MonoModHooks.Add(genWorld, hook);
                _genWorldHookInstalled = true;
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Could not install GenerateWorld hook: {ex.Message}");
            }
        }

        private void TrySuppressSubworldPreloadDuringAwg()
        {
            if (_subworldHookInstalled)
                return;

            try
            {
                if (!ModLoader.TryGetMod("SubworldLibrary", out Mod subworldMod) || subworldMod?.Code == null)
                    return;

                Type sysType = subworldMod.Code.GetType("SubworldLibrary.SubworldSystem");
                MethodInfo preloadMethod = sysType?.GetMethod(
                    "PreloadSubserver",
                    BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static | BindingFlags.Instance);
                if (preloadMethod == null || preloadMethod.GetParameters().Length != 0)
                    return;

                if (preloadMethod.IsStatic)
                {
                    Action<Action> hook = orig =>
                    {
                        LogInfo("[AWG Bridge] Skipped SubworldLibrary.PreloadSubserver() during temporary AWG WorldGen.");
                    };
                    MonoModHooks.Add(preloadMethod, hook);
                }
                else
                {
                    Action<Action<object>, object> hook = (orig, self) =>
                    {
                        LogInfo("[AWG Bridge] Skipped SubworldLibrary.PreloadSubserver() during temporary AWG WorldGen.");
                    };
                    MonoModHooks.Add(preloadMethod, hook);
                }

                _subworldHookInstalled = true;
                LogInfo("[AWG Bridge] Guarded SubworldLibrary.PreloadSubserver() for headless AWG WorldGen.");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] SubworldLibrary preload guard skipped: {ex.Message}");
            }
        }

        private void PrepareGeneratorPasses(WorldGenerator generator)
        {
            try
            {
                if (generator == null || WorldGeneratorPassesField == null)
                    return;

                if (WorldGeneratorPassesField.GetValue(generator) is not List<GenPass> passes || passes.Count == 0)
                    return;

                int bridgeIdx = passes.FindIndex(p => p != null && p.Name == BridgePassName);
                if (bridgeIdx < 0)
                    return;

                // 1. Guarantee bridgePass executes strictly first (index 0), ahead of S-Z mods.
                if (bridgeIdx > 0)
                {
                    GenPass bp = passes[bridgeIdx];
                    passes.RemoveAt(bridgeIdx);
                    passes.Insert(0, bp);
                    LogInfo($"[AWG Bridge] Promoted '{BridgePassName}' from index {bridgeIdx} to index 0.");
                }

                // 2. Guarantee finalizePass executes strictly last (after all mods & Final Cleanup).
                int finIdx = passes.FindIndex(p => p != null && p.Name == FinalizePassName);
                if (finIdx >= 0 && finIdx < passes.Count - 1)
                {
                    GenPass fp = passes[finIdx];
                    passes.RemoveAt(finIdx);
                    passes.Add(fp);
                }

                // 3. Wrap all non-bridge passes in FaultTolerantGenPass so a single buggy/incompatible
                //    pass logs cleanly without aborting remaining mods or skipping finalization.
                if (GenPassApplyPassMethod != null)
                {
                    for (int i = 0; i < passes.Count; i++)
                    {
                        GenPass p = passes[i];
                        if (p == null || p.Name == BridgePassName || p.Name == FinalizePassName || p is FaultTolerantGenPass)
                            continue;
                        passes[i] = new FaultTolerantGenPass(p, Mod);
                    }
                }
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Failed to prepare WorldGen passes: {ex.Message}");
            }
        }

        private static bool GuardPlaceTileBoundsDuringAwg(
            On_WorldGen.orig_PlaceTile orig,
            int i,
            int j,
            int Type,
            bool mute,
            bool forced,
            int plr,
            int style)
        {
            if (_inAwgWorldGen)
            {
                if (i < 2 || i >= Main.maxTilesX - 2 || j < 2 || j >= Main.maxTilesY - 2)
                    return false;
                if (Type < 0 || Type >= TileLoader.TileCount)
                    return false;
            }
            return orig(i, j, Type, mute, forced, plr, style);
        }

        private static void GuardTileFrameRecursionDuringAwg(
            On_WorldGen.orig_TileFrame orig,
            int i,
            int j,
            bool resetFrame,
            bool noBreak)
        {
            if (!_inAwgWorldGen)
            {
                orig(i, j, resetFrame, noBreak);
                return;
            }

            if (i < 1 || i >= Main.maxTilesX - 1 || j < 1 || j >= Main.maxTilesY - 1)
                return;

            // Break BOTH direct cycles (A -> B -> A) AND exponential branching cascades
            // (which turn depth-only limits into O(b^d) hangs) with a zero-allocation
            // per-thread visited coordinate set + strict 64-visit / 10-depth budget.
            if (_tileFrameDepth >= MaxTileFrameDepth)
                return;

            bool isRoot = _tileFrameDepth == 0;
            long[] visited = _tileFrameVisited;
            if (visited == null)
            {
                visited = new long[MaxTileFrameVisits];
                _tileFrameVisited = visited;
            }

            if (isRoot)
            {
                _tileFrameVisitCount = 0;
            }
            else if (_tileFrameVisitCount >= MaxTileFrameVisits)
            {
                return;
            }

            long key = ((long)i << 32) | (uint)j;
            int count = _tileFrameVisitCount;
            for (int k = 0; k < count; k++)
            {
                if (visited[k] == key)
                    return;
            }

            if (count < MaxTileFrameVisits)
            {
                visited[count] = key;
                _tileFrameVisitCount = count + 1;
            }

            _tileFrameDepth++;
            try
            {
                orig(i, j, resetFrame, noBreak);
            }
            finally
            {
                _tileFrameDepth--;
                if (_tileFrameDepth <= 0)
                {
                    _tileFrameDepth = 0;
                    _tileFrameVisitCount = 0;
                }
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
            _isolatedFailures.Clear();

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
            TryInstallStellamodPrefabShim();

            var bridgePass = new PassLegacy(BridgePassName, (progress, _) =>
            {
                _inAwgWorldGen = true;

                progress.Message = "Loading Terra AWG base world into memory...";
                LoadAwgWorldAndPopulateGenVars(awgPath);

                int disabledVanilla = 0;
                int disabledDuplicate = 0;
                int disabledSkipped = 0;
                var duplicateNames = new List<string>();
                var activeNames = new List<string>();

                for (int i = 0; i < tasks.Count; i++)
                {
                    GenPass pass = tasks[i];
                    if (pass == null || pass.Name == BridgePassName || pass.Name == FinalizePassName)
                        continue;

                    if (skipSet.Contains(pass.Name))
                    {
                        pass.Disable();
                        if (pass is FaultTolerantGenPass ws) ws.Inner.Disable();
                        disabledSkipped++;
                        continue;
                    }

                    bool isVanillaPass = IsVanillaPass(pass, terrariaAssembly);
                    if (isVanillaPass && pass.Name != "Final Cleanup" && pass.Name != "Settle Liquids Again")
                    {
                        pass.Disable();
                        if (pass is FaultTolerantGenPass wv) wv.Inner.Disable();
                        disabledVanilla++;
                        continue;
                    }

                    bool isDuplicateLandmark =
                        AlwaysDuplicateVanillaPasses.Contains(pass.Name) ||
                        (_hasExistingTemple && pass.Name.Equals("Jungle Temple", StringComparison.OrdinalIgnoreCase)) ||
                        (_hasExistingShimmer && pass.Name.Equals("Shimmer", StringComparison.OrdinalIgnoreCase));

                    if (isDuplicateLandmark)
                    {
                        pass.Disable();
                        if (pass is FaultTolerantGenPass wd) wd.Inner.Disable();
                        disabledDuplicate++;
                        duplicateNames.Add(pass.Name);
                    }
                    else if (pass.Enabled)
                    {
                        activeNames.Add(pass.Name);
                    }
                }

                LogInfo(
                    $"[AWG Bridge] Disabled {disabledVanilla} vanilla passes (+{disabledDuplicate} duplicate landmark, {disabledSkipped} skipped) for '{Path.GetFileName(awgPath)}'; running {activeNames.Count} modded/cleanup passes.");
                if (duplicateNames.Count > 0)
                {
                    LogInfo($"[AWG Bridge] Skipped duplicate landmark pass(es) already generated by Terra AWG: {string.Join(", ", duplicateNames)}");
                }
                if (activeNames.Count > 0)
                {
                    string previewList = string.Join(", ", activeNames.Take(50));
                    if (activeNames.Count > 50)
                        previewList += $" (+{activeNames.Count - 50} more)";
                    LogInfo($"[AWG Bridge] Active passes: {previewList}");
                }

                progress.Message = "Initializing mod worldgen hooks on Terra AWG base...";
                ReinvokeModsPreWorldGen();
            });

            var finalizePass = new PassLegacy(FinalizePassName, (progress, _) =>
            {
                progress.Message = "Applying custom Hardmode & finalizing world integrity...";
                ApplyInstantHardmodeIfConfigured();
                SettleAllLiquidsCleanly();
                ReframeSolidTilesSafely();
                SanitizeChestsAndSigns();
                SanitizeTileEntities();
                SanitizeSpawnAndTownNpcs();

                if (_isolatedFailures.Count > 0)
                {
                    LogWarn(
                        $"[AWG Bridge] Isolated {_isolatedFailures.Count} mod pass warning(s) without aborting generation: " +
                        string.Join(" | ", _isolatedFailures.Take(10)));
                }
            });

            tasks.Insert(0, bridgePass);
            tasks.Add(finalizePass);
            totalWeight += bridgePass.Weight + finalizePass.Weight;
        }

        // Stellamod's prefab passes dereference Texture2D assets owned by a client-only ModSystem.
        // On a dedicated server those textures cannot exist, so supply inert empty prefabs instead
        // of letting every Stellamod worldgen pass throw NullReferenceException.
        private void TryInstallStellamodPrefabShim()
        {
            if (_stellamodShimInstalled || !Main.dedServ ||
                !ModLoader.TryGetMod("Stellamod", out Mod stellaMod) || stellaMod?.Code == null)
                return;

            _stellamodShimInstalled = true;
            try
            {
                Type managerType = stellaMod.Code.GetType("Stellamod.WorldG.GenerationTextureManager");
                Type prefabType = stellaMod.Code.GetType("Stellamod.WorldG.GenerationPrefab");
                if (managerType == null || prefabType == null)
                    return;

                Type dictType = typeof(Dictionary<,>).MakeGenericType(typeof(string), prefabType);
                IDictionary prefabs = (IDictionary)Activator.CreateInstance(dictType);
                foreach (string file in stellaMod.GetFileNames())
                {
                    if (!file.Contains("WorldGenTextures/"))
                        continue;

                    string name = Path.GetFileNameWithoutExtension(file);
                    // Uninitialized instance skips the Texture2D ctor; hooks make every accessor inert.
                    object prefab = RuntimeHelpers.GetUninitializedObject(prefabType);
                    prefabType.GetField("<Name>k__BackingField", BindingFlags.Instance | BindingFlags.NonPublic)?.SetValue(prefab, name);
                    prefabType.GetField("<Pixels>k__BackingField", BindingFlags.Instance | BindingFlags.NonPublic)?.SetValue(prefab, Array.CreateInstance(typeof(Color), 0));
                    prefabs[name] = prefab;
                }

                object manager = Activator.CreateInstance(managerType, nonPublic: true);
                managerType.GetProperty("Prefabs", BindingFlags.Instance | BindingFlags.Public | BindingFlags.NonPublic)
                    ?.GetSetMethod(true)?.Invoke(manager, new object[] { prefabs });
                managerType.GetProperty("Instance", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic)
                    ?.SetValue(null, manager);

                Type contentInstanceType = typeof(ModContent).Assembly
                    .GetType("Terraria.ModLoader.ContentInstance`1")?.MakeGenericType(managerType);
                contentInstanceType?.GetProperty("Instance", BindingFlags.Static | BindingFlags.Public | BindingFlags.NonPublic)
                    ?.SetValue(null, manager);

                InstallInertPrefabHooks(prefabType);
                LogInfo($"[AWG Bridge] Installed inert prefab shim for Stellamod ({prefabs.Count} prefabs).");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Stellamod prefab shim skipped: {ex.Message}");
            }
        }

        private static void InstallInertPrefabHooks(Type prefabType)
        {
            var inertMethods = new HashSet<string>(StringComparer.Ordinal)
            {
                "get_Width", "get_Height", "Sample", "GetBounds", "PasteErase", "Dispose"
            };

            foreach (MethodInfo method in prefabType.GetMethods(BindingFlags.Public | BindingFlags.Instance | BindingFlags.DeclaredOnly))
            {
                if (!inertMethods.Contains(method.Name))
                    continue;

                Type returnType = method.ReturnType;
                Type[] parameters = method.GetParameters().Select(p => p.ParameterType).ToArray();
                int hasReturn = returnType == typeof(void) ? 0 : 1;
                Type[] origSignature = new Type[parameters.Length + 1 + hasReturn];
                origSignature[0] = prefabType;
                Array.Copy(parameters, 0, origSignature, 1, parameters.Length);
                if (hasReturn == 1)
                    origSignature[parameters.Length + 1] = returnType;

                Type origDelegateType = Expression.GetDelegateType(origSignature);
                Type[] hookSignature = new Type[parameters.Length + 2 + hasReturn];
                hookSignature[0] = origDelegateType;
                hookSignature[1] = prefabType;
                Array.Copy(parameters, 0, hookSignature, 2, parameters.Length);
                if (hasReturn == 1)
                    hookSignature[parameters.Length + 2] = returnType;

                ParameterExpression[] args = hookSignature.Select((t, i) => Expression.Parameter(t, "p" + i)).ToArray();
                Expression body = returnType == typeof(void)
                    ? Expression.Empty()
                    : Expression.Constant(returnType.IsValueType ? Activator.CreateInstance(returnType) : null, returnType);
                Type hookDelegateType = Expression.GetDelegateType(hookSignature);
                MonoModHooks.Add(method, Expression.Lambda(hookDelegateType, body, args).Compile());
            }
        }

        private static bool IsVanillaPass(GenPass pass, Assembly terrariaAssembly)
        {
            if (pass is FaultTolerantGenPass wrapped)
                pass = wrapped.Inner;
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
            _loadingBaseAwgWorld = true;

            try
            {
                WorldFileData meta = WorldFile.GetAllMetadata(awgWldPath, false);
                Main.ActiveWorldFileData = meta ?? new WorldFileData(awgWldPath, false);

                InvokeLoadWorld();
            }
            finally
            {
                _loadingBaseAwgWorld = false;
                _inAwgWorldGen = true;
                WorldGen.gen = wasGen || _inAwgWorldGen;
                WorldGen.noTileActions = false;

                if (WorldGen.genRand == null)
                {
                    int seed = originalFileData != null ? originalFileData.Seed : Environment.TickCount;
                    SetStaticMember(typeof(WorldGen), "_genRand", new UnifiedRandom(seed));
                }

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

            ApplyCustomUnderworldShaping();
            PopulateGenVarsFromLoadedTiles();
        }

        private void ReinvokeModsPreWorldGen()
        {
            // WorldFile.LoadWorld() calls WorldGen.clearWorld() -> SystemLoader.ClearWorld(),
            // wiping every mod's PreWorldGen() state. Re-running SystemLoader.PreWorldGen()
            // restores mod caches/rects on top of our reconstructed Terra AWG GenVars.
            try
            {
                MethodInfo preWorldGen = typeof(SystemLoader).GetMethod(
                    "PreWorldGen",
                    BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static,
                    null,
                    Type.EmptyTypes,
                    null);
                if (preWorldGen != null)
                {
                    preWorldGen.Invoke(null, null);
                    WorldGen.gen = true;
                    WorldGen.noTileActions = false;
                    LogInfo("[AWG Bridge] Re-ran SystemLoader.PreWorldGen() on loaded Terra AWG world.");
                }
            }
            catch (TargetInvocationException tie)
            {
                LogWarn($"[AWG Bridge] PreWorldGen re-init warning: {tie.InnerException?.Message ?? tie.Message}");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] PreWorldGen re-init warning: {ex.Message}");
            }
        }

        private void SettleAllLiquidsCleanly()
        {
            try
            {
                SetStaticMember(typeof(Liquid), "panicMode", false);
                SetStaticMember(typeof(Liquid), "stuck", false);
                SetStaticMember(typeof(Liquid), "stuckAmount", 0);
                SetStaticMember(typeof(Liquid), "skipCount", 0);

                InvokeStaticMethod(typeof(Liquid), "QuickWater", new object[] { 3, -1, -1 });
                InvokeStaticMethod(typeof(WorldGen), "WaterCheck", Array.Empty<object>());

                SetStaticMember(typeof(Liquid), "panicMode", false);
                SetStaticMember(typeof(Liquid), "stuck", false);
                InvokeStaticMethod(typeof(Liquid), "QuickWater", new object[] { 3, -1, -1 });
                SetStaticMember(typeof(Liquid), "numLiquid", 0);
                SetStaticMember(typeof(LiquidBuffer), "numLiquidBuffer", 0);

                LogInfo("[AWG Bridge] Settled modded liquids cleanly before saving.");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Liquid settlement warning: {ex.Message}");
            }
        }

        private void ReframeSolidTilesSafely()
        {
            // Non-destructive framing pass on modded solid tiles and their immediate neighbors.
            // Uses direct WorldGen.TileFrame(x, y, resetFrame: false, noBreak: true) with
            // WorldGen.noTileActions = true so we never cascade into neighboring frame-important
            // multi-tiles (Check3x2 / TileLoader.CheckModTile), preventing recursive StackOverflow.
            bool prevNoTileActions = WorldGen.noTileActions;
            WorldGen.noTileActions = true;
            try
            {
                int w = Main.maxTilesX;
                int h = Main.maxTilesY;
                int framed = 0;
                for (int x = 5; x < w - 5; x++)
                {
                    for (int y = 5; y < h - 5; y++)
                    {
                        Tile t = Main.tile[x, y];
                        if (!t.HasTile)
                            continue;
                        ushort tt = t.TileType;
                        if (tt >= Main.tileFrameImportant.Length || Main.tileFrameImportant[tt] ||
                            tt >= Main.tileSolid.Length || !Main.tileSolid[tt])
                            continue;

                        bool touchesModTile = tt >= TileID.Count
                            || (Main.tile[x - 1, y].HasTile && Main.tile[x - 1, y].TileType >= TileID.Count)
                            || (Main.tile[x + 1, y].HasTile && Main.tile[x + 1, y].TileType >= TileID.Count)
                            || (Main.tile[x, y - 1].HasTile && Main.tile[x, y - 1].TileType >= TileID.Count)
                            || (Main.tile[x, y + 1].HasTile && Main.tile[x, y + 1].TileType >= TileID.Count);

                        if (touchesModTile)
                        {
                            WorldGen.TileFrame(x, y, resetFrame: false, noBreak: true);
                            framed++;
                        }
                    }
                }
                LogInfo($"[AWG Bridge] Framed {framed} modded/boundary solid tiles safely.");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Solid tile framing warning: {ex.Message}");
            }
            finally
            {
                WorldGen.noTileActions = prevNoTileActions;
            }
        }

        private void SanitizeChestsAndSigns()
        {
            // When modded biomes carve through Terra AWG caves/cabins, overwritten chest or sign
            // tiles can leave orphaned entries in Main.chest[] / Main.sign[]. Prune orphans cleanly.
            try
            {
                int w = Main.maxTilesX;
                int h = Main.maxTilesY;
                int validChests = 0;
                int prunedChests = 0;
                if (Main.chest != null)
                {
                    for (int i = 0; i < Main.chest.Length; i++)
                    {
                        Chest c = Main.chest[i];
                        if (c == null)
                            continue;
                        if (c.x < 1 || c.x >= w - 1 || c.y < 1 || c.y >= h - 1)
                        {
                            Main.chest[i] = null;
                            prunedChests++;
                            continue;
                        }
                        Tile t = Main.tile[c.x, c.y];
                        bool isContainer = t.HasTile && t.TileType < Main.tileContainer.Length && Main.tileContainer[t.TileType];
                        if (!isContainer)
                        {
                            Main.chest[i] = null;
                            prunedChests++;
                        }
                        else
                        {
                            validChests++;
                        }
                    }
                }

                int prunedSigns = 0;
                if (Main.sign != null)
                {
                    for (int i = 0; i < Main.sign.Length; i++)
                    {
                        Sign s = Main.sign[i];
                        if (s == null)
                            continue;
                        if (s.x < 1 || s.x >= w - 1 || s.y < 1 || s.y >= h - 1)
                        {
                            Main.sign[i] = null;
                            prunedSigns++;
                            continue;
                        }
                        Tile t = Main.tile[s.x, s.y];
                        bool isSign = t.HasTile && t.TileType < Main.tileSign.Length && Main.tileSign[t.TileType];
                        if (!isSign)
                        {
                            Main.sign[i] = null;
                            prunedSigns++;
                        }
                    }
                }

                LogInfo($"[AWG Bridge] Verified {validChests} valid chests (pruned {prunedChests} orphaned chests, {prunedSigns} signs).");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Chest/sign integrity check warning: {ex.Message}");
            }
        }

        private void SanitizeTileEntities()
        {
            // When multiple content mods overlap structures during WorldGen (e.g. SOTS overwriting
            // a Calamity Bio-Lab), a ModTileEntity can be left behind in TileEntity.ByID after its
            // anchor tile is wiped. On world reload, TileIO.LoadTileEntities calls IsTileValidForEntity
            // which can throw NullReferenceException and abort WorldFile.LoadWorld().
            // Validate every TileEntity before saving and prune any orphaned or throwing entries.
            try
            {
                int w = Main.maxTilesX;
                int h = Main.maxTilesY;
                int validCount = 0;
                int prunedCount = 0;

                lock (TileEntity.EntityCreationLock)
                {
                    var snapshot = TileEntity.ByID.Values.ToList();
                    foreach (TileEntity te in snapshot)
                    {
                        if (te == null)
                            continue;

                        int x = te.Position.X;
                        int y = te.Position.Y;
                        bool valid = x >= 0 && x < w && y >= 0 && y < h && Main.tile[x, y].HasTile;

                        if (valid && te is ModTileEntity mte)
                        {
                            try
                            {
                                valid = mte.IsTileValidForEntity(x, y);
                            }
                            catch
                            {
                                valid = false;
                            }
                        }

                        if (!valid)
                        {
                            TileEntity.ByID.Remove(te.ID);
                            if (TileEntity.ByPosition.TryGetValue(te.Position, out TileEntity atPos) && ReferenceEquals(atPos, te))
                                TileEntity.ByPosition.Remove(te.Position);
                            prunedCount++;
                        }
                        else
                        {
                            validCount++;
                        }
                    }
                }

                if (prunedCount > 0 || validCount > 0)
                {
                    LogInfo($"[AWG Bridge] Verified {validCount} valid tile entities (pruned {prunedCount} orphaned/invalid tile entities).");
                }
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Tile entity sanitization warning: {ex.Message}");
            }
        }

        private void SanitizeSpawnAndTownNpcs()
        {
            // Prevent NPC.AI_007_FindGoodRestingSpot -> WorldGen.SolidOrSlopedTile IndexOutOfRangeException
            // if Terra AWG or a mod placed Main.spawnTile or a Town NPC near the map border.
            try
            {
                int w = Main.maxTilesX;
                int h = Main.maxTilesY;
                int minX = Math.Min(80, Math.Max(42, w / 4));
                int maxX = Math.Max(minX + 1, w - minX);
                int minY = Math.Min(80, Math.Max(42, h / 8));
                int maxY = Math.Max(minY + 1, h - 220);

                int sx = Math.Clamp(Main.spawnTileX, minX, maxX);
                int sy = Math.Clamp(Main.spawnTileY, minY, maxY);

                int groundY = sy;
                for (int y = minY; y < maxY; y++)
                {
                    Tile t = Main.tile[sx, y];
                    if (t.HasTile && Main.tileSolid[t.TileType] &&
                        t.TileType != TileID.Cloud && t.TileType != TileID.RainCloud && t.TileType != TileID.Sunplate)
                    {
                        groundY = Math.Clamp(y, minY, maxY);
                        break;
                    }
                }
                Main.spawnTileX = sx;
                Main.spawnTileY = groundY;

                int clampedNpcs = 0;
                if (Main.npc != null)
                {
                    int npcMinX = 60;
                    int npcMaxX = Math.Max(npcMinX + 1, w - 60);
                    int npcMinY = 60;
                    int npcMaxY = Math.Max(npcMinY + 1, h - 210);
                    for (int i = 0; i < Main.npc.Length; i++)
                    {
                        NPC npc = Main.npc[i];
                        if (npc == null || !npc.active)
                            continue;
                        int tx = (int)(npc.position.X / 16f);
                        int ty = (int)(npc.position.Y / 16f);
                        bool badPos = tx < npcMinX || tx > npcMaxX || ty < npcMinY || ty > npcMaxY;
                        bool badHome = npc.homeTileX != 0 && (npc.homeTileX < npcMinX || npc.homeTileX > npcMaxX || npc.homeTileY < npcMinY || npc.homeTileY > npcMaxY);
                        if (badPos)
                        {
                            npc.position = new Vector2(sx * 16f, Math.Max(npcMinY, groundY - 3) * 16f);
                            clampedNpcs++;
                        }
                        if (badHome)
                        {
                            npc.homeTileX = sx;
                            npc.homeTileY = groundY;
                            npc.homeless = true;
                        }
                    }
                }
                if (clampedNpcs > 0)
                {
                    LogInfo($"[AWG Bridge] Clamped {clampedNpcs} out-of-bounds NPC(s) safely to spawn ({sx},{groundY}).");
                }
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Spawn/NPC bounds check warning: {ex.Message}");
            }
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

        private static void InvokeStaticMethod(Type type, string methodName, object[] args)
        {
            Type[] argTypes = args.Select(a => a.GetType()).ToArray();
            MethodInfo exact = type.GetMethod(
                methodName,
                BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static,
                null,
                argTypes,
                null);
            if (exact != null)
            {
                exact.Invoke(null, args);
                return;
            }

            foreach (MethodInfo m in type.GetMethods(BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static))
            {
                if (m.Name != methodName)
                    continue;
                ParameterInfo[] pars = m.GetParameters();
                if (args.Length <= pars.Length && pars.Skip(args.Length).All(p => p.HasDefaultValue))
                {
                    object[] full = new object[pars.Length];
                    for (int i = 0; i < args.Length; i++) full[i] = args[i];
                    for (int i = args.Length; i < pars.Length; i++) full[i] = pars[i].DefaultValue;
                    m.Invoke(null, full);
                    return;
                }
            }
        }

        private static bool IsSkyOrNonGroundTile(ushort tt) =>
            tt == TileID.Cloud || tt == TileID.RainCloud || tt == TileID.SnowCloud ||
            tt == TileID.Sunplate || tt == TileID.Trees || tt == TileID.PalmTree ||
            tt == TileID.LivingWood || tt == TileID.LeafBlock || tt == TileID.Meteorite ||
            tt >= Main.tileSolid.Length || !Main.tileSolid[tt];

        private static bool FindMainBiomeSpanX(
            int[] colCounts,
            int binWidth,
            int maxWorldX,
            int minBinHits,
            int maxGapBins,
            out int spanMinX,
            out int spanMaxX)
        {
            int n = colCounts.Length;
            int bestTotal = 0;
            int bestStart = -1;
            int bestEnd = -1;

            int curStart = -1;
            int curEnd = -1;
            int curTotal = 0;
            int gap = 0;

            for (int b = 0; b < n; b++)
            {
                if (colCounts[b] >= minBinHits)
                {
                    if (curStart < 0)
                        curStart = b;
                    curEnd = b;
                    curTotal += colCounts[b];
                    gap = 0;
                }
                else if (curStart >= 0)
                {
                    gap++;
                    if (gap > maxGapBins)
                    {
                        if (curTotal > bestTotal)
                        {
                            bestTotal = curTotal;
                            bestStart = curStart;
                            bestEnd = curEnd;
                        }
                        curStart = -1;
                        curEnd = -1;
                        curTotal = 0;
                        gap = 0;
                    }
                }
            }

            if (curStart >= 0 && curTotal > bestTotal)
            {
                bestTotal = curTotal;
                bestStart = curStart;
                bestEnd = curEnd;
            }

            if (bestStart >= 0 && bestEnd >= bestStart)
            {
                spanMinX = bestStart * binWidth;
                spanMaxX = Math.Min(maxWorldX - 1, (bestEnd + 1) * binWidth - 1);
                return true;
            }

            spanMinX = 0;
            spanMaxX = 0;
            return false;
        }

        private static Dictionary<string, string> ParseKeyValueEnv(string envName)
        {
            var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            string raw = Environment.GetEnvironmentVariable(envName);
            if (string.IsNullOrWhiteSpace(raw))
                return map;

            foreach (string part in raw.Split(new[] { ';', ',' }, StringSplitOptions.RemoveEmptyEntries))
            {
                int eq = part.IndexOf('=');
                if (eq <= 0 || eq >= part.Length - 1)
                    continue;
                string k = part.Substring(0, eq).Trim();
                string v = part.Substring(eq + 1).Trim();
                if (k.Length > 0 && v.Length > 0)
                    map[k] = v;
            }
            return map;
        }

        private static bool GetKvBool(Dictionary<string, string> map, string key, bool fallback)
        {
            if (map.TryGetValue(key, out string raw))
                return raw.Equals("true", StringComparison.OrdinalIgnoreCase) || raw == "1";
            return fallback;
        }

        private static float GetKvFloat(Dictionary<string, string> map, string key, float fallback)
        {
            if (map.TryGetValue(key, out string raw) &&
                float.TryParse(raw, NumberStyles.Float, CultureInfo.InvariantCulture, out float v))
                return v;
            return fallback;
        }

        private static int GetKvInt(Dictionary<string, string> map, string key, int fallback)
        {
            if (map.TryGetValue(key, out string raw) &&
                int.TryParse(raw, NumberStyles.Integer, CultureInfo.InvariantCulture, out int v))
                return v;
            return fallback;
        }

        private static int TryResolveTileId(params string[] names)
        {
            foreach (string name in names)
            {
                if (TileID.Search.TryGetId(name, out int id))
                    return id;
            }
            return -1;
        }

        private static int TryResolveWallId(params string[] names)
        {
            foreach (string name in names)
            {
                if (WallID.Search.TryGetId(name, out int id))
                    return id;
            }
            return -1;
        }

        private static bool IsProtectedLandmarkTile(Tile tile)
        {
            if (!tile.HasTile)
                return false;
            ushort tt = tile.TileType;
            return tt == TileID.BlueDungeonBrick || tt == TileID.GreenDungeonBrick || tt == TileID.PinkDungeonBrick ||
                   tt == TileID.CrackedBlueDungeonBrick || tt == TileID.CrackedGreenDungeonBrick || tt == TileID.CrackedPinkDungeonBrick ||
                   tt == TileID.LihzahrdBrick || tt == TileID.Containers || tt == TileID.Containers2 ||
                   tt == TileID.DemonAltar || tt == TileID.ShadowOrbs;
        }

        private void ApplyCustomUnderworldShaping()
        {
            var cfg = ParseKeyValueEnv(EnvHellConfig);
            if (cfg.Count == 0)
                return;

            try
            {
                int w = Main.maxTilesX;
                int h = Main.maxTilesY;
                if (w < 200 || h < 500)
                    return;

                int vanillaHeight = 200;
                int hellHeight = Math.Clamp(GetKvInt(cfg, "height", vanillaHeight), 120, Math.Min(420, h / 3));
                float lavaLevel = Math.Clamp(GetKvFloat(cfg, "lava", 1.0f), 0.0f, 1.5f);
                bool buildBridge = GetKvBool(cfg, "bridge", false);

                if (hellHeight == vanillaHeight && Math.Abs(lavaLevel - 1.0f) < 0.03f && !buildBridge)
                    return;

                int vanillaStartY = h - vanillaHeight;
                int targetStartY = h - hellHeight;
                int cavernRockWall = TryResolveWallId("RocksUnsafe1", "Stone");
                UnifiedRandom rng = WorldGen.genRand ?? new UnifiedRandom(1337);

                if (hellHeight > vanillaHeight)
                {
                    int openBandBottom = Math.Min(h - 140, vanillaStartY + 14);
                    for (int x = 42; x < w - 42; x++)
                    {
                        int wave = (int)(Math.Sin(x * 0.025) * 9.0 + Math.Cos(x * 0.07) * 4.0);
                        int localTop = Math.Max((int)Main.rockLayer + 60, targetStartY + wave);
                        int localOpenTop = localTop + 26;
                        for (int y = localTop; y <= vanillaStartY + 12 && y < h - 50; y++)
                        {
                            Tile tile = Main.tile[x, y];
                            if (tile.LiquidType == LiquidID.Shimmer && tile.LiquidAmount > 0)
                                continue;
                            if (IsProtectedLandmarkTile(tile))
                                continue;

                            if (y >= localOpenTop && y <= openBandBottom && x > 120 && x < w - 120)
                            {
                                if (tile.HasTile && tile.TileType != TileID.ObsidianBrick && tile.TileType != TileID.HellstoneBrick)
                                    tile.HasTile = false;
                                tile.WallType = 0;
                            }
                            else if (tile.HasTile)
                            {
                                ushort tt = tile.TileType;
                                if (tt == TileID.Stone || tt == TileID.Dirt || tt == TileID.Mud ||
                                    tt == TileID.Silt || tt == TileID.ClayBlock || tt == TileID.Sandstone ||
                                    tt == TileID.HardenedSand || tt == TileID.SnowBlock || tt == TileID.IceBlock)
                                {
                                    tile.TileType = rng.Next(24) == 0 ? TileID.Hellstone : TileID.Ash;
                                }
                            }
                            else if (y < localOpenTop && rng.Next(100) < 75)
                            {
                                tile.HasTile = true;
                                tile.TileType = rng.Next(30) == 0 ? TileID.Hellstone : TileID.Ash;
                            }
                        }
                    }
                }
                else if (hellHeight < vanillaHeight)
                {
                    for (int x = 42; x < w - 42; x++)
                    {
                        int wave = (int)(Math.Sin(x * 0.03) * 6.0);
                        int localTop = Math.Min(h - 110, targetStartY + wave);
                        for (int y = Math.Max((int)Main.rockLayer + 40, vanillaStartY - 8); y < localTop; y++)
                        {
                            Tile tile = Main.tile[x, y];
                            if (IsProtectedLandmarkTile(tile))
                                continue;
                            if (tile.LiquidType == LiquidID.Lava)
                                tile.LiquidAmount = 0;
                            if (tile.HasTile && (tile.TileType == TileID.Ash || tile.TileType == TileID.Hellstone))
                            {
                                tile.TileType = TileID.Stone;
                            }
                            else if (!tile.HasTile && y < localTop - 10)
                            {
                                tile.HasTile = true;
                                tile.TileType = TileID.Stone;
                                if (tile.WallType == 0 && cavernRockWall > 0)
                                    tile.WallType = (ushort)cavernRockWall;
                            }
                        }
                    }
                }

                int effStartY = Math.Min(vanillaStartY, targetStartY);
                if (lavaLevel <= 0.04f)
                {
                    for (int x = 40; x < w - 40; x++)
                    {
                        for (int y = effStartY; y < h - 40; y++)
                        {
                            Tile tile = Main.tile[x, y];
                            if (tile.LiquidAmount > 0 && tile.LiquidType == LiquidID.Lava)
                                tile.LiquidAmount = 0;
                        }
                    }
                }
                else if (lavaLevel < 0.96f)
                {
                    int bottomBand = Math.Max(40, (h - 42) - (targetStartY + 40));
                    int lavaHorizonY = (h - 42) - (int)(bottomBand * 0.45f * lavaLevel);
                    for (int x = 40; x < w - 40; x++)
                    {
                        for (int y = effStartY; y < lavaHorizonY && y < h - 40; y++)
                        {
                            Tile tile = Main.tile[x, y];
                            if (tile.LiquidAmount > 0 && tile.LiquidType == LiquidID.Lava)
                                tile.LiquidAmount = 0;
                        }
                    }
                }
                else if (lavaLevel > 1.04f)
                {
                    int bottomBand = Math.Max(50, (h - 42) - (targetStartY + 35));
                    float frac = Math.Clamp(0.45f * lavaLevel, 0.45f, 0.78f);
                    int lavaHorizonY = Math.Max(targetStartY + 35, (h - 42) - (int)(bottomBand * frac));
                    for (int x = 42; x < w - 42; x++)
                    {
                        for (int y = lavaHorizonY; y < h - 42; y++)
                        {
                            Tile tile = Main.tile[x, y];
                            if (!tile.HasTile && tile.LiquidAmount < 255)
                            {
                                tile.LiquidType = LiquidID.Lava;
                                tile.LiquidAmount = 255;
                            }
                        }
                    }
                }

                if (buildBridge)
                {
                    int bridgeY = Math.Clamp(h - Math.Min(hellHeight - 45, 132), targetStartY + 32, h - 75);
                    if (lavaLevel > 1.04f)
                        bridgeY = Math.Max(targetStartY + 26, bridgeY - 14);

                    for (int x = 55; x < w - 55; x++)
                    {
                        for (int dy = 1; dy <= 7; dy++)
                        {
                            int cy = bridgeY - dy;
                            if (cy <= 40)
                                continue;
                            Tile above = Main.tile[x, cy];
                            if (!IsProtectedLandmarkTile(above))
                            {
                                above.HasTile = false;
                                if (above.LiquidType == LiquidID.Lava)
                                    above.LiquidAmount = 0;
                            }
                        }

                        Tile floor = Main.tile[x, bridgeY];
                        if (!IsProtectedLandmarkTile(floor))
                        {
                            floor.HasTile = true;
                            floor.TileType = TileID.ObsidianBrick;
                            floor.Slope = 0;
                            floor.IsHalfBlock = false;
                            floor.LiquidAmount = 0;
                        }
                    }
                }

                LogInfo(
                    $"[AWG Bridge] Applied custom Underworld shaping: height={hellHeight} (startY={targetStartY}), " +
                    $"lava={lavaLevel:0.00}x, hellbridge={buildBridge}.");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Custom Underworld shaping warning: {ex.Message}");
            }
        }

        private void ApplyInstantHardmodeIfConfigured()
        {
            var cfg = ParseKeyValueEnv(EnvHardmodeConfig);
            if (cfg.Count == 0 || !GetKvBool(cfg, "instant", false))
                return;

            try
            {
                string pattern = cfg.TryGetValue("pattern", out string p) ? p.Trim().ToLowerInvariant() : "vanilla_v";
                float widthScale = Math.Clamp(GetKvFloat(cfg, "width", 1.0f), 0.3f, 2.0f);
                bool protectSpawn = GetKvBool(cfg, "protectSpawn", false);
                bool protectJungle = GetKvBool(cfg, "protectJungle", false);
                bool protectSnow = GetKvBool(cfg, "protectSnow", false);
                bool protectDesert = GetKvBool(cfg, "protectDesert", false);
                bool protectDungeonTemple = GetKvBool(cfg, "protectDungeonTemple", true);
                bool protectModded = GetKvBool(cfg, "protectModded", true);
                string ores = cfg.TryGetValue("ores", out string o) ? o.Trim().ToLowerInvariant() : "vanilla";

                Main.hardMode = true;
                if (Main.ActiveWorldFileData != null)
                    Main.ActiveWorldFileData.IsHardMode = true;

                UnifiedRandom rng = WorldGen.genRand ?? new UnifiedRandom(Environment.TickCount);
                if (WorldGen.SavedOreTiers.Cobalt <= 0)
                    WorldGen.SavedOreTiers.Cobalt = rng.Next(2) == 0 ? TileID.Cobalt : TileID.Palladium;
                if (WorldGen.SavedOreTiers.Mythril <= 0)
                    WorldGen.SavedOreTiers.Mythril = rng.Next(2) == 0 ? TileID.Mythril : TileID.Orichalcum;
                if (WorldGen.SavedOreTiers.Adamantite <= 0)
                    WorldGen.SavedOreTiers.Adamantite = rng.Next(2) == 0 ? TileID.Adamantite : TileID.Titanium;

                int tileCorruptJungle = TryResolveTileId("CorruptJungleGrass");
                int tileCrimsonJungle = TryResolveTileId("CrimsonJungleGrass");
                int tileDesertFossil = TryResolveTileId("DesertFossil");
                int wallLihzahrd = TryResolveWallId("LihzahrdBrickUnsafe");
                int wallStone = TryResolveWallId("Stone");
                int wallEbonstone = TryResolveWallId("EbonstoneUnsafe");
                int wallCrimstone = TryResolveWallId("CrimstoneUnsafe");
                int wallPearlstone = TryResolveWallId("PearlstoneBrickUnsafe", "HallowCavernUnsafe1", "PearlstoneBrick");
                int wallHardSand = TryResolveWallId("HardenedSand");
                int wallCorrHardSand = TryResolveWallId("CorruptHardenedSand");
                int wallCrimHardSand = TryResolveWallId("CrimsonHardenedSand");
                int wallHallHardSand = TryResolveWallId("HallowHardenedSand");
                int wallSandstone = TryResolveWallId("Sandstone");
                int wallCorrSandstone = TryResolveWallId("CorruptSandstone");
                int wallCrimSandstone = TryResolveWallId("CrimsonSandstone");
                int wallHallSandstone = TryResolveWallId("HallowSandstone");
                int wallGrass = TryResolveWallId("GrassUnsafe");
                int wallCorrGrass = TryResolveWallId("CorruptGrassUnsafe");
                int wallCrimGrass = TryResolveWallId("CrimsonGrassUnsafe");
                int wallHallGrass = TryResolveWallId("HallowedGrassUnsafe");

                Func<int, int, bool, bool, bool> convertAt = (x, y, isHallow, isCrimson) =>
                {
                    if (protectSpawn && Math.Abs(x - Main.spawnTileX) <= 140)
                        return false;

                    Tile tile = Main.tile[x, y];
                    ushort wall = tile.WallType;
                    bool hasTile = tile.HasTile;
                    ushort tt = hasTile ? tile.TileType : (ushort)0;

                    if (protectModded && ((hasTile && tt >= TileID.Count) || wall >= WallID.Count))
                        return false;
                    if (protectDungeonTemple && (IsProtectedLandmarkTile(tile) ||
                        wall == WallID.BlueDungeonUnsafe || wall == WallID.GreenDungeonUnsafe || wall == WallID.PinkDungeonUnsafe ||
                        wall == WallID.BlueDungeonSlabUnsafe || wall == WallID.GreenDungeonSlabUnsafe || wall == WallID.PinkDungeonSlabUnsafe ||
                        wall == WallID.BlueDungeonTileUnsafe || wall == WallID.GreenDungeonTileUnsafe || wall == WallID.PinkDungeonTileUnsafe ||
                        (wallLihzahrd > 0 && wall == wallLihzahrd)))
                        return false;
                    if (protectJungle && hasTile && (tt == TileID.JungleGrass || tt == TileID.Mud || tt == TileID.Hive || tt == TileID.CrispyHoneyBlock))
                        return false;
                    if (protectSnow && hasTile && (tt == TileID.SnowBlock || tt == TileID.IceBlock || tt == TileID.BreakableIce || tt == TileID.Slush))
                        return false;
                    if (protectDesert && hasTile && (tt == TileID.Sand || tt == TileID.HardenedSand || tt == TileID.Sandstone || (tileDesertFossil > 0 && tt == tileDesertFossil)))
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
                            if (tt == TileID.JungleGrass && tileCrimsonJungle > 0)
                                target = (ushort)tileCrimsonJungle;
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
                            if (tt == TileID.JungleGrass && tileCorruptJungle > 0)
                                target = (ushort)tileCorruptJungle;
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
                        int tw = wall;
                        if (isHallow)
                        {
                            if (wallPearlstone > 0 && (wall == wallStone || wall == wallEbonstone || wall == wallCrimstone)) tw = wallPearlstone;
                            else if (wallHallHardSand > 0 && (wall == wallHardSand || wall == wallCorrHardSand || wall == wallCrimHardSand)) tw = wallHallHardSand;
                            else if (wallHallSandstone > 0 && (wall == wallSandstone || wall == wallCorrSandstone || wall == wallCrimSandstone)) tw = wallHallSandstone;
                            else if (wallHallGrass > 0 && (wall == wallGrass || wall == wallCorrGrass || wall == wallCrimGrass)) tw = wallHallGrass;
                        }
                        else if (isCrimson)
                        {
                            if (wallCrimstone > 0 && (wall == wallStone || wall == wallEbonstone || wall == wallPearlstone)) tw = wallCrimstone;
                            else if (wallCrimHardSand > 0 && (wall == wallHardSand || wall == wallCorrHardSand || wall == wallHallHardSand)) tw = wallCrimHardSand;
                            else if (wallCrimSandstone > 0 && (wall == wallSandstone || wall == wallCorrSandstone || wall == wallHallSandstone)) tw = wallCrimSandstone;
                            else if (wallCrimGrass > 0 && (wall == wallGrass || wall == wallCorrGrass || wall == wallHallGrass)) tw = wallCrimGrass;
                        }
                        else
                        {
                            if (wallEbonstone > 0 && (wall == wallStone || wall == wallCrimstone || wall == wallPearlstone)) tw = wallEbonstone;
                            else if (wallCorrHardSand > 0 && (wall == wallHardSand || wall == wallCrimHardSand || wall == wallHallHardSand)) tw = wallCorrHardSand;
                            else if (wallCorrSandstone > 0 && (wall == wallSandstone || wall == wallCrimSandstone || wall == wallHallSandstone)) tw = wallCorrSandstone;
                            else if (wallCorrGrass > 0 && (wall == wallGrass || wall == wallCrimGrass || wall == wallHallGrass)) tw = wallCorrGrass;
                        }
                        if (tw > 0 && tw != wall)
                        {
                            tile.WallType = (ushort)tw;
                            changed = true;
                        }
                    }

                    return changed;
                };

                int converted = 0;
                if (pattern != "disabled")
                {
                    int w = Main.maxTilesX;
                    int h = Main.maxTilesY;
                    bool hallowOnLeft = rng.Next(2) == 0;
                    bool isCrimson = WorldGen.crimson;
                    int baseHalfWidth = Math.Max(18, (int)(w * 0.032f * widthScale));

                    if (pattern == "pockets")
                    {
                        int pocketRx = Math.Max(60, (int)(w * 0.055f * widthScale));
                        int pocketRy = Math.Max(55, (int)(h * 0.11f * Math.Clamp(widthScale, 0.5f, 1.6f)));
                        int cy = Math.Clamp((int)((Main.rockLayer + (h - 220)) * 0.48), (int)Main.worldSurface + 80, h - 260);
                        int leftCx = Math.Clamp((int)(w * 0.27), pocketRx + 80, w / 2 - 140);
                        int rightCx = Math.Clamp((int)(w * 0.73), w / 2 + 140, w - pocketRx - 80);

                        converted += PaintAwgHardmodeOval(hallowOnLeft ? leftCx : rightCx, cy, pocketRx, pocketRy, true, isCrimson, convertAt);
                        converted += PaintAwgHardmodeOval(hallowOnLeft ? rightCx : leftCx, cy, pocketRx, pocketRy, false, isCrimson, convertAt);
                    }
                    else if (pattern == "columns")
                    {
                        int colHalf = Math.Max(30, (int)(w * 0.028f * widthScale));
                        int leftX = Math.Clamp((int)(w * 0.26), colHalf + 90, w / 2 - 160);
                        int rightX = Math.Clamp((int)(w * 0.74), w / 2 + 160, w - colHalf - 90);

                        converted += PaintAwgHardmodeBand(leftX, leftX, colHalf, hallowOnLeft, isCrimson, convertAt);
                        converted += PaintAwgHardmodeBand(rightX, rightX, colHalf, !hallowOnLeft, isCrimson, convertAt);
                    }
                    else if (pattern == "outer_edges")
                    {
                        int edgeHalf = Math.Max(28, (int)(w * 0.026f * widthScale));
                        int leftX = Math.Clamp((int)(w * 0.14), edgeHalf + 140, w / 3);
                        int rightX = Math.Clamp((int)(w * 0.86), (w * 2) / 3, w - edgeHalf - 140);

                        converted += PaintAwgHardmodeBand(leftX, leftX + (int)(w * 0.03), edgeHalf, hallowOnLeft, isCrimson, convertAt);
                        converted += PaintAwgHardmodeBand(rightX, rightX - (int)(w * 0.03), edgeHalf, !hallowOnLeft, isCrimson, convertAt);
                    }
                    else
                    {
                        float widthMult = pattern == "narrow_v" ? 0.55f : (pattern == "wide_v" ? 1.45f : 1.0f);
                        float spreadFrac = pattern == "narrow_v" ? 0.18f : (pattern == "wide_v" ? 0.30f : 0.24f);
                        int halfW = Math.Max(16, (int)(baseHalfWidth * widthMult));
                        int bottomCenter = w / 2 + rng.Next(-w / 24, w / 24 + 1);
                        int topLeft = Math.Clamp(bottomCenter - (int)(w * spreadFrac), 160, w / 2 - 120);
                        int topRight = Math.Clamp(bottomCenter + (int)(w * spreadFrac), w / 2 + 120, w - 160);

                        converted += PaintAwgHardmodeBand(topLeft, bottomCenter - halfW / 2, halfW, hallowOnLeft, isCrimson, convertAt);
                        converted += PaintAwgHardmodeBand(topRight, bottomCenter + halfW / 2, halfW, !hallowOnLeft, isCrimson, convertAt);
                    }
                }

                if (ores == "auto_wof" || ores == "all6")
                {
                    SpawnAwgHardmodeOre(TileID.Cobalt, 0, rng);
                    SpawnAwgHardmodeOre(TileID.Palladium, 0, rng);
                    SpawnAwgHardmodeOre(TileID.Mythril, 1, rng);
                    SpawnAwgHardmodeOre(TileID.Orichalcum, 1, rng);
                    SpawnAwgHardmodeOre(TileID.Adamantite, 2, rng);
                    SpawnAwgHardmodeOre(TileID.Titanium, 2, rng);
                }

                LogInfo($"[AWG Bridge] Applied custom Hardmode generation: pattern={pattern}, width={widthScale:0.00}x, converted={converted} tiles, ores={ores}.");
            }
            catch (Exception ex)
            {
                LogWarn($"[AWG Bridge] Custom Hardmode generation warning: {ex.Message}");
            }
        }

        private static void SpawnAwgHardmodeOre(int tileType, int tierIndex, UnifiedRandom rng)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            double scale = w / 4200.0;
            int veins = Math.Max(18, (int)((tierIndex == 0 ? 190.0 : (tierIndex == 1 ? 145.0 : 105.0)) * scale));
            int minY = tierIndex == 0
                ? Math.Max(80, (int)Main.worldSurface + 20)
                : (tierIndex == 1 ? Math.Max(120, (int)Main.rockLayer) : Math.Max(160, (int)((Main.rockLayer + (h - 200)) * 0.5)));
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

        private static int PaintAwgHardmodeBand(
            int topX, int bottomX, int halfWidth, bool isHallow, bool isCrimson,
            Func<int, int, bool, bool, bool> convertAt)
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
                    if (convertAt(x, y, isHallow, isCrimson))
                        converted++;
                }
            }
            return converted;
        }

        private static int PaintAwgHardmodeOval(
            int cx, int cy, int rx, int ry, bool isHallow, bool isCrimson,
            Func<int, int, bool, bool, bool> convertAt)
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
                    if (dx2 + dy2 <= 1.0 + 0.08 * Math.Sin(x * 0.06 + y * 0.04))
                    {
                        if (convertAt(x, y, isHallow, isCrimson))
                            converted++;
                    }
                }
            }
            return converted;
        }

        private void PopulateGenVarsFromLoadedTiles()
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;

            // Ensure vanilla statue list & metadata exist (vanilla "Reset" pass was disabled).
            try { InvokeStaticMethod(typeof(WorldGen), "SetupStatueList", Array.Empty<object>()); } catch { }

            int leftBeachEnd = 360;
            int rightBeachStart = Math.Max(400, w - 360);

            // 1. Detect actual ocean sand borders near surface
            int approxSurfY = Math.Clamp((int)Main.worldSurface, 80, h - 250);
            for (int x = 40; x < Math.Min(550, w / 5); x += 4)
            {
                for (int y = Math.Max(40, approxSurfY - 120); y < Math.Min(h - 200, approxSurfY + 80); y += 2)
                {
                    Tile t = Main.tile[x, y];
                    if (t.HasTile && t.TileType == TileID.Sand)
                    {
                        if (x > leftBeachEnd) leftBeachEnd = x;
                        break;
                    }
                }
            }
            for (int x = w - 40; x > Math.Max(w - 550, (w * 4) / 5); x -= 4)
            {
                for (int y = Math.Max(40, approxSurfY - 120); y < Math.Min(h - 200, approxSurfY + 80); y += 2)
                {
                    Tile t = Main.tile[x, y];
                    if (t.HasTile && t.TileType == TileID.Sand)
                    {
                        if (x < rightBeachStart) rightBeachStart = x;
                        break;
                    }
                }
            }
            leftBeachEnd = Math.Clamp(leftBeachEnd, 260, Math.Min(480, w / 5));
            rightBeachStart = Math.Clamp(rightBeachStart, Math.Max(w - 480, (w * 4) / 5), w - 260);

            // 2. Scan real continuous ground elevation across interior columns (ignores floating islands,
            //    Terra AWG asteroids, and giant living tree canopies by requiring deep solid ground below).
            var groundHeights = new List<int>(512);
            int surfSearchTop = Math.Max(60, approxSurfY - 160);
            int surfSearchBottom = Math.Min(h - 220, (int)Main.rockLayer + 80);
            for (int x = leftBeachEnd + 20; x < rightBeachStart - 20; x += 8)
            {
                for (int y = surfSearchTop; y < surfSearchBottom - 16; y++)
                {
                    Tile t = Main.tile[x, y];
                    if (!t.HasTile || IsSkyOrNonGroundTile(t.TileType))
                        continue;

                    // Verify continuous terrain underneath (>= 10 of next 16 tiles solid non-sky)
                    int solidBelow = 0;
                    for (int dy = 1; dy <= 16; dy++)
                    {
                        Tile tb = Main.tile[x, y + dy];
                        if (tb.HasTile && !IsSkyOrNonGroundTile(tb.TileType))
                            solidBelow++;
                    }
                    if (solidBelow >= 10)
                    {
                        groundHeights.Add(y);
                        break;
                    }
                }
            }

            int realSurfaceMinY;
            int realSurfaceMaxY;
            if (groundHeights.Count >= 10)
            {
                groundHeights.Sort();
                realSurfaceMinY = groundHeights[(int)(groundHeights.Count * 0.03)];
                realSurfaceMaxY = groundHeights[Math.Min(groundHeights.Count - 1, (int)(groundHeights.Count * 0.97))];
            }
            else
            {
                realSurfaceMinY = Math.Max(60, (int)Main.worldSurface - 40);
                realSurfaceMaxY = (int)Main.worldSurface + 40;
            }
            if (realSurfaceMinY >= realSurfaceMaxY)
            {
                realSurfaceMinY = Math.Max(60, (int)Main.worldSurface - 35);
                realSurfaceMaxY = (int)Main.worldSurface + 35;
            }

            // 3. Detect real Floating Islands & Sky Lakes above the true surface elevation
            var islandRects = new List<Rectangle>();
            int skyMaxY = Math.Max(50, realSurfaceMinY - 22);
            for (int x = 60; x < w - 60; x += 4)
            {
                for (int y = 24; y < skyMaxY; y += 3)
                {
                    Tile t = Main.tile[x, y];
                    if (!t.HasTile)
                        continue;
                    ushort tt = t.TileType;
                    if (tt != TileID.Cloud && tt != TileID.RainCloud && tt != TileID.SnowCloud && tt != TileID.Sunplate)
                        continue;

                    int mergedIdx = -1;
                    for (int k = 0; k < islandRects.Count; k++)
                    {
                        Rectangle r = islandRects[k];
                        if (x >= r.Left - 50 && x <= r.Right + 50 && y >= r.Top - 35 && y <= r.Bottom + 35)
                        {
                            mergedIdx = k;
                            break;
                        }
                    }
                    if (mergedIdx >= 0)
                    {
                        Rectangle r = islandRects[mergedIdx];
                        int nx1 = Math.Min(r.Left, x);
                        int ny1 = Math.Min(r.Top, y);
                        int nx2 = Math.Max(r.Right, x + 4);
                        int ny2 = Math.Max(r.Bottom, y + 3);
                        islandRects[mergedIdx] = new Rectangle(nx1, ny1, nx2 - nx1, ny2 - ny1);
                    }
                    else if (islandRects.Count < 30)
                    {
                        islandRects.Add(new Rectangle(x, y, 4, 3));
                    }
                }
            }
            // Filter out tiny stray cloud specks (< 16 tiles wide)
            islandRects.RemoveAll(r => r.Width < 16);

            // 4. Column-binned full-world scan (binWidth=16, step=2) so stray outlier tiles
            //    never blow up Desert, Snow, or Jungle bounds across the whole world.
            const int binWidth = 16;
            int numBins = (w + binWidth - 1) / binWidth;
            int[] snowCols = new int[numBins];
            int[] snowColMinY = new int[numBins];
            int[] snowColMaxY = new int[numBins];
            int[] desertCols = new int[numBins];
            int[] desertColMinY = new int[numBins];
            int[] desertColMaxY = new int[numBins];
            int[] jungleCols = new int[numBins];
            int[] dungeonCols = new int[numBins];
            int[] dungeonColMinY = new int[numBins];
            int[] dungeonColMaxY = new int[numBins];

            for (int b = 0; b < numBins; b++)
            {
                snowColMinY[b] = h;
                desertColMinY[b] = h;
                dungeonColMinY[b] = h;
            }

            int templeMinX = w, templeMaxX = 0, templeMinY = h, templeMaxY = 0;
            int shimmerMinX = w, shimmerMaxX = 0, shimmerMinY = h, shimmerMaxY = 0;
            int pyrMinX = w, pyrMaxX = 0, pyrMinY = h, pyrMaxY = 0;
            int blueBricks = 0, greenBricks = 0, pinkBricks = 0;
            int underworldTopY = h - 200;
            int lavaStartY = h;
            int undergroundDesertMinY = Math.Max(realSurfaceMinY + 20, (int)Main.worldSurface - 10);

            for (int x = 40; x < w - 40; x += 2)
            {
                int bin = x / binWidth;
                for (int y = 30; y < h - 20; y += 2)
                {
                    Tile tile = Main.tile[x, y];
                    if (tile.LiquidAmount > 0)
                    {
                        if (tile.LiquidType == LiquidID.Shimmer)
                        {
                            if (x < shimmerMinX) shimmerMinX = x;
                            if (x > shimmerMaxX) shimmerMaxX = x;
                            if (y < shimmerMinY) shimmerMinY = y;
                            if (y > shimmerMaxY) shimmerMaxY = y;
                        }
                        else if (tile.LiquidType == LiquidID.Lava && y > (int)Main.rockLayer && y < lavaStartY)
                        {
                            lavaStartY = y;
                        }
                    }

                    if (!tile.HasTile)
                        continue;

                    ushort t = tile.TileType;
                    if (y >= Math.Max(60, realSurfaceMinY - 15) &&
                        (t == TileID.SnowBlock || t == TileID.IceBlock || t == TileID.BreakableIce))
                    {
                        snowCols[bin]++;
                        if (y < snowColMinY[bin]) snowColMinY[bin] = y;
                        if (y > snowColMaxY[bin]) snowColMaxY[bin] = y;
                    }
                    else if (t == TileID.JungleGrass || t == TileID.LihzahrdBrick)
                    {
                        jungleCols[bin]++;
                        if (t == TileID.LihzahrdBrick)
                        {
                            if (x < templeMinX) templeMinX = x;
                            if (x > templeMaxX) templeMaxX = x;
                            if (y < templeMinY) templeMinY = y;
                            if (y > templeMaxY) templeMaxY = y;
                        }
                    }
                    else if (y >= undergroundDesertMinY && (
                        t == TileID.Sandstone || t == TileID.HardenedSand ||
                        t == TileID.CorruptSandstone || t == TileID.CrimsonSandstone ||
                        t == TileID.CorruptHardenedSand || t == TileID.CrimsonHardenedSand))
                    {
                        desertCols[bin]++;
                        if (y < desertColMinY[bin]) desertColMinY[bin] = y;
                        if (y > desertColMaxY[bin]) desertColMaxY[bin] = y;
                    }
                    else if (t == TileID.BlueDungeonBrick || t == TileID.GreenDungeonBrick || t == TileID.PinkDungeonBrick)
                    {
                        dungeonCols[bin]++;
                        if (y < dungeonColMinY[bin]) dungeonColMinY[bin] = y;
                        if (y > dungeonColMaxY[bin]) dungeonColMaxY[bin] = y;
                        if (t == TileID.BlueDungeonBrick) blueBricks++;
                        else if (t == TileID.GreenDungeonBrick) greenBricks++;
                        else pinkBricks++;
                    }
                    else if (t == TileID.SandstoneBrick && y < (int)Main.rockLayer + 120)
                    {
                        if (x < pyrMinX) pyrMinX = x;
                        if (x > pyrMaxX) pyrMaxX = x;
                        if (y < pyrMinY) pyrMinY = y;
                        if (y > pyrMaxY) pyrMaxY = y;
                    }
                    else if (t == TileID.Ash && y > h - 300 && y < underworldTopY)
                    {
                        underworldTopY = y;
                    }
                }
            }

            SetGenVar("worldSurface", Main.worldSurface);
            SetGenVar("worldSurfaceLow", (double)realSurfaceMinY);
            SetGenVar("worldSurfaceHigh", (double)realSurfaceMaxY);
            SetGenVar("rockLayer", Main.rockLayer);
            SetGenVar("rockLayerLow", Math.Max(Main.worldSurface + 50.0, Main.rockLayer - 30.0));
            SetGenVar("rockLayerHigh", Main.rockLayer + 30.0);
            SetGenVar("waterLine", (int)Main.rockLayer);
            int safeLavaMax = Math.Max((int)Main.rockLayer + 120, underworldTopY - 120);
            int defaultLavaLine = (int)((Main.rockLayer + Math.Max(Main.rockLayer + 100.0, safeLavaMax)) * 0.5);
            SetGenVar("lavaLine", lavaStartY < safeLavaMax ? Math.Clamp(lavaStartY, (int)Main.rockLayer + 60, safeLavaMax) : defaultLavaLine);
            SetGenVar("worldMinTileY", 40);
            SetGenVar("worldMaxTileY", h - 40);

            int dungeonSide = Main.dungeonX < w / 2 ? -1 : 1;
            SetGenVar("dungeonX", Main.dungeonX);
            SetGenVar("dungeonY", Main.dungeonY);
            SetGenVar("dungeonLocation", Main.dungeonX);
            SetGenVar("dungeonSide", dungeonSide);
            SetGenVar("beachBordersWidth", 275);
            SetGenVar("oceanDistance", Math.Max(leftBeachEnd, w - rightBeachStart));
            SetGenVar("leftBeachEnd", leftBeachEnd);
            SetGenVar("rightBeachStart", rightBeachStart);
            SetGenVar("oceanWaterStartRandomMin", 220);
            SetGenVar("oceanWaterStartRandomMax", 245);
            SetGenVar("oceanWaterForcedJungleLength", 275);
            SetGenVar("evilBiomeBeachAvoidance", 500);
            SetGenVar("evilBiomeAvoidanceMidFixer", 50);

            // Populate detected floating islands into GenVars arrays
            int[] islandHouseX = new int[30];
            int[] islandHouseY = new int[30];
            int[] islandStyle = new int[30];
            int islandCount = Math.Min(islandRects.Count, 30);
            for (int i = 0; i < islandCount; i++)
            {
                Rectangle ir = islandRects[i];
                islandHouseX[i] = ir.Center.X;
                islandHouseY[i] = ir.Center.Y;
                islandStyle[i] = 0;
            }
            SetGenVar("numIslandHouses", islandCount);
            SetGenVar("floatingIslandHouseX", islandHouseX);
            SetGenVar("floatingIslandHouseY", islandHouseY);
            SetGenVar("floatingIslandStyle", islandStyle);
            SetGenVar("skyLakes", 0);
            SetGenVar("skyLakeX", new int[30]);
            SetGenVar("skyLakeY", new int[30]);

            // Pyramid arrays
            int[] pyrX = new int[30];
            int[] pyrY = new int[30];
            int numPyr = 0;
            if (pyrMinX < pyrMaxX && pyrMinY < pyrMaxY && (pyrMaxX - pyrMinX) >= 20 && (pyrMaxX - pyrMinX) <= 300)
            {
                pyrX[0] = (pyrMinX + pyrMaxX) / 2;
                pyrY[0] = pyrMinY;
                numPyr = 1;
            }
            SetGenVar("numPyr", numPyr);
            SetGenVar("PyrX", pyrX);
            SetGenVar("PyrY", pyrY);

            // Dungeon bounds from main dungeon cluster
            int dMinX, dMaxX, dMinY = h, dMaxY = 0;
            if (FindMainBiomeSpanX(dungeonCols, binWidth, w, minBinHits: 4, maxGapBins: 3, out dMinX, out dMaxX))
            {
                int b0 = dMinX / binWidth;
                int b1 = Math.Min(numBins - 1, dMaxX / binWidth);
                for (int b = b0; b <= b1; b++)
                {
                    if (dungeonCols[b] >= 4)
                    {
                        if (dungeonColMinY[b] < dMinY) dMinY = dungeonColMinY[b];
                        if (dungeonColMaxY[b] > dMaxY) dMaxY = dungeonColMaxY[b];
                    }
                }
            }
            if (dMinX >= dMaxX || dMinY >= dMaxY)
            {
                dMinX = Math.Clamp(Main.dungeonX - 180, 40, w - 100);
                dMaxX = Math.Clamp(Main.dungeonX + 180, dMinX + 60, w - 40);
                dMinY = Math.Clamp(Main.dungeonY - 30, 40, h - 250);
                dMaxY = Math.Clamp(Main.dungeonY + 450, dMinY + 100, h - 200);
            }
            ushort dungeonBrick = TileID.BlueDungeonBrick;
            ushort dungeonWall = WallID.BlueDungeonUnsafe;
            ushort crackedBrick = TileID.CrackedBlueDungeonBrick;
            if (greenBricks >= blueBricks && greenBricks >= pinkBricks && greenBricks > 0)
            {
                dungeonBrick = TileID.GreenDungeonBrick;
                dungeonWall = WallID.GreenDungeonUnsafe;
                crackedBrick = TileID.CrackedGreenDungeonBrick;
            }
            else if (pinkBricks >= blueBricks && pinkBricks >= greenBricks && pinkBricks > 0)
            {
                dungeonBrick = TileID.PinkDungeonBrick;
                dungeonWall = WallID.PinkDungeonUnsafe;
                crackedBrick = TileID.CrackedPinkDungeonBrick;
            }
            // Ensure Main.dungeonX / Main.dungeonY point safely inside the detected dungeon cluster
            if (Main.dungeonX < dMinX - 80 || Main.dungeonX > dMaxX + 80 || Main.dungeonX < 40 || Main.dungeonX >= w - 40)
            {
                Main.dungeonX = Math.Clamp((dMinX + dMaxX) / 2, 60, w - 60);
                SetGenVar("dungeonX", Main.dungeonX);
                SetGenVar("dungeonLocation", Main.dungeonX);
            }
            if (Main.dungeonY < 40 || Main.dungeonY >= h - 100)
            {
                Main.dungeonY = Math.Clamp(dMinY, 60, h - 160);
                SetGenVar("dungeonY", Main.dungeonY);
            }

            int dungeonColorIdx = dungeonBrick == TileID.GreenDungeonBrick ? 1
                : (dungeonBrick == TileID.PinkDungeonBrick ? 2 : 0);

            // Clamp dungeon bounds safely away from world borders (mods scan +/-200 tiles around dMinX/dMaxX)
            int safeEdgeX = Math.Min(360, Math.Max(160, w / 12));
            dMinX = Math.Clamp(dMinX, safeEdgeX, Math.Max(safeEdgeX + 60, w - safeEdgeX - 80));
            dMaxX = Math.Clamp(dMaxX, dMinX + 60, w - safeEdgeX);
            dMinY = Math.Clamp(dMinY, Math.Max(60, realSurfaceMinY - 40), Math.Max(120, underworldTopY - 120));
            dMaxY = Math.Clamp(dMaxY, dMinY + 80, Math.Max(dMinY + 80, underworldTopY - 40));

            int[] dRoomX = new int[1000];
            int[] dRoomY = new int[1000];
            int[] dRoomSize = new int[1000];
            int[] dRoomL = new int[1000];
            int[] dRoomR = new int[1000];
            int[] dRoomT = new int[1000];
            int[] dRoomB = new int[1000];
            int numDRooms = 0;

            int stepDR = 28;
            for (int ry = dMinY + 40; ry < dMaxY - 40 && numDRooms < 16; ry += stepDR)
            {
                for (int rx = dMinX + 30; rx < dMaxX - 30 && numDRooms < 16; rx += stepDR)
                {
                    Tile rt = Main.tile[rx, ry];
                    if (rt.HasTile)
                        continue;
                    if (rt.WallType != WallID.BlueDungeonUnsafe &&
                        rt.WallType != WallID.GreenDungeonUnsafe &&
                        rt.WallType != WallID.PinkDungeonUnsafe &&
                        rt.WallType != WallID.BlueDungeonSlabUnsafe &&
                        rt.WallType != WallID.GreenDungeonSlabUnsafe &&
                        rt.WallType != WallID.PinkDungeonSlabUnsafe &&
                        rt.WallType != WallID.BlueDungeonTileUnsafe &&
                        rt.WallType != WallID.GreenDungeonTileUnsafe &&
                        rt.WallType != WallID.PinkDungeonTileUnsafe)
                        continue;

                    bool tooClose = false;
                    for (int k = 0; k < numDRooms; k++)
                    {
                        if (Math.Abs(dRoomX[k] - rx) < 48 && Math.Abs(dRoomY[k] - ry) < 48)
                        {
                            tooClose = true;
                            break;
                        }
                    }
                    if (tooClose)
                        continue;

                    int sz = 20;
                    dRoomX[numDRooms] = rx;
                    dRoomY[numDRooms] = ry;
                    dRoomSize[numDRooms] = sz;
                    dRoomL[numDRooms] = Math.Max(dMinX, rx - sz);
                    dRoomR[numDRooms] = Math.Min(dMaxX, rx + sz);
                    dRoomT[numDRooms] = Math.Max(dMinY, ry - sz);
                    dRoomB[numDRooms] = Math.Min(dMaxY, ry + sz);
                    numDRooms++;
                }
            }
            if (numDRooms == 0)
            {
                int dCenterX = (dMinX + dMaxX) / 2;
                int dCenterY = Math.Clamp((dMinY + dMaxY) / 2, dMinY + 20, Math.Max(dMinY + 20, dMaxY - 20));
                int sz = Math.Clamp(Math.Min(dMaxX - dMinX, dMaxY - dMinY) / 4, 15, 45);
                dRoomX[0] = dCenterX;
                dRoomY[0] = dCenterY;
                dRoomSize[0] = sz;
                dRoomL[0] = Math.Max(dMinX, dCenterX - sz);
                dRoomR[0] = Math.Min(dMaxX, dCenterX + sz);
                dRoomT[0] = Math.Max(dMinY, dCenterY - sz);
                dRoomB[0] = Math.Min(dMaxY, dCenterY + sz);
                numDRooms = 1;
            }

            SetGenVar("dMinX", dMinX);
            SetGenVar("dMaxX", dMaxX);
            SetGenVar("dMinY", dMinY);
            SetGenVar("dMaxY", dMaxY);
            SetGenVar("numDRooms", numDRooms);
            SetGenVar("dRoomX", dRoomX);
            SetGenVar("dRoomY", dRoomY);
            SetGenVar("dRoomSize", dRoomSize);
            SetGenVar("dRoomL", dRoomL);
            SetGenVar("dRoomR", dRoomR);
            SetGenVar("dRoomT", dRoomT);
            SetGenVar("dRoomB", dRoomB);
            SetGenVar("dungeonColor", dungeonColorIdx);
            SetGenVar("brick", dungeonBrick);
            SetGenVar("wall", dungeonWall);
            SetGenVar("crackedType", crackedBrick);
            SetGenVar("dungeonBrick", dungeonBrick);
            SetGenVar("dungeonWall", dungeonWall);

            // Snow bounds from main snow cluster + exact per-row snowMinX[] / snowMaxX[]
            int snowMinX, snowMaxX, snowMinY = h, snowMaxY = 0;
            if (FindMainBiomeSpanX(snowCols, binWidth, w, minBinHits: 15, maxGapBins: 3, out snowMinX, out snowMaxX))
            {
                int b0 = snowMinX / binWidth;
                int b1 = Math.Min(numBins - 1, snowMaxX / binWidth);
                for (int b = b0; b <= b1; b++)
                {
                    if (snowCols[b] >= 15)
                    {
                        if (snowColMinY[b] < snowMinY) snowMinY = snowColMinY[b];
                        if (snowColMaxY[b] > snowMaxY) snowMaxY = snowColMaxY[b];
                    }
                }
            }
            if (snowMinX >= snowMaxX || snowMinY >= snowMaxY)
            {
                snowMinX = dungeonSide < 0 ? w / 5 : (int)(w * 0.65);
                snowMaxX = snowMinX + w / 6;
                snowMinY = realSurfaceMinY;
                snowMaxY = Math.Min(h - 220, (int)Main.rockLayer + 200);
            }

            int[] snowMinRow = new int[h + 1];
            int[] snowMaxRow = new int[h + 1];
            for (int y = 0; y <= h; y++)
            {
                snowMinRow[y] = w;
                snowMaxRow[y] = 0;
            }
            int scanSX0 = Math.Max(40, snowMinX);
            int scanSX1 = Math.Min(w - 40, snowMaxX);
            for (int y = Math.Max(30, snowMinY); y <= Math.Min(h - 40, snowMaxY); y += 2)
            {
                for (int x = scanSX0; x <= scanSX1; x += 2)
                {
                    Tile tile = Main.tile[x, y];
                    if (tile.HasTile && (tile.TileType == TileID.SnowBlock || tile.TileType == TileID.IceBlock))
                    {
                        if (x < snowMinRow[y]) snowMinRow[y] = x;
                        if (x > snowMaxRow[y]) snowMaxRow[y] = x;
                    }
                }
            }
            int lastSnowLeft = snowMinX;
            int lastSnowRight = snowMaxX;
            for (int y = 0; y <= h; y++)
            {
                if (snowMinRow[y] < snowMaxRow[y])
                {
                    lastSnowLeft = snowMinRow[y];
                    lastSnowRight = snowMaxRow[y];
                }
                else if (y >= snowMinY && y <= snowMaxY)
                {
                    snowMinRow[y] = lastSnowLeft;
                    snowMaxRow[y] = lastSnowRight;
                }
                else
                {
                    snowMinRow[y] = snowMinX;
                    snowMaxRow[y] = snowMaxX;
                }
            }
            snowMinY = Math.Clamp(snowMinY, Math.Max(60, realSurfaceMinY - 10), Math.Max(120, underworldTopY - 150));
            snowMaxY = Math.Clamp(snowMaxY, snowMinY + 120, Math.Max(snowMinY + 120, underworldTopY - 40));
            SetGenVar("snowOriginLeft", snowMinX);
            SetGenVar("snowOriginRight", snowMaxX);
            SetGenVar("snowTop", snowMinY);
            SetGenVar("snowBottom", snowMaxY);
            SetGenVar("snowMinX", snowMinRow);
            SetGenVar("snowMaxX", snowMaxRow);

            // Jungle bounds from main jungle cluster — clamped safely inside ocean margins so
            // mods scanning wide radii around [jungleMinX..jungleMaxX] (e.g. VernalPass) never OOB.
            int biomeSafeMarginX = Math.Min(380, Math.Max(leftBeachEnd + 20, w / 12));
            int biomeSafeRightX = Math.Max(biomeSafeMarginX + 200, Math.Min(rightBeachStart - 20, w - biomeSafeMarginX));
            int jungleMinX, jungleMaxX;
            if (!FindMainBiomeSpanX(jungleCols, binWidth, w, minBinHits: 8, maxGapBins: 4, out jungleMinX, out jungleMaxX))
            {
                jungleMinX = dungeonSide < 0 ? (int)(w * 0.62) : (int)(w * 0.18);
                jungleMaxX = jungleMinX + w / 5;
            }
            jungleMinX = Math.Clamp(jungleMinX, biomeSafeMarginX, Math.Max(biomeSafeMarginX, biomeSafeRightX - 200));
            jungleMaxX = Math.Clamp(jungleMaxX, Math.Min(jungleMinX + 200, biomeSafeRightX), biomeSafeRightX);
            SetGenVar("jungleMinX", jungleMinX);
            SetGenVar("jungleMaxX", jungleMaxX);
            SetGenVar("jungleOriginX", (jungleMinX + jungleMaxX) / 2);
            SetGenVar("jungleHut", TileID.RichMahogany);
            SetGenVar("numMCaves", 0);
            SetGenVar("mCaveX", new int[30]);
            SetGenVar("mCaveY", new int[30]);

            _hasExistingTemple = templeMinX < templeMaxX && templeMinY < templeMaxY &&
                (templeMaxX - templeMinX) >= 30 && (templeMaxY - templeMinY) >= 20;
            _hasExistingShimmer = shimmerMinX < shimmerMaxX && shimmerMinY < shimmerMaxY;

            if (_hasExistingTemple)
            {
                SetGenVar("tLeft", templeMinX);
                SetGenVar("tRight", templeMaxX);
                SetGenVar("tTop", templeMinY);
                SetGenVar("tBottom", templeMaxY);
            }
            else
            {
                int jMid = (jungleMinX + jungleMaxX) / 2;
                int tY = Math.Clamp((int)Main.rockLayer + 120, 120, Math.Max(200, underworldTopY - 120));
                SetGenVar("tLeft", Math.Clamp(jMid - 60, 80, w - 160));
                SetGenVar("tRight", Math.Clamp(jMid + 60, 160, w - 80));
                SetGenVar("tTop", tY);
                SetGenVar("tBottom", Math.Min(underworldTopY - 40, tY + 90));
            }

            // Shimmer position (clamped safely so Final Cleanup's ShimmerCleanUp never throws)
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

            // Underground Desert bounds from main desert cluster (ignores scattered ocean/cave sandstone)
            int desertMinX, desertMaxX, desertMinY = h, desertMaxY = 0;
            if (FindMainBiomeSpanX(desertCols, binWidth, w, minBinHits: 20, maxGapBins: 3, out desertMinX, out desertMaxX))
            {
                int b0 = desertMinX / binWidth;
                int b1 = Math.Min(numBins - 1, desertMaxX / binWidth);
                for (int b = b0; b <= b1; b++)
                {
                    if (desertCols[b] >= 20)
                    {
                        if (desertColMinY[b] < desertMinY) desertMinY = desertColMinY[b];
                        if (desertColMaxY[b] > desertMaxY) desertMaxY = desertColMaxY[b];
                    }
                }
            }
            Rectangle desertRect = (desertMinX < desertMaxX && desertMinY < desertMaxY)
                ? new Rectangle(desertMinX, desertMinY, desertMaxX - desertMinX, desertMaxY - desertMinY)
                : new Rectangle(
                    dungeonSide < 0 ? (int)(w * 0.55) : (int)(w * 0.30),
                    (int)Main.worldSurface + 20,
                    w / 8,
                    Math.Max(180, (int)(Main.rockLayer - Main.worldSurface) + 180));

            SetGenVar("UndergroundDesertLocation", desertRect);
            SetGenVar("UndergroundDesertHiveLocation", desertRect);
            SetGenVar("desertHiveLeft", desertRect.Left);
            SetGenVar("desertHiveRight", desertRect.Right);
            SetGenVar("desertHiveHigh", desertRect.Top);
            SetGenVar("desertHiveLow", desertRect.Bottom);

            // Protect core landmarks tightly in GenVars.structures (Spawn, Dungeon, Temple, Shimmer, Islands, Pyramid)
            var structures = new StructureMap();
            structures.AddProtectedStructure(new Rectangle(Main.spawnTileX - 30, Main.spawnTileY - 25, 60, 50), 4);
            structures.AddProtectedStructure(new Rectangle(dMinX, dMinY, Math.Max(1, dMaxX - dMinX), Math.Max(1, dMaxY - dMinY)), 4);
            if (templeMinX < templeMaxX && templeMinY < templeMaxY)
            {
                structures.AddProtectedStructure(
                    new Rectangle(templeMinX, templeMinY, templeMaxX - templeMinX, templeMaxY - templeMinY), 6);
            }
            if (shimmerMinX < shimmerMaxX && shimmerMinY < shimmerMaxY)
            {
                structures.AddProtectedStructure(
                    new Rectangle(
                        Math.Max(0, shimmerMinX - 10),
                        Math.Max(0, shimmerMinY - 10),
                        (shimmerMaxX - shimmerMinX) + 20,
                        (shimmerMaxY - shimmerMinY) + 20),
                    4);
            }
            for (int i = 0; i < islandCount; i++)
            {
                structures.AddProtectedStructure(islandRects[i], 4);
            }
            if (numPyr > 0)
            {
                structures.AddProtectedStructure(new Rectangle(pyrMinX, pyrMinY, pyrMaxX - pyrMinX, pyrMaxY - pyrMinY), 4);
            }
            SetGenVar("structures", structures);

            if (WorldGen.SavedOreTiers.Copper > 0)
            {
                SetGenVar("copper", WorldGen.SavedOreTiers.Copper);
                SetGenVar("copperBar", WorldGen.SavedOreTiers.Copper == TileID.Tin ? ItemID.TinBar : ItemID.CopperBar);
            }
            if (WorldGen.SavedOreTiers.Iron > 0)
            {
                SetGenVar("iron", WorldGen.SavedOreTiers.Iron);
                SetGenVar("ironBar", WorldGen.SavedOreTiers.Iron == TileID.Lead ? ItemID.LeadBar : ItemID.IronBar);
            }
            if (WorldGen.SavedOreTiers.Silver > 0)
            {
                SetGenVar("silver", WorldGen.SavedOreTiers.Silver);
                SetGenVar("silverBar", WorldGen.SavedOreTiers.Silver == TileID.Tungsten ? ItemID.TungstenBar : ItemID.SilverBar);
            }
            if (WorldGen.SavedOreTiers.Gold > 0)
            {
                SetGenVar("gold", WorldGen.SavedOreTiers.Gold);
                SetGenVar("goldBar", WorldGen.SavedOreTiers.Gold == TileID.Platinum ? ItemID.PlatinumBar : ItemID.GoldBar);
            }

            // Initialize remaining vanilla GenVars arrays normally allocated by the skipped "Reset" pass
            // so cross-mod compat passes never hit null/zero-length arrays.
            SetGenVar("hellChest", 0);
            SetGenVar("hellChestItem", new int[] { ItemID.DarkLance, ItemID.Sunfury, ItemID.Flamelash, ItemID.FlowerofFire, ItemID.HellwingBow });
            SetGenVar("numDDoors", 0);
            SetGenVar("DDoorX", new int[500]);
            SetGenVar("DDoorY", new int[500]);
            SetGenVar("DDoorPos", new int[500]);
            SetGenVar("numDPlats", 0);
            SetGenVar("DPlatformX", new int[500]);
            SetGenVar("DPlatformY", new int[500]);
            SetGenVar("numJChests", 0);
            SetGenVar("JChestX", new int[100]);
            SetGenVar("JChestY", new int[100]);
            SetGenVar("numLakes", 0);
            SetGenVar("LakeX", new int[100]);
            SetGenVar("numOasis", 0);
            SetGenVar("oasisPosition", new Point[20]);
            SetGenVar("oasisWidth", new int[20]);
            SetGenVar("numHives", 0);
            SetGenVar("hiveX", new int[100]);
            SetGenVar("hiveY", new int[100]);
            SetGenVar("numLarva", 0);
            SetGenVar("larvaX", new int[100]);
            SetGenVar("larvaY", new int[100]);
            SetGenVar("floatingIslandSolid", new bool[30]);

            LogInfo(
                $"[AWG Bridge] Reconstructed GenVars: size={w}x{h}, surface=[{realSurfaceMinY}..{realSurfaceMaxY}], " +
                $"islands={islandCount}, dungeon=[{dMinX}..{dMaxX},{dMinY}..{dMaxY}] (side={dungeonSide}), " +
                $"snow=[{snowMinX}..{snowMaxX},{snowMinY}..{snowMaxY}], jungle=[{jungleMinX}..{jungleMaxX}], " +
                $"shimmer=({(int)shimmerX},{(int)shimmerY}), desert={desertRect}");
        }

        // =========================================================================
        // Post-Mod Full-World Map Preview PNG Renderer (Headless-Safe, Zero-MapHelper)
        // =========================================================================

        private void RenderPostModMapPng(string outputPath)
        {
            int w = Main.maxTilesX;
            int h = Main.maxTilesY;
            if (w <= 0 || h <= 0)
                return;

            var sw = Stopwatch.StartNew();

            int tileCount = Math.Max(TileID.Count, TileLoader.TileCount);
            int wallCount = Math.Max(WallID.Count, WallLoader.WallCount);
            var tileColors = new Color[tileCount];
            var tileHasColor = new bool[tileCount];
            var wallColors = new Color[wallCount];
            var wallHasColor = new bool[wallCount];
            var tileOwnerMod = new string[tileCount];

            // 1. Precompute rich vanilla tile & wall palettes (pure data — never calls
            //    client-only MapHelper APIs that throw NullReferenceException on dedicated servers).
            for (int t = 0; t < TileID.Count; t++)
            {
                tileColors[t] = ComputeVanillaTileColor((ushort)t);
                tileHasColor[t] = true;
            }
            for (int wl = 0; wl < WallID.Count; wl++)
            {
                wallColors[wl] = ComputeVanillaWallColor((ushort)wl);
                wallHasColor[wl] = true;
            }

            // 2. Pull real mod-author colors from MapLoader.tileEntries / wallEntries.
            int loaderTileColors = LoadRegisteredModMapColors("tileEntries", tileColors, tileHasColor, TileID.Count);
            int loaderWallColors = LoadRegisteredModMapColors("wallEntries", wallColors, wallHasColor, WallID.Count);

            // 3. Guarantee every modded tile & wall has a vivid, biome-appropriate color.
            for (int t = TileID.Count; t < tileCount; t++)
            {
                ModTile mt = ModContent.GetModTile(t);
                tileOwnerMod[t] = mt?.Mod?.Name ?? "UnknownMod";
                if (!tileHasColor[t])
                {
                    tileColors[t] = ComputeModTileColor(t);
                    tileHasColor[t] = true;
                }
            }
            for (int wl = WallID.Count; wl < wallCount; wl++)
            {
                if (!wallHasColor[wl])
                {
                    wallColors[wl] = ComputeModWallColor(wl);
                    wallHasColor[wl] = true;
                }
            }

            string dir = Path.GetDirectoryName(outputPath);
            if (!string.IsNullOrEmpty(dir))
                Directory.CreateDirectory(dir);

            string idatTemp = outputPath + ".idat.tmp";
            string pngTemp = outputPath + ".tmp";
            int moddedTilesSeen = 0;
            int moddedWallsSeen = 0;
            var perModTiles = new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase);

            try
            {
                byte[] scanline = new byte[w * 3 + 1];
                scanline[0] = 0;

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

                            if (tile.HasTile)
                            {
                                ushort tt = tile.TileType;
                                if (tt < tileCount)
                                {
                                    c = tileColors[tt];
                                    if (tt >= TileID.Count)
                                    {
                                        moddedTilesSeen++;
                                        string owner = tileOwnerMod[tt];
                                        perModTiles.TryGetValue(owner, out int prev);
                                        perModTiles[owner] = prev + 1;
                                    }
                                }
                                else
                                {
                                    c = new Color(180, 120, 210);
                                }
                            }
                            else if (tile.LiquidAmount > 0)
                            {
                                c = tile.LiquidType switch
                                {
                                    LiquidID.Lava => new Color(253, 55, 16),
                                    LiquidID.Honey => new Color(254, 194, 20),
                                    LiquidID.Shimmer => new Color(215, 120, 255),
                                    _ => new Color(24, 96, 215),
                                };
                            }
                            else if (tile.WallType > 0)
                            {
                                ushort wt = tile.WallType;
                                if (wt < wallCount)
                                {
                                    c = wallColors[wt];
                                    if (wt >= WallID.Count)
                                        moddedWallsSeen++;
                                }
                                else
                                {
                                    c = new Color(78, 68, 64);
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
                LogInfo(
                    $"[AWG Bridge] Rendered post-mod map preview ({w}x{h}, {sizeBytes / 1024} KB, " +
                    $"{moddedTilesSeen} modded tiles, {moddedWallsSeen} modded walls, " +
                    $"modColors={loaderTileColors}t/{loaderWallColors}w) in {sw.ElapsedMilliseconds}ms.");

                if (perModTiles.Count > 0)
                {
                    string breakdown = string.Join(", ", perModTiles
                        .OrderByDescending(kv => kv.Value)
                        .Select(kv => $"{kv.Key}={kv.Value}"));
                    LogInfo($"[AWG Bridge] Modded tiles placed by mod: {breakdown}");
                }
            }
            finally
            {
                try { if (File.Exists(idatTemp)) File.Delete(idatTemp); } catch { }
                try { if (File.Exists(pngTemp)) File.Delete(pngTemp); } catch { }
            }
        }

        private static int LoadRegisteredModMapColors(string fieldName, Color[] colors, bool[] hasColor, int minId)
        {
            int loaded = 0;
            try
            {
                Type mapLoaderType = typeof(ModLoader).Assembly.GetType("Terraria.ModLoader.MapLoader");
                if (mapLoaderType == null)
                    return 0;

                FieldInfo entriesField = mapLoaderType.GetField(fieldName, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
                if (entriesField?.GetValue(null) is not System.Collections.IDictionary dict)
                    return 0;

                foreach (System.Collections.DictionaryEntry de in dict)
                {
                    int id = Convert.ToInt32(de.Key);
                    if (id < minId || id >= colors.Length)
                        continue;
                    if (de.Value is not System.Collections.IEnumerable list)
                        continue;

                    foreach (object entry in list)
                    {
                        if (entry == null)
                            continue;
                        Type et = entry.GetType();
                        Color? found = null;
                        FieldInfo cf = et.GetField("color", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance)
                            ?? et.GetField("Color", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance);
                        if (cf?.GetValue(entry) is Color c1)
                            found = c1;
                        else
                        {
                            PropertyInfo cp = et.GetProperty("Color", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance)
                                ?? et.GetProperty("color", BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Instance);
                            if (cp?.GetValue(entry) is Color c2)
                                found = c2;
                        }

                        if (found is Color col && col.A > 0)
                        {
                            colors[id] = col;
                            hasColor[id] = true;
                            loaded++;
                            break;
                        }
                    }
                }
            }
            catch
            {
            }
            return loaded;
        }

        private static Color ComputeBackgroundColor(int y, int surfaceY, int rockY, int hellY, int h)
        {
            if (y < surfaceY)
                return new Color(155, 209, 255);
            if (y < rockY)
                return new Color(98, 70, 52);
            if (y < hellY)
                return new Color(74, 74, 78);
            float ht = Math.Clamp((y - hellY) / (float)Math.Max(1, h - hellY), 0f, 1f);
            return new Color(
                (int)(54 + ht * 32),
                (int)(28 + ht * 10),
                (int)(28 + ht * 6));
        }

        private static Color ComputeVanillaTileColor(ushort t)
        {
            switch (t)
            {
                case TileID.Dirt: return new Color(151, 107, 75);
                case TileID.Stone: return new Color(128, 128, 128);
                case TileID.Grass: return new Color(28, 216, 94);
                case TileID.ClayBlock: return new Color(146, 81, 68);
                case TileID.Silt: return new Color(108, 108, 118);
                case TileID.Slush: return new Color(138, 166, 178);
                case TileID.Sand: return new Color(211, 198, 111);
                case TileID.HardenedSand: return new Color(201, 162, 100);
                case TileID.Sandstone: return new Color(178, 132, 82);
                case TileID.Ebonsand:
                case TileID.CorruptHardenedSand:
                case TileID.CorruptSandstone: return new Color(103, 94, 130);
                case TileID.Crimsand:
                case TileID.CrimsonHardenedSand:
                case TileID.CrimsonSandstone: return new Color(138, 66, 68);
                case TileID.Pearlsand:
                case TileID.HallowHardenedSand:
                case TileID.HallowSandstone: return new Color(214, 190, 216);
                case TileID.SnowBlock: return new Color(216, 238, 244);
                case TileID.IceBlock:
                case TileID.BreakableIce: return new Color(144, 195, 232);
                case TileID.CorruptIce: return new Color(140, 122, 186);
                case TileID.FleshIce: return new Color(196, 108, 116);
                case TileID.HallowedIce: return new Color(210, 152, 224);
                case TileID.Mud: return new Color(92, 68, 73);
                case TileID.JungleGrass: return new Color(143, 215, 29);
                case TileID.MushroomGrass: return new Color(78, 106, 234);
                case TileID.Ash: return new Color(68, 68, 76);
                case TileID.AshGrass: return new Color(210, 92, 34);
                case TileID.Ebonstone:
                case TileID.CorruptGrass: return new Color(108, 92, 148);
                case TileID.Crimstone:
                case TileID.CrimsonGrass: return new Color(176, 56, 64);
                case TileID.Pearlstone:
                case TileID.HallowedGrass: return new Color(176, 152, 198);
                case TileID.BlueDungeonBrick:
                case TileID.CrackedBlueDungeonBrick: return new Color(66, 86, 134);
                case TileID.GreenDungeonBrick:
                case TileID.CrackedGreenDungeonBrick: return new Color(62, 114, 92);
                case TileID.PinkDungeonBrick:
                case TileID.CrackedPinkDungeonBrick: return new Color(138, 74, 124);
                case TileID.LihzahrdBrick: return new Color(141, 56, 0);
                case TileID.Hive:
                case TileID.HoneyBlock: return new Color(214, 144, 24);
                case TileID.CrispyHoneyBlock: return new Color(132, 82, 42);
                case TileID.Marble: return new Color(218, 220, 228);
                case TileID.Granite: return new Color(48, 44, 88);
                case TileID.Obsidian:
                case TileID.ObsidianBrick: return new Color(62, 54, 92);
                case TileID.Hellstone:
                case TileID.HellstoneBrick: return new Color(188, 66, 48);
                case TileID.SandstoneBrick: return new Color(196, 174, 116);
                case TileID.Cloud: return new Color(238, 245, 252);
                case TileID.RainCloud:
                case TileID.SnowCloud: return new Color(182, 196, 212);
                case TileID.Sunplate: return new Color(184, 156, 88);
                case TileID.WoodBlock:
                case TileID.LivingWood:
                case TileID.Trees:
                case TileID.PalmTree: return new Color(151, 107, 75);
                case TileID.LeafBlock:
                case TileID.Cactus: return new Color(44, 166, 72);
                case TileID.Cobweb: return new Color(212, 212, 216);
                case TileID.MinecartTrack: return new Color(168, 168, 176);
                case TileID.Containers:
                case TileID.Containers2: return new Color(245, 200, 58);
                case TileID.Heart: return new Color(232, 58, 118);
                case TileID.ShadowOrbs: return new Color(172, 84, 206);
                case TileID.DemonAltar: return new Color(156, 78, 128);
                case TileID.Copper: return new Color(196, 114, 62);
                case TileID.Tin: return new Color(172, 166, 124);
                case TileID.Iron: return new Color(168, 146, 134);
                case TileID.Lead: return new Color(96, 112, 128);
                case TileID.Silver: return new Color(184, 196, 202);
                case TileID.Tungsten: return new Color(148, 182, 156);
                case TileID.Gold: return new Color(224, 196, 62);
                case TileID.Platinum: return new Color(188, 204, 214);
                case TileID.Demonite: return new Color(118, 104, 210);
                case TileID.Crimtane: return new Color(204, 62, 72);
            }

            if (TileID.Search.TryGetName(t, out string tName) && !string.IsNullOrEmpty(tName))
            {
                string low = tName.ToLowerInvariant();
                if (low.Contains("grass") || low.Contains("vine") || low.Contains("plant") || low.Contains("leaf") || low.Contains("moss"))
                    return new Color(56, 172, 74);
                if (low.Contains("snow") || low.Contains("ice"))
                    return new Color(178, 218, 236);
                if (low.Contains("sand") || low.Contains("desert"))
                    return new Color(196, 164, 102);
                if (low.Contains("crimson") || low.Contains("crim") || low.Contains("flesh"))
                    return new Color(168, 58, 66);
                if (low.Contains("corrupt") || low.Contains("ebon"))
                    return new Color(108, 92, 148);
                if (low.Contains("hallow") || low.Contains("pearl"))
                    return new Color(192, 156, 210);
                if (low.Contains("dungeon"))
                    return new Color(82, 96, 132);
                if (low.Contains("wood") || low.Contains("tree") || low.Contains("plank"))
                    return new Color(144, 102, 70);
                if (low.Contains("brick") || low.Contains("stone") || low.Contains("slab"))
                    return new Color(132, 132, 138);
                if (low.Contains("ore") || low.Contains("gem") || low.Contains("crystal"))
                    return new Color(214, 186, 106);
                if (low.Contains("chest") || low.Contains("pot") || low.Contains("crate"))
                    return new Color(216, 174, 78);
            }
            return new Color(142, 136, 130);
        }

        private static Color ComputeVanillaWallColor(ushort wt)
        {
            if (WallID.Search.TryGetName(wt, out string wName) && !string.IsNullOrEmpty(wName))
            {
                string low = wName.ToLowerInvariant();
                if (low.Contains("dirt") || low.Contains("cave"))
                    return new Color(88, 62, 46);
                if (low.Contains("stone") || low.Contains("rock"))
                    return new Color(72, 72, 76);
                if (low.Contains("mud") || low.Contains("jungle") || low.Contains("leaf") || low.Contains("grass"))
                    return new Color(56, 74, 48);
                if (low.Contains("snow") || low.Contains("ice"))
                    return new Color(118, 152, 178);
                if (low.Contains("sand") || low.Contains("desert"))
                    return new Color(134, 104, 62);
                if (low.Contains("crimson") || low.Contains("crim") || low.Contains("flesh"))
                    return new Color(98, 38, 44);
                if (low.Contains("corrupt") || low.Contains("ebon"))
                    return new Color(68, 56, 94);
                if (low.Contains("bluedungeon"))
                    return new Color(42, 54, 86);
                if (low.Contains("greendungeon"))
                    return new Color(38, 72, 58);
                if (low.Contains("pinkdungeon"))
                    return new Color(88, 48, 80);
                if (low.Contains("lihzahrd"))
                    return new Color(82, 34, 8);
                if (low.Contains("hive"))
                    return new Color(128, 82, 18);
                if (low.Contains("granite"))
                    return new Color(32, 30, 62);
                if (low.Contains("marble"))
                    return new Color(142, 144, 154);
                if (low.Contains("mushroom"))
                    return new Color(42, 54, 118);
                if (low.Contains("obsidian") || low.Contains("hellstone") || low.Contains("lava") || low.Contains("ember"))
                    return new Color(58, 38, 44);
                if (low.Contains("spider"))
                    return new Color(44, 38, 44);
                if (low.Contains("wood") || low.Contains("plank"))
                    return new Color(92, 66, 46);
                if (low.Contains("cloud"))
                    return new Color(192, 206, 224);
            }
            return new Color(76, 66, 62);
        }

        private static Color ComputeModTileColor(int tileType)
        {
            ModTile mt = ModContent.GetModTile(tileType);
            string fullName = mt?.FullName ?? ("ModTile_" + tileType);
            string name = (mt?.Name ?? fullName).ToLowerInvariant();
            uint hash = Fnv1a(fullName);

            bool isOre = tileType < TileID.Sets.Ore.Length && TileID.Sets.Ore[tileType];
            if (isOre || name.Contains("ore") || name.Contains("crystal") || name.Contains("gem") || name.Contains("bar"))
                return HsvToColor((hash % 360) / 360f, 0.78f, 0.96f);
            if (name.Contains("chest") || name.Contains("crate") || name.Contains("relic") || name.Contains("trophy"))
                return new Color(245, 202, 66);
            if (name.Contains("aquatic") || name.Contains("marine") || name.Contains("depth") || name.Contains("coral") || name.Contains("kelp"))
                return JitterColor(new Color(44, 142, 168), hash, 22);
            if (name.Contains("vitric") || name.Contains("glass") || name.Contains("neon") || name.Contains("star") || name.Contains("celestial"))
                return JitterColor(new Color(92, 224, 232), hash, 22);
            if (name.Contains("ice") || name.Contains("snow") || name.Contains("frost") || name.Contains("cryo") || name.Contains("glacier") || name.Contains("permafrost"))
                return JitterColor(new Color(168, 220, 242), hash, 16);
            if (name.Contains("sand") || name.Contains("desert") || name.Contains("dune") || name.Contains("pyramid") || name.Contains("sunken"))
                return JitterColor(new Color(214, 184, 114), hash, 18);
            if (name.Contains("jungle") || name.Contains("moss") || name.Contains("vine") || name.Contains("grass") || name.Contains("leaf") || name.Contains("flora") || name.Contains("root") || name.Contains("virulent"))
                return JitterColor(new Color(62, 174, 88), hash, 20);
            if (name.Contains("crimson") || name.Contains("blood") || name.Contains("flesh") || name.Contains("brimstone") || name.Contains("hell") || name.Contains("lava") || name.Contains("cinder"))
                return JitterColor(new Color(192, 58, 68), hash, 18);
            if (name.Contains("corrupt") || name.Contains("astral") || name.Contains("void") || name.Contains("abyss") || name.Contains("shadow") || name.Contains("nebula") || name.Contains("aether") || name.Contains("lunar") || name.Contains("govheil"))
                return JitterColor(new Color(128, 86, 198), hash, 22);
            if (name.Contains("wood") || name.Contains("plank") || name.Contains("timber") || name.Contains("tree") || name.Contains("beam"))
                return JitterColor(new Color(156, 110, 72), hash, 16);
            if (name.Contains("brick") || name.Contains("temple") || name.Contains("dungeon") || name.Contains("ruin") || name.Contains("vault") || name.Contains("marble") || name.Contains("granite") || name.Contains("slab") || name.Contains("stone") || name.Contains("obsidian"))
                return JitterColor(new Color(142, 136, 168), hash, 24);

            float hue = (hash % 360) / 360f;
            float sat = Main.tileSolid[tileType] ? 0.58f : 0.70f;
            float val = Main.tileSolid[tileType] ? 0.80f : 0.90f;
            return HsvToColor(hue, sat, val);
        }

        private static Color ComputeModWallColor(int wallType)
        {
            ModWall mw = ModContent.GetModWall(wallType);
            string fullName = mw?.FullName ?? ("ModWall_" + wallType);
            string name = (mw?.Name ?? fullName).ToLowerInvariant();
            uint hash = Fnv1a(fullName);

            Color baseCol;
            if (name.Contains("aquatic") || name.Contains("marine") || name.Contains("depth") || name.Contains("coral"))
                baseCol = new Color(28, 78, 102);
            else if (name.Contains("vitric") || name.Contains("glass") || name.Contains("neon") || name.Contains("star"))
                baseCol = new Color(54, 124, 140);
            else if (name.Contains("ice") || name.Contains("snow") || name.Contains("frost") || name.Contains("permafrost"))
                baseCol = new Color(92, 128, 148);
            else if (name.Contains("sand") || name.Contains("desert") || name.Contains("pyramid"))
                baseCol = new Color(128, 108, 66);
            else if (name.Contains("jungle") || name.Contains("moss") || name.Contains("leaf") || name.Contains("grass") || name.Contains("virulent"))
                baseCol = new Color(46, 98, 56);
            else if (name.Contains("crimson") || name.Contains("blood") || name.Contains("brimstone") || name.Contains("hell"))
                baseCol = new Color(110, 38, 44);
            else if (name.Contains("corrupt") || name.Contains("astral") || name.Contains("void") || name.Contains("abyss") || name.Contains("lunar") || name.Contains("govheil"))
                baseCol = new Color(76, 52, 120);
            else if (name.Contains("wood") || name.Contains("plank"))
                baseCol = new Color(96, 68, 46);
            else
                baseCol = HsvToColor((hash % 360) / 360f, 0.38f, 0.46f);

            return JitterColor(baseCol, hash, 12);
        }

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
            ihdr[8] = 8;
            ihdr[9] = 2;
            ihdr[10] = 0;
            ihdr[11] = 0;
            ihdr[12] = 0;

            using var outFs = new FileStream(pngPath, FileMode.Create, FileAccess.Write, FileShare.None, 65536);
            outFs.Write(sig, 0, sig.Length);
            WriteChunk(outFs, ihdrType, ihdr);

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

        private static void SetGenVar(string name, object value) =>
            SetStaticMember(typeof(GenVars), name, value);

        private static void SetStaticMember(Type type, string name, object value)
        {
            if (type == null || value == null)
                return;

            FieldInfo f = type.GetField(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (f != null && !f.IsInitOnly)
            {
                if (TryCoerceValue(value, f.FieldType, out object converted))
                {
                    f.SetValue(null, converted);
                    return;
                }
            }
            PropertyInfo p = type.GetProperty(name, BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static);
            if (p != null && p.CanWrite)
            {
                if (TryCoerceValue(value, p.PropertyType, out object converted))
                {
                    p.SetValue(null, converted);
                }
            }
        }

        private static bool TryCoerceValue(object value, Type targetType, out object converted)
        {
            if (targetType.IsInstanceOfType(value))
            {
                converted = value;
                return true;
            }
            try
            {
                if (value is IConvertible && targetType.IsPrimitive)
                {
                    converted = Convert.ChangeType(value, targetType);
                    return converted != null && targetType.IsInstanceOfType(converted);
                }
            }
            catch
            {
            }
            converted = null;
            return false;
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
