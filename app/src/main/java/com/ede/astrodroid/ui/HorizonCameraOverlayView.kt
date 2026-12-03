package com.ede.astrodroid.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.ede.astrodroid.horizon.HorizonPoint
import com.ede.astrodroid.horizon.HorizonPanoramaStitcher
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.roundToInt
import kotlin.math.tan

data class PhotoFootprint(val bearing: Float, val fieldOfView: Float, val altitude: Float)

/** Live horizon aim line, saved-photo coverage, and recorded altitude trace. */
class HorizonCameraOverlayView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val horizonLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt(); strokeWidth = 3f * density }
    private val reticle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2f * density }
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101820.toInt() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x667B8996; strokeWidth = 1f * density }
    private val saved = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB020.toInt(); strokeWidth = 6f * density; strokeCap = Paint.Cap.ROUND }
    private val latest = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF176.toInt(); strokeWidth = 10f * density; strokeCap = Paint.Cap.ROUND }
    private val recordedGuide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF4FE3.toInt()
        strokeWidth = 5f * density
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f * density, 8f * density), 0f)
    }
    private val recordedMarker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF4FE3.toInt()
        strokeWidth = 3f * density
        style = Paint.Style.STROKE
    }
    private val recoveryBackground = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6101820.toInt() }
    private val photoBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFB020.toInt()
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
    }
    private val recoveryBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF3030.toInt(); strokeWidth = 3f * density; style = Paint.Style.STROKE }
    private val recoveryArrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF3030.toInt()
        textSize = 88f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setShadowLayer(5f * density, 0f, 0f, Color.BLACK)
    }
    private val recoveryLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 15f * resources.displayMetrics.scaledDensity
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val trace = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF63E6FF.toInt(); strokeWidth = 3f * density; style = Paint.Style.STROKE }
    private val liveMarker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2f * density }
    private val proofLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF48D9FF.toInt(); strokeWidth = 3f * density; style = Paint.Style.STROKE }
    private val proofBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * resources.displayMetrics.scaledDensity
        setShadowLayer(3f, 1f, 1f, Color.BLACK)
    }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    private val footprints = mutableListOf<PhotoFootprint>()
    private var recordedHorizon: List<HorizonPoint> = emptyList()
    private var referenceHorizon: List<HorizonPoint> = emptyList()
    private var currentBearing: Float? = null
    private var currentAltitude: Float? = null
    private var currentVerticalFov = 45f
    private var currentHorizontalFov = 65f
    private var currentRoll = 0f
    private var proofMode = false
    private var panorama: Bitmap? = null
    private var panoramaPixels: IntArray? = null
    private val proofWidth = 360
    private val proofHeight = 480
    private val proofPixels = IntArray(proofWidth * proofHeight)
    private val proofBitmap = Bitmap.createBitmap(proofWidth, proofHeight, Bitmap.Config.ARGB_8888)
    private var recoveryDirection = 0
    private var photoUpdated = false

    /** Re-recording the same bearing replaces its previous photo footprint. */
    fun addFootprint(footprint: PhotoFootprint): Boolean {
        val index = footprints.indexOfFirst {
            abs(signedDelta(it.bearing, footprint.bearing)) <= footprint.fieldOfView * 0.40f
        }
        photoUpdated = index >= 0
        if (photoUpdated) footprints[index] = footprint else footprints += footprint
        invalidate()
        return photoUpdated
    }

    fun setCurrentPointing(bearing: Float, altitude: Float, verticalFov: Float, horizontalFov: Float = currentHorizontalFov, roll: Float = 0f) {
        currentBearing = bearing
        currentAltitude = altitude
        currentVerticalFov = verticalFov.coerceIn(20f, 150f)
        currentHorizontalFov = horizontalFov.coerceIn(20f, 150f)
        currentRoll = roll
        invalidate()
    }
    fun setRecoveryDirection(direction: Int) { recoveryDirection = direction.coerceIn(-1, 1); invalidate() }
    fun setRecordedHorizon(points: List<HorizonPoint>) { recordedHorizon = points; invalidate() }
    fun setReferenceHorizon(points: List<HorizonPoint>) { referenceHorizon = points; invalidate() }
    fun setProofMode(enabled: Boolean) { proofMode = enabled; invalidate() }
    fun setPanorama(bitmap: Bitmap?) {
        if (panorama !== bitmap) panorama?.recycle()
        panorama = bitmap
        panoramaPixels = bitmap?.let { source -> IntArray(source.width * source.height).also { source.getPixels(it, 0, source.width, 0, 0, source.width, source.height) } }
        invalidate()
    }
    fun clear() {
        footprints.clear()
        recordedHorizon = emptyList()
        currentBearing = null
        currentAltitude = null
        photoUpdated = false
        invalidate()
    }

    fun coverageSectors(sectorDegrees: Int = 5): Int {
        val coveredBins = BooleanArray(360 / sectorDegrees)
        for (footprint in footprints) {
            val count = (footprint.fieldOfView / (2f * sectorDegrees)).toInt().coerceAtLeast(1)
            for (offset in -count..count) {
                if (abs(offset * sectorDegrees) > footprint.fieldOfView / 2f + sectorDegrees / 2f) continue
                val az = ((footprint.bearing + offset * sectorDegrees + 360f) % 360f)
                coveredBins[(az / sectorDegrees).toInt().coerceIn(0, coveredBins.lastIndex)] = true
            }
        }
        return coveredBins.count { it }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (proofMode) {
            drawPanoramaProof(canvas)
            return
        }
        val margin = 20f * density
        val centerX = width / 2f
        val centerY = height / 2f

        drawReferenceHorizonOverlay(canvas, centerX, centerY)

        // The cyan line and white cross mark the user's pointing target.
        canvas.drawLine(margin, centerY, width - margin, centerY, horizonLine)
        canvas.drawLine(centerX - 18f * density, centerY, centerX + 18f * density, centerY, reticle)
        canvas.drawLine(centerX, centerY - 18f * density, centerX, centerY + 18f * density, reticle)

        val guide = "KEEP CROSS ON HORIZON"
        val guideWidth = text.measureText(guide)
        canvas.drawRoundRect(margin, 16f * density, margin + guideWidth + 20f * density, 44f * density, 8f * density, 8f * density, panel)
        canvas.drawText(guide, margin + 10f * density, 35f * density, text)

        if (footprints.isNotEmpty()) {
            val savedText = if (photoUpdated) "PHOTO UPDATED" else "${footprints.size} PHOTO${if (footprints.size == 1) "" else "S"} SAVED"
            val savedWidth = badgeText.measureText(savedText)
            val right = width - margin
            val badge = RectF(right - savedWidth - 22f * density, 16f * density, right, 46f * density)
            canvas.drawRoundRect(badge, 8f * density, 8f * density, recoveryBackground)
            canvas.drawRoundRect(badge, 8f * density, 8f * density, photoBadgeBorder)
            canvas.drawText(savedText, right - savedWidth - 11f * density, 36f * density, badgeText)
        }

        drawRecordedHorizon(canvas, margin)
        drawRecoveryGuidance(canvas, centerX, centerY)
    }

    private fun drawPanoramaProof(canvas: Canvas) {
        val image = panorama
        val pixels = panoramaPixels
        val bearing = currentBearing
        val cameraAltitude = currentAltitude
        if (image == null || pixels == null || bearing == null || cameraAltitude == null || referenceHorizon.isEmpty()) {
            canvas.drawColor(0xCC111827.toInt())
            canvas.drawText("Saved panorama or horizon unavailable", 20f * density, height / 2f, text)
            return
        }
        val tanHorizontal = tan(Math.toRadians((currentHorizontalFov / 2f).toDouble())).toFloat()
        val tanVertical = tan(Math.toRadians((currentVerticalFov / 2f).toDouble())).toFloat()
        val sortedHorizon = referenceHorizon.sortedBy { it.azimuth }
        val horizonByX = FloatArray(proofWidth)
        val sourceXByX = IntArray(proofWidth)
        for (x in 0 until proofWidth) {
            val normalizedX = 2f * (x + 0.5f) / proofWidth - 1f
            val worldBearing = normalizeBearing(bearing + Math.toDegrees(atan(normalizedX * tanHorizontal).toDouble()).toFloat())
            horizonByX[x] = interpolateAltitude(sortedHorizon, worldBearing)
            sourceXByX[x] = (worldBearing / 360f * image.width).toInt().coerceIn(0, image.width - 1)
        }
        for (y in 0 until proofHeight) {
            val normalizedY = 1f - 2f * (y + 0.5f) / proofHeight
            val worldAltitude = cameraAltitude + Math.toDegrees(atan(normalizedY * tanVertical).toDouble()).toFloat()
            val sourceY = ((HorizonPanoramaStitcher.MAX_ALTITUDE - worldAltitude) /
                (HorizonPanoramaStitcher.MAX_ALTITUDE - HorizonPanoramaStitcher.MIN_ALTITUDE) * image.height).toInt()
            for (x in 0 until proofWidth) {
                if (worldAltitude > horizonByX[x] || worldAltitude !in HorizonPanoramaStitcher.MIN_ALTITUDE..HorizonPanoramaStitcher.MAX_ALTITUDE || sourceY !in 0 until image.height) {
                    proofPixels[y * proofWidth + x] = Color.TRANSPARENT
                } else {
                    proofPixels[y * proofWidth + x] = (0x88 shl 24) or (pixels[sourceY * image.width + sourceXByX[x]] and 0x00FFFFFF)
                }
            }
        }
        proofBitmap.setPixels(proofPixels, 0, proofWidth, 0, 0, proofWidth, proofHeight)
        canvas.drawBitmap(proofBitmap, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), proofBitmapPaint)

        val horizonPath = android.graphics.Path()
        val steps = 180
        for (step in 0..steps) {
            val normalizedX = step.toFloat() / steps * 2f - 1f
            val worldBearing = normalizeBearing(bearing + Math.toDegrees(atan(normalizedX * tanHorizontal).toDouble()).toFloat())
            val horizonAltitude = interpolateAltitude(sortedHorizon, worldBearing)
            val altitudeDelta = Math.toRadians((horizonAltitude - cameraAltitude).toDouble())
            val y = height / 2f - tan(altitudeDelta).toFloat() / tanVertical.coerceAtLeast(0.01f) * height / 2f
            val x = step.toFloat() / steps * width
            if (step == 0) horizonPath.moveTo(x, y) else horizonPath.lineTo(x, y)
        }
        canvas.drawPath(horizonPath, proofLine)

        val label = "PANORAMA · BLUE LINE = HORIZON"
        canvas.drawRoundRect(12f * density, 12f * density, text.measureText(label) + 30f * density, 42f * density, 8f * density, 8f * density, panel)
        canvas.drawText(label, 22f * density, 32f * density, badgeText)
        val instruction = if (abs(cameraAltitude) <= 5f && abs(currentRoll) <= 5f) "CAMERA LEVEL · TURN AROUND"
            else "LEVEL CAMERA · PITCH ${cameraAltitude.roundToInt()}° · ROLL ${currentRoll.roundToInt()}°"
        canvas.drawRoundRect(12f * density, height - 46f * density, width - 12f * density, height - 12f * density, 8f * density, 8f * density, panel)
        canvas.drawText(instruction, 22f * density, height - 23f * density, badgeText)
    }

    private fun interpolateAltitude(points: List<HorizonPoint>, bearing: Float): Float {
        val afterIndex = points.indexOfFirst { it.azimuth >= bearing }.let { if (it < 0) 0 else it }
        val after = points[afterIndex]
        val before = points[(afterIndex - 1 + points.size) % points.size]
        val start = before.azimuth
        val end = if (afterIndex == 0) after.azimuth + 360f else after.azimuth
        val value = if (afterIndex == 0 && bearing < start) bearing + 360f else bearing
        val fraction = ((value - start) / (end - start).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        return before.altitude + (after.altitude - before.altitude) * fraction
    }

    private fun normalizeBearing(value: Float) = ((value % 360f) + 360f) % 360f

    private fun drawReferenceHorizonOverlay(canvas: Canvas, centerX: Float, centerY: Float) {
        val y = horizonScreenY(referenceHorizon, centerY) ?: return
        if (y < -height || y > 2 * height) return
        canvas.drawLine(0f, y, width.toFloat(), y, recordedGuide)
        canvas.drawCircle(centerX, y, 15f * density, recordedMarker)
        val label = "SAVED HORIZON · COMPARE WITH SKYLINE"
        val labelWidth = text.measureText(label)
        val rect = RectF(8f * density, y - 26f * density, labelWidth + 24f * density, y - 4f * density)
        canvas.drawRoundRect(rect, 5f * density, 5f * density, recoveryBackground)
        canvas.drawText(label, 16f * density, y - 10f * density, text)
    }

    private fun horizonScreenY(horizon: List<HorizonPoint>, centerY: Float): Float? {
        val bearing = currentBearing ?: return null
        val altitude = currentAltitude ?: return null
        if (horizon.isEmpty()) return null
        val points = horizon.sortedBy { it.azimuth }
        val afterIndex = points.indexOfFirst { it.azimuth >= bearing }.let { if (it < 0) 0 else it }
        val after = points[afterIndex]
        val before = points[(afterIndex - 1 + points.size) % points.size]
        val beforeBearing = before.azimuth
        val afterBearing = if (afterIndex == 0) after.azimuth + 360f else after.azimuth
        val adjustedBearing = if (afterIndex == 0 && bearing < beforeBearing) bearing + 360f else bearing
        val span = (afterBearing - beforeBearing).takeIf { it > 0f } ?: 360f
        if (points.size > 1 && span > 30f) return null
        val fraction = ((adjustedBearing - beforeBearing) / span).coerceIn(0f, 1f)
        val horizonAltitude = before.altitude + (after.altitude - before.altitude) * fraction
        val scale = tan(Math.toRadians((currentVerticalFov / 2f).toDouble())).toFloat().coerceAtLeast(0.01f)
        val altitudeDelta = (horizonAltitude - altitude).coerceIn(-85f, 85f)
        return centerY - tan(Math.toRadians(altitudeDelta.toDouble())).toFloat() / scale * centerY
    }

    private fun drawRecoveryGuidance(canvas: Canvas, centerX: Float, centerY: Float) {
        if (recoveryDirection == 0) return
        val arrow = if (recoveryDirection < 0) "←" else "→"
        val panel = RectF(centerX - 78f * density, centerY - 74f * density, centerX + 78f * density, centerY + 76f * density)
        canvas.drawRoundRect(panel, 16f * density, 16f * density, recoveryBackground)
        canvas.drawRoundRect(panel, 16f * density, 16f * density, recoveryBorder)
        canvas.drawText(arrow, centerX, centerY + 6f * density, recoveryArrow)
        canvas.drawText("TURN BACK", centerX, centerY + 57f * density, recoveryLabel)
    }

    private fun drawRecordedHorizon(canvas: Canvas, margin: Float) {
        val left = margin
        val right = width - margin
        val bottom = height - 10f * density
        val top = bottom - 94f * density
        val label = if (footprints.isEmpty()) "RECORDED HORIZON · NO PHOTO YET"
            else "RECORDED HORIZON · ${coverageSectors()}/72 SECTORS"
        canvas.drawText(label, left + 4f * density, top - 8f * density, badgeText)
        canvas.drawRoundRect(left, top, right, bottom, 10f * density, 10f * density, panel)

        val plotTop = top + 8f * density
        val plotBottom = bottom - 19f * density
        fun yFor(altitude: Float) = plotBottom - ((altitude.coerceIn(-10f, 90f) + 10f) / 100f) * (plotBottom - plotTop)
        val zeroY = yFor(0f)
        canvas.drawLine(left + 8f * density, zeroY, right - 8f * density, zeroY, grid)
        canvas.drawText("0°", left + 4f * density, zeroY - 3f * density, text)
        canvas.drawText("-10°", left + 4f * density, plotBottom - 2f * density, text)

        // Each amber segment shows a saved photo footprint at its measured altitude.
        footprints.forEachIndexed { index, footprint ->
            drawFootprint(canvas, left + 26f * density, right - 8f * density, yFor(footprint.altitude), footprint,
                if (index == footprints.lastIndex) latest else saved)
        }

        if (recordedHorizon.isNotEmpty()) {
            val plotLeft = left + 26f * density
            val plotRight = right - 8f * density
            val sorted = recordedHorizon.sortedBy { it.azimuth }
            var previous: HorizonPoint? = null
            sorted.forEach { point ->
                val x = plotLeft + point.azimuth / 360f * (plotRight - plotLeft)
                val y = yFor(point.altitude)
                val before = previous
                if (before != null && point.azimuth - before.azimuth <= 10f) {
                    val prevX = plotLeft + before.azimuth / 360f * (plotRight - plotLeft)
                    canvas.drawLine(prevX, yFor(before.altitude), x, y, trace)
                }
                canvas.drawCircle(x, y, 2.5f * density, trace)
                previous = point
            }
        } else {
            canvas.drawText("Start capture to record the skyline", left + 30f * density, plotTop + 20f * density, text)
        }

        currentBearing?.let { bearing ->
            val plotLeft = left + 26f * density
            val plotRight = right - 8f * density
            val x = plotLeft + bearing / 360f * (plotRight - plotLeft)
            canvas.drawLine(x, plotTop, x, plotBottom, liveMarker)
        }
        canvas.drawText("BEARING 0° → 360°", left + 26f * density, bottom - 4f * density, text)
    }

    private fun drawFootprint(canvas: Canvas, left: Float, right: Float, y: Float, footprint: PhotoFootprint, paint: Paint) {
        val span = (right - left) / 360f
        val start = footprint.bearing - footprint.fieldOfView / 2f
        val end = footprint.bearing + footprint.fieldOfView / 2f
        if (start < 0f) {
            canvas.drawLine(left, y, left + (end / 360f) * (right - left), y, paint)
            canvas.drawLine(right + start * span, y, right, y, paint)
        } else if (end > 360f) {
            canvas.drawLine(left + (start / 360f) * (right - left), y, right, y, paint)
            canvas.drawLine(left, y, left + (end - 360f) * span, y, paint)
        } else {
            canvas.drawLine(left + (start / 360f) * (right - left), y, left + (end / 360f) * (right - left), y, paint)
        }
    }

    private fun signedDelta(from: Float, to: Float) = ((to - from + 540f) % 360f) - 180f
}
