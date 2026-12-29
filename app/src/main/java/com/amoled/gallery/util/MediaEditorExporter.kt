package com.amoled.gallery.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.toArgb
import com.amoled.gallery.data.MediaItem
import com.amoled.gallery.ui.editor.EditorState
import com.amoled.gallery.ui.editor.EditorTextFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Exports Phase 1 edited photos (Crop, Rotate/Flip, Adjust/Filter, Text, Draw)
 * and basic lossless video trims back into MediaStore as new non-destructive copies.
 */
object MediaEditorExporter {

    fun buildColorMatrix(
        brightness: Float,
        contrast: Float,
        saturation: Float,
        temperature: Float,
    ): ColorMatrix {
        val matrix = ColorMatrix()

        // Saturation
        val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
        matrix.postConcat(satMatrix)

        // Contrast & Brightness
        val c = contrast.coerceIn(0.4f, 1.8f)
        val b = brightness * 90f
        val translate = (-0.5f * c + 0.5f) * 255f + b
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        matrix.postConcat(contrastMatrix)

        // Warm / Cool temperature shift
        val warm = temperature * 28f
        val tempMatrix = ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, warm,
                0f, 1f, 0f, 0f, warm * 0.2f,
                0f, 0f, 1f, 0f, -warm,
                0f, 0f, 0f, 1f, 0f
            )
        )
        matrix.postConcat(tempMatrix)

        return matrix
    }

    suspend fun exportEditedImage(
        context: Context,
        item: MediaItem,
        state: EditorState,
        convertHeifToJpeg: Boolean,
        overrideBaseBitmap: Bitmap? = null,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val rawSource = if (overrideBaseBitmap != null) {
                overrideBaseBitmap.copy(Bitmap.Config.ARGB_8888, true)
            } else {
                HeifConverter.decodeBitmap(context, item.uri)
                    ?: throw IllegalStateException("Could not decode image for export")
            }

            // 0. Bake any pending Privacy Blur / Pixelate strokes before crop/export
            val source = if (state.blurStrokes.isNotEmpty()) {
                val redacted = PrivacyBlurRenderer.applyPrivacyStrokes(
                    source = rawSource,
                    strokes = state.blurStrokes,
                    mode = state.privacyBlurMode,
                    strength = state.blurIntensity,
                )
                if (redacted !== rawSource) rawSource.recycle()
                redacted
            } else {
                rawSource
            }

            // 1. Apply crop in normalized coordinates
            val left = (state.cropLeft.coerceIn(0f, 0.9f) * source.width).toInt()
            val top = (state.cropTop.coerceIn(0f, 0.9f) * source.height).toInt()
            val right = (state.cropRight.coerceIn(state.cropLeft + 0.1f, 1f) * source.width).toInt()
            val bottom = (state.cropBottom.coerceIn(state.cropTop + 0.1f, 1f) * source.height).toInt()
            val cropped = Bitmap.createBitmap(
                source,
                left,
                top,
                (right - left).coerceAtLeast(1),
                (bottom - top).coerceAtLeast(1),
            )
            if (cropped !== source) source.recycle()

            // 2. Apply rotation & flip
            val transform = Matrix().apply {
                postRotate(state.rotationDegrees.toFloat())
                postScale(
                    if (state.flipHorizontal) -1f else 1f,
                    if (state.flipVertical) -1f else 1f,
                )
            }
            val oriented = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, transform, true)
            if (oriented !== cropped) cropped.recycle()

            // 3. Apply color adjustments, brush strokes, and text overlays
            val resultBitmap = Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(resultBitmap)
            val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(
                    buildColorMatrix(
                        brightness = state.brightness,
                        contrast = state.contrast,
                        saturation = state.saturation,
                        temperature = state.temperature,
                    )
                )
            }
            canvas.drawBitmap(oriented, 0f, 0f, photoPaint)
            oriented.recycle()

            // Draw strokes
            state.strokes.forEach { stroke ->
                if (stroke.points.size < 2) return@forEach
                val path = Path().apply {
                    val first = stroke.points.first()
                    moveTo(first.x * resultBitmap.width, first.y * resultBitmap.height)
                    stroke.points.drop(1).forEach { pt ->
                        lineTo(pt.x * resultBitmap.width, pt.y * resultBitmap.height)
                    }
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = stroke.color.toArgb()
                    alpha = (stroke.alpha * 255).toInt().coerceIn(20, 255)
                    strokeWidth = (stroke.strokeWidthFraction * resultBitmap.width).coerceAtLeast(3f)
                }
                canvas.drawPath(path, paint)
            }

            // Text overlays
            state.textOverlays.forEach { overlay ->
                val typeface = when (overlay.font) {
                    EditorTextFont.SANS -> Typeface.SANS_SERIF
                    EditorTextFont.BOLD_DISPLAY -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    EditorTextFont.SERIF -> Typeface.SERIF
                    EditorTextFont.MONO -> Typeface.MONOSPACE
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.typeface = typeface
                    color = overlay.color.toArgb()
                    textAlign = Paint.Align.CENTER
                    textSize = (overlay.sizeSp / 320f) * resultBitmap.width.coerceAtLeast(320)
                    setShadowLayer(6f, 0f, 2f, android.graphics.Color.argb(160, 0, 0, 0))
                }
                canvas.drawText(
                    overlay.text,
                    overlay.xFraction * resultBitmap.width,
                    overlay.yFraction * resultBitmap.height,
                    paint,
                )
            }

            val hasAlpha = overrideBaseBitmap?.hasAlpha() == true
            val useJpeg = !hasAlpha && (convertHeifToJpeg || !item.mimeType.equals("image/png", ignoreCase = true))
            val ext = if (useJpeg) "jpg" else "png"
            val mime = if (useJpeg) "image/jpeg" else "image/png"
            val format = if (useJpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
            val baseName = item.displayName.substringBeforeLast('.')
            val outName = "${baseName}_edited_${System.currentTimeMillis()}.$ext"

            val savedUri = saveBitmapToMediaStore(context, resultBitmap, outName, mime, format)
            resultBitmap.recycle()
            savedUri
        }
    }

    suspend fun trimVideo(
        context: Context,
        item: MediaItem,
        startMs: Long,
        endMs: Long,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            require(endMs > startMs) { "End time must be after start time" }
            val tempDir = File(context.cacheDir, "edited_exports").apply { mkdirs() }
            val outFile = File(tempDir, "trim_${System.currentTimeMillis()}.mp4")

            val extractor = MediaExtractor()
            val pfd = context.contentResolver.openFileDescriptor(item.uri, "r")
                ?: throw IllegalStateException("Cannot open video for trimming")
            pfd.use {
                extractor.setDataSource(it.fileDescriptor)
                val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val trackIndexMap = HashMap<Int, Int>()
                var maxBufferSize = 1024 * 1024

                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                        extractor.selectTrack(i)
                        val dstTrack = muxer.addTrack(format)
                        trackIndexMap[i] = dstTrack
                        if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                            maxBufferSize = maxOf(maxBufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                        }
                    }
                }

                muxer.start()
                val startUs = startMs * 1000L
                val endUs = endMs * 1000L
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

                val buffer = ByteBuffer.allocate(maxBufferSize)
                val bufferInfo = MediaCodec.BufferInfo()
                while (true) {
                    bufferInfo.offset = 0
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val sampleTimeUs = extractor.sampleTime
                    if (sampleTimeUs > endUs) break
                    if (sampleTimeUs >= startUs) {
                        val trackIdx = extractor.sampleTrackIndex
                        val dstTrack = trackIndexMap[trackIdx]
                        if (dstTrack != null) {
                            bufferInfo.size = sampleSize
                            bufferInfo.presentationTimeUs = sampleTimeUs - startUs
                            bufferInfo.flags = extractor.sampleFlags
                            muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                        }
                    }
                    extractor.advance()
                }

                muxer.stop()
                muxer.release()
                extractor.release()
            }

            saveVideoFileToMediaStore(context, outFile, "TRIM_${item.displayName.substringBeforeLast('.')}.mp4")
                .also { outFile.delete() }
        }
    }

    private fun saveBitmapToMediaStore(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
        mimeType: String,
        format: Bitmap.CompressFormat,
    ): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Gallary")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create MediaStore entry")

        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(format, 93, out)
        } ?: throw IllegalStateException("Failed to write exported image")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }

    private fun saveVideoFileToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
    ): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Gallary")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Failed to create video MediaStore entry")

        resolver.openOutputStream(uri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out) }
        } ?: throw IllegalStateException("Failed to write trimmed video")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return uri
    }
}
