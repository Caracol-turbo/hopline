package dev.hopline.update

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VersionsTest {
    @Test
    fun newerVersionsCompareByNumberPerPart() {
        assertTrue(Versions.isNewer("1.3.1", "1.3.0"))
        assertTrue(Versions.isNewer("1.10.0", "1.3.1"))
        assertFalse(Versions.isNewer("1.3.1", "1.10.0"))
        assertFalse(Versions.isNewer("1.3.0", "1.3.0"))
        assertFalse(Versions.isNewer("1.3.0", "1.3.1"))
    }

    @Test
    fun leadingVIsIgnored() {
        assertContentEquals(intArrayOf(1, 2, 1), Versions.parse("v1.2.1"))
        assertContentEquals(intArrayOf(1, 2, 1), Versions.parse("V1.2.1"))
        assertTrue(Versions.isNewer("v1.2.1", "1.2.0"))
        assertTrue(Versions.isNewer("1.2.1", "v1.2.0"))
        assertFalse(Versions.isNewer("v1.2.0", "1.2.0"))
    }

    @Test
    fun suffixAfterDashOrPlusIsIgnored() {
        assertContentEquals(Versions.parse("1.3.0"), Versions.parse("1.3.0-beta"))
        assertContentEquals(Versions.parse("1.3.0"), Versions.parse("1.3.0+build.5"))
        assertFalse(Versions.isNewer("1.3.0-beta", "1.3.0"))
        assertFalse(Versions.isNewer("1.3.0", "1.3.0-beta"))
        assertTrue(Versions.isNewer("1.3.1-beta", "1.3.0"))
        assertEquals(0, Versions.compare(Versions.parse("1.3.0-rc1")!!, Versions.parse("1.3")!!))
    }

    @Test
    fun missingPartsAreZero() {
        assertContentEquals(intArrayOf(1, 3, 0), Versions.parse("1.3"))
        assertContentEquals(intArrayOf(2, 0, 0), Versions.parse("2"))
        assertEquals(0, Versions.compare(Versions.parse("1.3")!!, Versions.parse("1.3.0")!!))
        assertFalse(Versions.isNewer("1.3", "1.3.0"))
        assertTrue(Versions.isNewer("1.3.1", "1.3"))
    }

    @Test
    fun junkDoesNotParseAndIsNeverNewer() {
        for (junk in listOf("latest", "", null, "v1.x", "1.x", ".", "1.", "1..0", "1.2.3.4", "v", "-1.0")) {
            assertNull(Versions.parse(junk), "expected null for \"$junk\"")
        }
        assertFalse(Versions.isNewer("latest", "1.0.0"))
        assertFalse(Versions.isNewer("1.0.0", "latest"))
        assertFalse(Versions.isNewer("", "1.0.0"))
        assertFalse(Versions.isNewer(null, "1.0.0"))
        assertFalse(Versions.isNewer("1.0.0", null))
        assertFalse(Versions.isNewer(null, null))
        assertFalse(Versions.isNewer("v1.x", "1.0.0"))
        assertFalse(Versions.isNewer("1.0.0", "v1.x"))
    }

    @Test
    fun compareIsNumericPerPart() {
        assertTrue(Versions.compare(Versions.parse("1.3.0")!!, Versions.parse("1.3.1")!!) < 0)
        assertTrue(Versions.compare(Versions.parse("1.10.0")!!, Versions.parse("1.3.1")!!) > 0)
        assertEquals(0, Versions.compare(Versions.parse("1.3.0")!!, Versions.parse("v1.3.0")!!))
    }
}
