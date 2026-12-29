package com.tml.pockethoster.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AwgWorldgenExtensionsTest {
    @Test
    fun defaultConfigsAreNotCustom() {
        assertFalse(AwgHellShapingConfig().isCustom)
        assertFalse(AwgHardmodeConfig().isCustom)
    }

    @Test
    fun hellShapingFormatsEnvAndStartY() {
        val hell = AwgHellShapingConfig(height = 320, lavaLevel = 0.55f, hellbridge = true)
        assertTrue(hell.isCustom)
        assertEquals(2080, hell.effectiveStartY(2400))
        assertEquals("height=320;lava=0.55;bridge=true", hell.toBridgeEnv())
    }

    @Test
    fun hardmodeConfigFormatsBridgeEnvAndSidecarJson() {
        val hm = AwgHardmodeConfig(
            pattern = AwgHardmodePattern.POCKETS,
            widthScale = 0.75f,
            protectSpawn = true,
            protectJungle = true,
            protectModded = true,
            ores = AwgHardmodeOres.ALL_SIX,
        )
        assertTrue(hm.isCustom)
        val env = hm.toBridgeEnv(instant = true)
        assertTrue("instant=true" in env)
        assertTrue("pattern=pockets" in env)
        assertTrue("width=0.75" in env)
        assertTrue("protectJungle=true" in env)
        assertTrue("protectModded=true" in env)
        assertTrue("ores=all6" in env)

        val json = hm.toSidecarJson()
        assertTrue("\"pattern\": \"pockets\"" in json)
        assertTrue("\"widthScale\": 0.75" in json)
        assertTrue("\"protectSpawn\": true" in json)
        assertTrue("\"ores\": \"all6\"" in json)
    }
}
