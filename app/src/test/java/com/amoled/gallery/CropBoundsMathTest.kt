package com.amoled.gallery

import com.amoled.gallery.ui.editor.CropBoundsMath
import com.amoled.gallery.ui.editor.CropHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropBoundsMathTest {

    @Test
    fun dragCrop_cornerAndEdgeStayWithinUnitBounds() {
        val moved = CropBoundsMath.dragCrop(
            left = 0.2f, top = 0.2f, right = 0.8f, bottom = 0.8f,
            dx = -0.5f, dy = -0.5f,
            handle = CropHandle.TOP_LEFT,
        )
        assertEquals(0f, moved[0], 0.001f)
        assertEquals(0f, moved[1], 0.001f)
        assertEquals(0.8f, moved[2], 0.001f)
        assertEquals(0.8f, moved[3], 0.001f)

        val shrunk = CropBoundsMath.dragCrop(
            left = 0.2f, top = 0.2f, right = 0.8f, bottom = 0.8f,
            dx = 0.9f, dy = 0f,
            handle = CropHandle.LEFT,
            minSpan = 0.14f,
        )
        assertTrue(shrunk[2] - shrunk[0] >= 0.139f)
    }

    @Test
    fun dragCrop_movePreservesDimensionsAndClampsToEdges() {
        val panned = CropBoundsMath.dragCrop(
            left = 0.1f, top = 0.2f, right = 0.6f, bottom = 0.7f,
            dx = 0.8f, dy = -0.5f,
            handle = CropHandle.MOVE,
        )
        assertEquals(0.5f, panned[0], 0.001f)
        assertEquals(0f, panned[1], 0.001f)
        assertEquals(1f, panned[2], 0.001f)
        assertEquals(0.5f, panned[3], 0.001f)
    }

    @Test
    fun dragCrop_lockedSquareRatioPreservesAspect() {
        val resized = CropBoundsMath.dragCrop(
            left = 0.1f, top = 0.1f, right = 0.9f, bottom = 0.9f,
            dx = -0.2f, dy = -0.1f,
            handle = CropHandle.BOTTOM_RIGHT,
            lockedRatio = 1f,
            imageAspect = 1f,
        )
        val w = resized[2] - resized[0]
        val h = resized[3] - resized[1]
        assertEquals(w, h, 0.01f)
        assertTrue(resized[2] <= 1f && resized[3] <= 1f)
    }
}
