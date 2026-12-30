package com.amoled.gallery.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.amoled.gallery.ui.editor.EditorStroke
import com.amoled.gallery.ui.editor.PrivacyBlurMode
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Android fast Privacy Blur / Pixelate brush renderer.
 * Masks only the brushed strokes with either mosaic pixelation or smooth multi-pass box blur,
 * permanently obscuring faces, license plates, IDs, and phone numbers before export or share.
 */
object PrivacyBlurRenderer {

    fun applyPrivacyStrokes(
        source: Bitmap,
        strokes: List<EditorStroke>,
        mode: PrivacyBlurMode,
        strength: Float, // 0f..1f
    ): Bitmap {
        if (strokes.isEmpty()) return source
        val w = source.width
        val h = source.height
        val mutable = source.copy(Bitmap.Config.ARGB_8888, true)

        // 1. Build alpha mask from brushed privacy strokes
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val maskCanvas = Canvas(mask)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (stroke in strokes) {
            if (stroke.points.size < 2) continue
            val path = Path().apply {
                val p0 = stroke.points.first()
                moveTo(p0.x * w, p0.y * h)
                for (i in 1 until stroke.points.size - 1) {
                    val cur = stroke.points[i]
                    val nxt = stroke.points[i + 1]
                    quadTo(
                        cur.x * w, cur.y * h,
                        (cur.x + nxt.x) * 0.5f * w, (cur.y + nxt.y) * 0.5f * h,
                    )
                }
                val last = stroke.points.last()
                lineTo(last.x * w, last.y * h)
            }
            strokePaint.strokeWidth = (stroke.strokeWidthFraction * w).coerceAtLeast(14f)
            maskCanvas.drawPath(path, strokePaint)
        }

        // 2. Generate redacted full-frame layer (fast downscale/upscale for low-RAM speed)
        val factor = when (mode) {
            PrivacyBlurMode.PIXELATE -> (14 + (strength.coerceIn(0f, 1f) * 38f).toInt()).coerceIn(12, 64)
            PrivacyBlurMode.BLUR,
            PrivacyBlurMode.AUTO_PORTRAIT -> portraitBlurFactor(strength)
        }
        val smallW = max(8, w / factor)
        val smallH = max(8, h / factor)
        val downscaled = Bitmap.createScaledBitmap(mutable, smallW, smallH, mode != PrivacyBlurMode.PIXELATE)
        val softened = if (mode != PrivacyBlurMode.PIXELATE) {
            val blurredSmall = boxBlurOnce(downscaled)
            downscaled.recycle()
            blurredSmall
        } else {
            downscaled
        }
        val redactedLayer = Bitmap.createScaledBitmap(softened, w, h, mode != PrivacyBlurMode.PIXELATE)
        softened.recycle()

        // 3. Composite redactedLayer strictly through mask using DST_IN
        val maskedRedaction = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val compCanvas = Canvas(maskedRedaction)
        compCanvas.drawBitmap(redactedLayer, 0f, 0f, null)
        redactedLayer.recycle()
        val xferPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        compCanvas.drawBitmap(mask, 0f, 0f, xferPaint)
        mask.recycle()

        val finalCanvas = Canvas(mutable)
        finalCanvas.drawBitmap(maskedRedaction, 0f, 0f, null)
        maskedRedaction.recycle()
        return mutable
    }

    /**
     * Pure-Kotlin blur downscale factor curve for Auto Portrait / Gaussian bokeh (JVM unit-testable).
     */
    fun portraitBlurFactor(strength: Float): Int {
        return (4 + (strength.coerceIn(0f, 1f) * 26f).toInt()).coerceIn(4, 30)
    }

    /**
     * Applies smooth multi-pass bokeh/Gaussian blur to the background while keeping
     * the segmented foreground subject ([subjectCutout] with feathered alpha) razor crisp.
     */
    fun applyAutoPortraitBlur(
        source: Bitmap,
        subjectCutout: Bitmap,
        strength: Float,
    ): Bitmap {
        val w = source.width
        val h = source.height
        val factor = portraitBlurFactor(strength)
        val smallW = max(12, w / factor)
        val smallH = max(12, h / factor)

        // Multi-pass box blur at reduced scale approximates smooth creamy Gaussian bokeh fast
        val down = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        val pass1 = boxBlurOnce(down)
        if (down !== source) down.recycle()
        val pass2 = boxBlurOnce(pass1)
        pass1.recycle()
        val bokehBg = Bitmap.createScaledBitmap(pass2, w, h, true)
        pass2.recycle()

        val out = bokehBg.copy(Bitmap.Config.ARGB_8888, true)
        bokehBg.recycle()
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val alignedSubject = if (subjectCutout.width != w || subjectCutout.height != h) {
            Bitmap.createScaledBitmap(subjectCutout, w, h, true)
        } else {
            subjectCutout
        }
        canvas.drawBitmap(alignedSubject, 0f, 0f, paint)
        if (alignedSubject !== subjectCutout) alignedSubject.recycle()
        return out
    }

    private fun boxBlurOnce(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0; var g = 0; var b = 0; var c = 0
                for (dy in -1..1) {
                    val ny = min(max(y + dy, 0), h - 1)
                    for (dx in -1..1) {
                        val nx = min(max(x + dx, 0), w - 1)
                        val p = px[ny * w + nx]
                        r += Color.red(p); g += Color.green(p); b += Color.blue(p)
                        c++
                    }
                }
                out[y * w + x] = Color.rgb(r / c, g / c, b / c)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }
}
