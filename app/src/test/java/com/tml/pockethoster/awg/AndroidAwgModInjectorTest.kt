package com.tml.pockethoster.awg

import com.tml.pockethoster.linux.Bind
import com.tml.pockethoster.linux.ProotEnvironment
import com.tml.pockethoster.linux.TmlLinuxLaunch
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAwgModInjectorTest {
    @Test
    fun injectionServerConfigUsesGuestPathsAndCodes() {
        val cfg = AndroidAwgConfig(
            worldName = "Calamity Isles",
            seed = "123456",
            size = AndroidAwgWorldSize.LARGE,
            difficulty = AndroidAwgDifficulty.MASTER,
        )
        val text = AndroidAwgModInjector.buildInjectionServerConfig(
            baseName = "Calamity_Isles",
            config = cfg,
            port = 17779,
        )
        val lines = text.lines()
        assertTrue("world=/srv/server/SaveData/Worlds/Calamity_Isles.wld" in lines)
        assertTrue("worldpath=/srv/server/SaveData/Worlds" in lines)
        assertTrue("modpath=/srv/server/SaveData/Mods" in lines)
        assertTrue("autocreate=3" in lines)
        assertTrue("worldname=Calamity Isles" in lines)
        assertTrue("difficulty=2" in lines)
        assertTrue("seed=123456" in lines)
        assertTrue("port=17779" in lines)
        assertTrue("ip=127.0.0.1" in lines)
    }

    @Test
    fun customDimensionsMapToClosestAutocreateCode() {
        assertEquals(1, AndroidAwgConfig(size = AndroidAwgWorldSize.CUSTOM, customWidth = 3000).closestAutocreateSizeCode)
        assertEquals(2, AndroidAwgConfig(size = AndroidAwgWorldSize.CUSTOM, customWidth = 6400).closestAutocreateSizeCode)
        assertEquals(3, AndroidAwgConfig(size = AndroidAwgWorldSize.CUSTOM, customWidth = 8400).closestAutocreateSizeCode)
    }

    @Test
    fun serverReadyLineMatchesTmodloaderReadyOutput() {
        assertTrue(AndroidAwgModInjector.isServerReadyLine("Listening on port 17779"))
        assertTrue(AndroidAwgModInjector.isServerReadyLine("Server started"))
        assertTrue(AndroidAwgModInjector.isServerReadyLine("Type 'help' for a list of commands."))
        assertFalse(AndroidAwgModInjector.isServerReadyLine("Generating structures... 45%"))
    }

    @Test
    fun checkModDependenciesResolvesTransitiveAndMissingDeps() {
        val catalog = listOf(
            AndroidAwgModCatalogItem("InfernumMode", "Infernum", "2.0", File("InfernumMode.tmod"), listOf("CalamityMod@2.0", "SubworldLibrary"), true),
            AndroidAwgModCatalogItem("CalamityMod", "Calamity", "2.0", File("CalamityMod.tmod"), listOf("Luminance"), false),
            AndroidAwgModCatalogItem("Luminance", "Luminance", "1.0", File("Luminance.tmod"), emptyList(), false),
        )
        val check = AndroidAwgModInjector.checkModDependencies(setOf("InfernumMode"), catalog)
        assertTrue(check.hasIssues)
        assertEquals(listOf("CalamityMod", "Luminance"), check.missingInstalled)
        assertEquals(listOf("SubworldLibrary"), check.missingUnavailable)
    }

    @Test
    fun tmlLinuxLaunchSupportsAwgStageBindAndEnvOutsideData() {
        val base = ProotEnvironment(
            prootBinary = File("/data/app/x/lib/arm64/libproot.so"),
            loaderBinary = File("/data/app/x/lib/arm64/libproot-loader.so"),
            rootfs = File("/data/user/0/com.tml.pockethoster/files/linux/distros/debian-13"),
            tmpDir = File("/data/user/0/com.tml.pockethoster/cache/proot/debian-13"),
        )
        val stageDir = File("/data/user/0/com.tml.pockethoster/cache/awg-abc12345")
        val inv = TmlLinuxLaunch.build(
            base = base,
            serverDir = File("/data/user/0/com.tml.pockethoster/files/servers/srv-1"),
            dotnetDir = File("/data/user/0/com.tml.pockethoster/files/runtimes/dotnet/8.0.22"),
            shimDir = File("/data/user/0/com.tml.pockethoster/files/linux/tools/hide_android"),
            totalRamBytes = 8L * 1024 * 1024 * 1024,
            configGuestPath = "${AndroidAwgModInjector.AWG_STAGE_GUEST_DIR}/${AndroidAwgModInjector.INJECT_CONFIG_NAME}",
            extraBinds = listOf(Bind(stageDir.absolutePath, AndroidAwgModInjector.AWG_STAGE_GUEST_DIR)),
            extraGuestEnv = mapOf(
                AndroidAwgModInjector.ENV_AWG_WLD to "${AndroidAwgModInjector.AWG_STAGE_GUEST_DIR}/world.wld",
                AndroidAwgModInjector.ENV_SKIP_PASSES to "Micro Biomes",
                AndroidAwgModInjector.ENV_MAP_OUT to "${AndroidAwgModInjector.AWG_STAGE_GUEST_DIR}/${AndroidAwgModInjector.MODDED_PREVIEW_NAME}",
            ),
        )
        assertTrue("--bind=${stageDir.absolutePath}:/srv/awg-stage" in inv.argv)
        assertTrue("POCKET_HOSTER_AWG_WLD=/srv/awg-stage/world.wld" in inv.argv)
        assertTrue("POCKET_HOSTER_AWG_SKIP_PASSES=Micro Biomes" in inv.argv)
        assertTrue("POCKET_HOSTER_AWG_MAP_OUT=/srv/awg-stage/modded-preview.png" in inv.argv)
        assertTrue(inv.guestCommand.containsAll(listOf("-config", "/srv/awg-stage/awg-inject-serverconfig.txt")))
    }

    @Test
    fun parseWorldGenProgressExtractsStageAndFractions() {
        val parsed = AndroidAwgModInjector.parseWorldGenProgress("8.8% - Forming mineral deposits - 42.5%")
        assertTrue(parsed != null)
        assertEquals(0.088f, parsed!!.first, 0.001f)
        assertEquals("Forming mineral deposits", parsed.second)
        assertEquals(42.5f, parsed.third, 0.01f)
        assertEquals(null, AndroidAwgModInjector.parseWorldGenProgress("Listening on port 39985"))
    }

    @Test
    fun allTwentyEightPresetsRenderValidIniWithBiomeSizes() {
        assertTrue(AndroidAwgPreset.entries.size >= 28)
        for (preset in AndroidAwgPreset.entries) {
            val cfg = AndroidAwgConfig(worldName = "TestWorld").withPreset(preset, AndroidAwgTrack.V1_6_1)
            val ini = cfg.renderIni(AndroidAwgTrack.V1_6_1)
            assertTrue("Missing [world] for $preset", "[world]" in ini)
            assertTrue("Missing [variation] for $preset", "[variation]" in ini)
            assertTrue("Missing desertSize for $preset", "desertSize =" in ini)
            assertTrue("Missing jungleSize for $preset", "jungleSize =" in ini)
            assertTrue("Missing dungeonSize for $preset", "dungeonSize =" in ini)
            assertTrue("Missing templeSize for $preset", "templeSize =" in ini)
        }
    }

    @Test
    fun deepHellAndContainedHardmodePresetsConfigureBridgePass() {
        val deepHell = AndroidAwgConfig(worldName = "Hell").withPreset(AndroidAwgPreset.DEEP_HELL_FORTRESS, AndroidAwgTrack.V1_6_1)
        assertTrue(deepHell.needsBridgePass)
        assertEquals(320, deepHell.hell.height)
        assertTrue(deepHell.hell.hellbridge)
        assertTrue("height=320" in deepHell.hell.toBridgeEnv())

        val hm = AndroidAwgConfig(worldName = "HM").withPreset(AndroidAwgPreset.HARDMODE_CONTAINED, AndroidAwgTrack.V1_6_1)
        assertTrue(hm.needsBridgePass)
        assertTrue(hm.hardmodeConfig.isCustom)
        assertTrue("hardmode = false" in hm.renderIni(AndroidAwgTrack.V1_6_1))
        assertTrue("pattern=pockets" in hm.hardmodeConfig.toBridgeEnv(instant = true))
    }
}
