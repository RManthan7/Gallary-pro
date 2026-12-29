package com.amoled.gallery.video

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioBalanceMathTest {

    @Test
    fun channelGainsHandleCenterFullLeftFullRightAndPartial() {
        assertEquals(1f to 1f, AudioBalanceMath.channelGains(0f))
        assertEquals(1f to 0f, AudioBalanceMath.channelGains(-1f))
        assertEquals(0f to 1f, AudioBalanceMath.channelGains(1f))

        val (lPart, rPart) = AudioBalanceMath.channelGains(-0.4f)
        assertEquals(1f, lPart, 0.001f)
        assertEquals(0.6f, rPart, 0.001f)

        val (lRight, rRight) = AudioBalanceMath.channelGains(0.75f)
        assertEquals(0.25f, lRight, 0.001f)
        assertEquals(1f, rRight, 0.001f)
    }

    @Test
    fun formatBalanceLabelMatchesExpectedUiStrings() {
        assertEquals("Center", AudioBalanceMath.formatBalanceLabel(0f))
        assertEquals("Center", AudioBalanceMath.formatBalanceLabel(0.01f))
        assertEquals("L 50%", AudioBalanceMath.formatBalanceLabel(-0.5f))
        assertEquals("R 100%", AudioBalanceMath.formatBalanceLabel(1.0f))
    }

    @Test
    fun playbackSpeedFormatsCleanly() {
        assertEquals("0.5×", PlaybackSpeedPresets.format(0.5f))
        assertEquals("1.0×", PlaybackSpeedPresets.format(1.0f))
        assertEquals("1.25×", PlaybackSpeedPresets.format(1.25f))
        assertEquals("2.0×", PlaybackSpeedPresets.format(2.0f))
    }
}
