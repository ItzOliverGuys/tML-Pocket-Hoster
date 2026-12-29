package com.tml.pockethoster.domain

import com.tml.pockethoster.storage.ServerProfileCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WorldFileChoiceTest {
    private val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val server = ServerConfig(
        id = id, name = "Server", software = ServerSoftware.TMODLOADER, version = null,
        world = WorldSettings("My World", WorldSize.SMALL, WorldDifficulty.NORMAL, "", 8, 7777),
        createdAt = 1L,
    )

    private fun info(name: String) = WorldFileInfo(name, 10L, 20L)

    @Test
    fun onlyPlainWldFilesAreSelectable() {
        assertTrue(WorldFileChoice.isSelectableFileName("Calamity.wld"))
        assertTrue(WorldFileChoice.isSelectableFileName("My World.wld"))
        assertFalse(WorldFileChoice.isSelectableFileName("Calamity.wld.bak"))
        assertFalse(WorldFileChoice.isSelectableFileName("Calamity.bak"))
        assertFalse(WorldFileChoice.isSelectableFileName("Calamity.twld"))
        assertFalse(WorldFileChoice.isSelectableFileName("Calamity.wld.tmp"))
        assertFalse(WorldFileChoice.isSelectableFileName(".wld"))
        assertFalse(WorldFileChoice.isSelectableFileName(".hidden.wld"))
        assertFalse(WorldFileChoice.isSelectableFileName("Calamity.WLD"))
        assertEquals(
            listOf("alpha", "Beta"),
            WorldFileChoice.selectableNames(listOf("Beta.wld", "Beta.twld", "alpha.wld", "alpha.wld.bak", "x.bak")),
        )
    }

    @Test
    fun pickerOnlyWithTwoOrMoreWorlds() {
        assertFalse(WorldFileChoice.shouldOfferChoice(emptyList()))
        assertFalse(WorldFileChoice.shouldOfferChoice(listOf(info("One"))))
        assertTrue(WorldFileChoice.shouldOfferChoice(listOf(info("One"), info("Two"))))
        assertEquals(listOf("a", "B", "c"), WorldFileChoice.selectable(listOf(info("c"), info("B"), info("a"))).map { it.baseName })
    }

    @Test
    fun worldFileNameUsesTheChoiceWhenSet() {
        assertEquals("My World", TerrariaServerConfigText.worldFileName(server))
        val chosen = WorldFileChoice.select(server, "Calamity")
        assertEquals("Calamity", TerrariaServerConfigText.worldFileName(chosen))
        assertEquals("My World", TerrariaServerConfigText.defaultWorldFileName(chosen))
        assertTrue("world=/w/Calamity.wld" in TerrariaServerConfigText.build(chosen, "/w/Calamity.wld", "/w", "/m").lines())
        assertNull(WorldFileChoice.select(chosen, null).world.selectedWorldFile)
        assertNull(WorldFileChoice.select(server, "../evil").world.selectedWorldFile)
    }

    @Test
    fun missingChoiceFallsBackAndIsCleared() {
        val chosen = WorldFileChoice.select(server, "Calamity")
        assertSame(chosen, WorldFileChoice.validated(chosen, listOf("Calamity", "My World")))
        val cleared = WorldFileChoice.validated(chosen, listOf("My World", "Other"))
        assertNull(cleared.world.selectedWorldFile)
        assertEquals("My World", TerrariaServerConfigText.worldFileName(cleared))
        assertNull(WorldFileChoice.validatedAgainstFiles(chosen, listOf("Calamity.wld.bak", "Calamity.twld")).world.selectedWorldFile)
        assertSame(server, WorldFileChoice.validated(server, emptyList()))
    }

    @Test
    fun choiceRoundTripsThroughTheProfile() {
        val chosen = WorldFileChoice.select(server, "Calamity Run")
        val text = ServerProfileCodec.encode(chosen)
        assertTrue("selectedWorldFile=Calamity Run" in text.lines())
        assertEquals(chosen, ServerProfileCodec.decode(text, id))
        assertFalse(ServerProfileCodec.encode(server).contains("selectedWorldFile"))
        assertNull(ServerProfileCodec.decode(ServerProfileCodec.encode(server) + "selectedWorldFile=a/b\n", id)!!.world.selectedWorldFile)
    }

    @Test
    fun pickerShowsForSingleImportedWorldWithDifferentName() {
        assertFalse(WorldFileChoice.shouldOfferChoice(listOf(info("My World")), server))
        assertTrue(WorldFileChoice.shouldOfferChoice(listOf(info("Red Cloud Adventure")), server))
        assertTrue(WorldFileChoice.shouldOfferChoice(emptyList(), WorldFileChoice.select(server, "Calamity")))
    }

    @Test
    fun existingWorldOmitsCreationKeysInServerConfig() {
        val fresh = TerrariaServerConfigText.build(server, "/w/My World.wld", "/w", "/m", worldExists = false).lines()
        assertTrue("autocreate=1" in fresh)
        assertTrue("worldname=My World" in fresh)
        assertTrue("difficulty=0" in fresh)

        val existing = TerrariaServerConfigText.build(
            server.copy(world = server.world.copy(seed = "custom3d")),
            "/w/3D_World.wld",
            "/w",
            "/m",
            worldExists = true,
        ).lines()
        assertTrue("world=/w/3D_World.wld" in existing)
        assertTrue("worldpath=/w" in existing)
        assertTrue("modpath=/m" in existing)
        assertFalse(existing.any { it.startsWith("autocreate=") })
        assertFalse(existing.any { it.startsWith("worldname=") })
        assertFalse(existing.any { it.startsWith("difficulty=") })
        assertFalse(existing.any { it.startsWith("seed=") })
    }
}
