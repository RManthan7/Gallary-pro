package com.amoled.gallery

import com.amoled.gallery.util.PrivacyBlurRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyBlurMathTest {

    @Test
    fun portraitBlurFactor_isClampedAndMonotonic() {
        val low = PrivacyBlurRenderer.portraitBlurFactor(0f)
        val mid = PrivacyBlurRenderer.portraitBlurFactor(0.5f)
        val high = PrivacyBlurRenderer.portraitBlurFactor(1f)
        assertEquals(4, low)
        assertEquals(30, high)
        assertTrue(low < mid && mid < high)
        assertEquals(4, PrivacyBlurRenderer.portraitBlurFactor(-2f))
        assertEquals(30, PrivacyBlurRenderer.portraitBlurFactor(5f))
    }
}
