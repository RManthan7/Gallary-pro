package com.amoled.gallery.phase2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentQuadMathTest {

    @Test
    fun orderCorners_returnsClockwiseTlTrBrBl() {
        val shuffled = listOf(
            QuadPoint(900f, 800f), // BR
            QuadPoint(100f, 120f), // TL
            QuadPoint(880f, 140f), // TR
            QuadPoint(80f, 820f),  // BL
        )
        val ordered = DocumentQuadMath.orderCorners(shuffled)
        assertEquals(QuadPoint(100f, 120f), ordered[0])
        assertEquals(QuadPoint(880f, 140f), ordered[1])
        assertEquals(QuadPoint(900f, 800f), ordered[2])
        assertEquals(QuadPoint(80f, 820f), ordered[3])
    }

    @Test
    fun computeOutputSize_respectsMaxDimAndAspect() {
        val quad = listOf(
            QuadPoint(0f, 0f),
            QuadPoint(1000f, 0f),
            QuadPoint(1000f, 2000f),
            QuadPoint(0f, 2000f),
        )
        val (w, h) = DocumentQuadMath.computeOutputSize(quad, maxDim = 1000)
        assertEquals(500, w)
        assertEquals(1000, h)
    }

    @Test
    fun isValidQuad_rejectsTinyRegionAndAcceptsDocument() {
        val doc = listOf(
            QuadPoint(100f, 100f),
            QuadPoint(900f, 100f),
            QuadPoint(900f, 900f),
            QuadPoint(100f, 900f),
        )
        assertTrue(DocumentQuadMath.isValidQuad(doc, 1000f, 1000f))

        val tiny = listOf(
            QuadPoint(0f, 0f),
            QuadPoint(100f, 0f),
            QuadPoint(100f, 100f),
            QuadPoint(0f, 100f),
        )
        assertFalse(DocumentQuadMath.isValidQuad(tiny, 1000f, 1000f))
    }
}
