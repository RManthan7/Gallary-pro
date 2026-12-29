package com.amoled.gallery.ui.theme

import com.amoled.gallery.ui.screens.computeCacheFraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AccentPresetsTest {

    @Test
    fun containsAllSixDefaultPresets() {
        val hexes = AccentPresets.All.map { it.hex }
        assertEquals(
            listOf("#00F0FF", "#9D4EDD", "#A3FF12", "#FF5A5F", "#FFB703", "#38BDF8"),
            hexes,
        )
    }

    @Test
    fun normalizeHexHandlesCaseWhitespaceAndPrefix() {
        assertEquals("#9D4EDD", AccentPresets.normalizeHex(" 9d4edd "))
        assertEquals("#A3FF12", AccentPresets.normalizeHex("#a3ff12"))
        assertEquals("#00F0FF", AccentPresets.normalizeHex("invalid"))
        assertEquals("#00F0FF", AccentPresets.normalizeHex("#12345"))
        assertEquals("#00F0FF", AccentPresets.normalizeHex("#GGGGGG"))
    }

    @Test
    fun parseHexOrNullValidatesStrictSixHexDigits() {
        assertNotNull(AccentPresets.parseHexOrNull("#FF5A5F"))
        assertNotNull(AccentPresets.parseHexOrNull("38bdf8"))
        assertNull(AccentPresets.parseHexOrNull("#FFF"))
        assertNull(AccentPresets.parseHexOrNull("#12345678"))
        assertNull(AccentPresets.parseHexOrNull(""))
    }

    @Test
    fun computeCacheFractionScalesUnitsProperly() {
        assertEquals(0.25f, computeCacheFraction("512.0 MB", 2.0f), 0.005f)
        assertEquals(0.5f, computeCacheFraction("1.00 GB", 2.0f), 0.005f)
        assertEquals(1.0f, computeCacheFraction("3.50 GB", 2.0f), 0.001f)
        assertEquals(0.0f, computeCacheFraction("unknown", 2.0f), 0.001f)
    }
}
