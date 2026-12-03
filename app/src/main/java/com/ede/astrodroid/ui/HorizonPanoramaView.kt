package com.ede.astrodroid.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.ede.astrodroid.horizon.HorizonPanoramaStitcher
import com.ede.astrodroid.horizon.HorizonPoint
import kotlin.math.abs

/** Horizontally pannable 360° panorama with a directly editable obstruction profile. */
class HorizonPanoramaView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private var panorama: Bitmap? = null
    private var points: List<HorizonPoint> = emptyList()
    private var panFraction = 0f
    private var gestureMode = GestureMode.NONE
    private var lastTouchX = 0f
    private var draggedPoint = -1
    private var onHorizonPointChanged: ((List<HorizonPoint>) -> Unit)? = null
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(73, 190, 255)
        strokeWidth = 4f * resources.displayMetrics.density
        style = Paint.Style.STROKE
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * resources.displayMetrics.scaledDensity
        setShadowLayer(3f, 1f, 1f, Color.BLACK)
    }

    fun setPanorama(bitmap: Bitmap?) {
        if (panorama !== bitmap) panorama?.recycle()
        panorama = bitmap
        invalidate()
    }

    fun setHorizon(points: List<HorizonPoint>) { this.points = points; invalidate() }
    fun setOnHorizonPointChanged(listener: (List<HorizonPoint>) -> Unit) { onHorizonPointChanged = listener }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = panorama
        if (image == null) {
            canvas.drawColor(Color.rgb(28, 38, 51))
            canvas.drawText("Stitched 360° skyline panorama appears here", 12f, height / 2f, textPaint)
            return
        }
        val offset = panFraction * width
        var left = -offset
        while (left > 0f) left -= width
        while (left < width) {
            canvas.drawBitmap(image, null, android.graphics.RectF(left, 0f, left + width, height.toFloat()), imagePaint)
            left += width
        }
        canvas.drawColor(0x20000000)
        drawHorizon(canvas, offset)
        canvas.drawText("N", 8f, 18f, textPaint)
        canvas.drawText("E", width * 0.25f, 18f, textPaint)
        canvas.drawText("S", width * 0.5f, 18f, textPaint)
        canvas.drawText("W", width * 0.75f, 18f, textPaint)
    }

    private fun drawHorizon(canvas: Canvas, offset: Float) {
        if (points.size < 2) return
        val sorted = points.sortedBy { it.azimuth }
        val path = Path()
        sorted.forEachIndexed { index, point ->
            val next = sorted[(index + 1) % sorted.size]
            val nextAz = if (index == sorted.lastIndex) next.azimuth + 360f else next.azimuth
            if (nextAz - point.azimuth > 30f) return@forEachIndexed
            val x1 = point.azimuth / 360f * width
            val x2 = nextAz / 360f * width
            val y1 = altitudeToY(point.altitude)
            val y2 = altitudeToY(next.altitude)
            path.moveTo(x1, y1)
            path.lineTo(x2, y2)
        }
        val save = canvas.save()
        canvas.translate(-offset, 0f)
        canvas.drawPath(path, linePaint)
        canvas.translate(width.toFloat(), 0f)
        canvas.drawPath(path, linePaint)
        canvas.translate(width.toFloat(), 0f)
        canvas.drawPath(path, linePaint)
        canvas.restoreToCount(save)
        points.forEach { point ->
            val x = point.azimuth / 360f * width - offset
            if (x in 0f..width.toFloat()) canvas.drawCircle(x, altitudeToY(point.altitude), 5f * resources.displayMetrics.density, markerPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastTouchX = event.x
                draggedPoint = pointNear(event.x, event.y)
                gestureMode = if (draggedPoint >= 0) GestureMode.EDIT else GestureMode.PAN
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gestureMode == GestureMode.PAN) {
                    if (width > 0) panFraction = normalize(panFraction - (event.x - lastTouchX) / width)
                    lastTouchX = event.x
                    invalidate()
                } else if (gestureMode == GestureMode.EDIT && draggedPoint >= 0) {
                    val changed = points.toMutableList()
                    val old = changed[draggedPoint]
                    changed[draggedPoint] = old.copy(altitude = yToAltitude(event.y))
                    points = changed
                    onHorizonPointChanged?.invoke(changed)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                gestureMode = GestureMode.NONE
                draggedPoint = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun pointNear(x: Float, y: Float): Int {
        if (points.isEmpty() || width == 0) return -1
        val bearing = normalize((x + panFraction * width) / width * 360f) * (360f / 360f)
        val nearest = points.indices.minByOrNull { index -> abs(signedDelta(points[index].azimuth, bearing)) } ?: return -1
        val point = points[nearest]
        val screenX = normalize(point.azimuth / 360f - panFraction) * width
        val dx = minOf(abs(screenX - x), width - abs(screenX - x))
        val dy = abs(altitudeToY(point.altitude) - y)
        return nearest.takeIf { dx <= 32f * resources.displayMetrics.density && dy <= 36f * resources.displayMetrics.density }
            ?: nearest.takeIf { abs(altitudeToY(interpolatedAltitude(bearing)) - y) <= 24f * resources.displayMetrics.density }
            ?: -1
    }

    private fun interpolatedAltitude(bearing: Float): Float {
        val sorted = points.sortedBy { it.azimuth }
        if (sorted.size < 2) return sorted.firstOrNull()?.altitude ?: 0f
        val afterIndex = sorted.indexOfFirst { it.azimuth >= bearing }.let { if (it < 0) 0 else it }
        val after = sorted[afterIndex]
        val before = sorted[(afterIndex - 1 + sorted.size) % sorted.size]
        val start = before.azimuth
        val end = if (afterIndex == 0) after.azimuth + 360f else after.azimuth
        val value = if (afterIndex == 0 && bearing < start) bearing + 360f else bearing
        val fraction = ((value - start) / (end - start).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        return before.altitude + fraction * (after.altitude - before.altitude)
    }

    private fun altitudeToY(altitude: Float) =
        ((HorizonPanoramaStitcher.MAX_ALTITUDE - altitude) /
            (HorizonPanoramaStitcher.MAX_ALTITUDE - HorizonPanoramaStitcher.MIN_ALTITUDE) * height).coerceIn(0f, height.toFloat())

    private fun yToAltitude(y: Float) = HorizonPanoramaStitcher.MAX_ALTITUDE -
        y.coerceIn(0f, height.toFloat()) / height.coerceAtLeast(1) *
        (HorizonPanoramaStitcher.MAX_ALTITUDE - HorizonPanoramaStitcher.MIN_ALTITUDE)

    private fun normalize(value: Float) = ((value % 1f) + 1f) % 1f
    private fun signedDelta(from: Float, to: Float) = ((to - from + 540f) % 360f) - 180f
    private enum class GestureMode { NONE, PAN, EDIT }
}
