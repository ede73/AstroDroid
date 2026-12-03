package com.ede.astrodroid.horizon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.atan
import kotlin.math.roundToInt
import kotlin.math.tan

/**
 * Builds a rough, north-referenced equirectangular mosaic from overlapping camera frames.
 * Each frame is placed from its IMU bearing and elevation; overlap is averaged. This is
 * intentionally a lightweight field guide panorama, not a photogrammetric survey.
 */
object HorizonPanoramaStitcher {
    const val MIN_ALTITUDE = -35f
    const val MAX_ALTITUDE = 55f
    data class Frame(val file: File, val bearing: Float, val altitude: Float, val horizontalFov: Float)

    data class Result(val bitmap: Bitmap, val file: File)

    fun stitch(
        frames: List<Frame>,
        output: File,
        width: Int = 2048,
        height: Int = 1024,
        onStage: (String) -> Unit = {},
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Result {
        require(frames.size >= 2) { "Capture at least two overlapping photos first." }
        val colors = IntArray(width * height)
        val weights = FloatArray(width * height)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }

        onProgress(0, frames.size)
        frames.forEachIndexed { frameIndex, frame ->
            require(frame.file.exists() && frame.file.length() > 0) { "A captured photo is missing." }
            BitmapFactory.decodeFile(frame.file.absolutePath, options)
            var sampleSize = 1
            while (options.outWidth / sampleSize > 512 || options.outHeight / sampleSize > 512) sampleSize *= 2
            var source = BitmapFactory.decodeFile(frame.file.absolutePath, BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }) ?: error("A captured photo could not be decoded.")
            source = applyExifRotation(frame.file, source)

            val hfov = frame.horizontalFov.coerceIn(25f, 130f)
            val vfov = Math.toDegrees(2.0 * atan(
                tan(Math.toRadians(hfov.toDouble() / 2.0)) * source.height / source.width
            )).toFloat().coerceIn(18f, 100f)
            val tanHalfHorizontal = tan(Math.toRadians(hfov.toDouble() / 2.0))
            val tanHalfVertical = tan(Math.toRadians(vfov.toDouble() / 2.0))
            val altitudeByRow = FloatArray(source.height) { sy ->
                val verticalUnit = 1.0 - 2.0 * (sy + 0.5) / source.height
                frame.altitude + Math.toDegrees(atan(verticalUnit * tanHalfVertical)).toFloat()
            }
            val bearingOffsetByColumn = FloatArray(source.width) { sx ->
                val horizontalUnit = 2.0 * (sx + 0.5) / source.width - 1.0
                Math.toDegrees(atan(horizontalUnit * tanHalfHorizontal)).toFloat()
            }
            val framePixels = IntArray(source.width * source.height)
            source.getPixels(framePixels, 0, source.width, 0, 0, source.width, source.height)
            for (sy in 0 until source.height) {
                val altitude = altitudeByRow[sy]
                if (altitude !in MIN_ALTITUDE..MAX_ALTITUDE) continue
                val py = (MAX_ALTITUDE - altitude) / (MAX_ALTITUDE - MIN_ALTITUDE) * (height - 1)
                val y0 = py.toInt().coerceIn(0, height - 1)
                val y1 = (y0 + 1).coerceAtMost(height - 1)
                val fy = (py - y0).coerceIn(0f, 1f)
                for (sx in 0 until source.width) {
                    val bearing = ((frame.bearing + bearingOffsetByColumn[sx] + 360.0) % 360.0).toFloat()
                    val color = framePixels[sy * source.width + sx]
                    val px = bearing / 360f * width
                    val x0 = px.toInt() % width
                    val x1 = (x0 + 1) % width
                    val fx = px - px.toInt()
                    // Bilinear splatting keeps adjacent camera pixels connected despite
                    // subpixel IMU angles and avoids the scanline holes from point sampling.
                    blend(colors, weights, y0 * width + x0, color, (1f - fx) * (1f - fy))
                    blend(colors, weights, y0 * width + x1, color, fx * (1f - fy))
                    blend(colors, weights, y1 * width + x0, color, (1f - fx) * fy)
                    blend(colors, weights, y1 * width + x1, color, fx * fy)
                }
            }
            source.recycle()
            onProgress(frameIndex + 1, frames.size)
        }

        // Bridge short horizontal holes left by raster rounding or small compass jumps. A
        // complete slow sweep has overlapping views; interpolating at most one photo step
        // keeps those overlaps visually connected while leaving genuinely missed arcs visible.
        onStage("Connecting photo coverage gaps…")
        val filled = colors.copyOf()
        val maxFillGap = (width * 0.065f).roundToInt()
        for (y in 0 until height) {
            var x = 0
            while (x < width) {
                val start = x
                while (x < width && weights[y * width + x] == 0f) x++
                val gapLength = x - start
                if (gapLength == 0) {
                    x++
                    continue
                }
                if (gapLength <= maxFillGap && start > 0 && x < width) {
                    val left = colors[y * width + start - 1]
                    val right = colors[y * width + x]
                    for (offset in 0 until gapLength) {
                        val fraction = (offset + 1f) / (gapLength + 1f)
                        filled[y * width + start + offset] = mix(left, right, fraction)
                    }
                }
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(filled, 0, width, 0, 0, width, height)
        output.parentFile?.mkdirs()
        onStage("Saving the stitched panorama…")
        FileOutputStream(output).use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)) { "The panorama could not be written." }
        }
        return Result(bitmap, output)
    }

    private fun applyExifRotation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching { ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun mix(a: Int, b: Int, fraction: Float) = android.graphics.Color.rgb(
        (android.graphics.Color.red(a) + (android.graphics.Color.red(b) - android.graphics.Color.red(a)) * fraction).roundToInt().coerceIn(0, 255),
        (android.graphics.Color.green(a) + (android.graphics.Color.green(b) - android.graphics.Color.green(a)) * fraction).roundToInt().coerceIn(0, 255),
        (android.graphics.Color.blue(a) + (android.graphics.Color.blue(b) - android.graphics.Color.blue(a)) * fraction).roundToInt().coerceIn(0, 255)
    )

    private fun blend(colors: IntArray, weights: FloatArray, index: Int, color: Int, weight: Float) {
        if (weight <= 0f) return
        val oldWeight = weights[index]
        val total = oldWeight + weight
        val old = colors[index]
        colors[index] = android.graphics.Color.rgb(
            ((android.graphics.Color.red(old) * oldWeight + android.graphics.Color.red(color) * weight) / total).roundToInt(),
            ((android.graphics.Color.green(old) * oldWeight + android.graphics.Color.green(color) * weight) / total).roundToInt(),
            ((android.graphics.Color.blue(old) * oldWeight + android.graphics.Color.blue(color) * weight) / total).roundToInt()
        )
        weights[index] = total
    }
}
