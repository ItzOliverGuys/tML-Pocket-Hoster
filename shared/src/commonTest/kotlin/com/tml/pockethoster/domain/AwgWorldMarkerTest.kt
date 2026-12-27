package com.tml.pockethoster.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AwgWorldMarkerTest {
    private fun le32(v: Int) = listOf(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v shr 24) and 0xFF)
    private fun netString(s: String): List<Int> {
        val b = s.encodeToByteArray().map { it.toInt() and 0xFF }
        return listOf(b.size) + b
    }

    /** A minimal 1.4.4 world header: format header, one section pointer, then the header section. */
    private fun worldHeader(guid: List<Int>): ByteArray {
        val prefix = mutableListOf<Int>()
        prefix += le32(279)
        prefix += "relogic".encodeToByteArray().map { it.toInt() }
        prefix += 2 // file type: world
        prefix += le32(1) // revision
        prefix += List(8) { 0 } // favorite flags
        prefix += listOf(1, 0) // one section
        val headerStart = prefix.size + 4 + 2 + 1
        prefix += le32(headerStart)
        prefix += listOf(1, 0) // tileFrameImportant: 1 entry
        prefix += 0 // its packed byte
        val body = netString("AWG World") + netString("12345") + List(8) { 7 } + guid + le32(42)
        return (prefix + body).map { it.toByte() }.toByteArray()
    }

    @Test
    fun readsGuidFromWorldHeader() {
        val guid = (1..16).toList()
        assertEquals("0102030405060708090a0b0c0d0e0f10", AwgWorldMarker.readWorldGuid(worldHeader(guid)))
    }

    @Test
    fun rejectsNonWorldBytes() {
        assertNull(AwgWorldMarker.readWorldGuid(ByteArray(0)))
        assertNull(AwgWorldMarker.readWorldGuid("not a world file at all".encodeToByteArray()))
        assertNull(AwgWorldMarker.readWorldGuid(worldHeader(List(16) { 0 })))
    }

    @Test
    fun markerRoundTripsAndMatches() {
        val entry = AwgWorldMarker.Entry("My_World.wld", "abcd")
        val parsed = AwgWorldMarker.parse(AwgWorldMarker.render(entry))
        assertEquals(entry, parsed)
        assertTrue(AwgWorldMarker.matches(parsed, "My_World.wld", "ABCD"))
        assertTrue(AwgWorldMarker.matches(parsed, "My_World.wld", null))
        assertFalse(AwgWorldMarker.matches(parsed, "My_World.wld", "ffff"))
        assertFalse(AwgWorldMarker.matches(parsed, "Other.wld", "abcd"))
        assertFalse(AwgWorldMarker.matches(null, "My_World.wld", "abcd"))
        assertNull(AwgWorldMarker.parse(""))
    }
}
