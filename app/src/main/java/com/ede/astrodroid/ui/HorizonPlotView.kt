package com.ede.astrodroid.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.ede.astrodroid.horizon.HorizonPoint
import kotlin.math.roundToInt

class HorizonPlotView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66888888; strokeWidth = 1f }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF40A9FF.toInt(); strokeWidth = 4f; style = Paint.Style.STROKE }
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFB74D.toInt(); style = Paint.Style.FILL }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFCCCCCC.toInt(); textSize = 11f * resources.displayMetrics.scaledDensity }
    private var points: List<HorizonPoint> = emptyList()

    fun setPoints(value: List<HorizonPoint>) { points = value.sortedBy { it.azimuth }; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft + 42f; val right = width - paddingRight - 8f
        val top = paddingTop + 12f; val bottom = height - paddingBottom - 24f
        if (right <= left || bottom <= top) return
        for (alt in -10..80 step 10) {
            val y = bottom - (alt + 10) / 90f * (bottom - top)
            canvas.drawLine(left, y, right, y, grid)
            canvas.drawText("${alt}°", 2f, y + 4f, label)
        }
        val azimuths = listOf(0, 90, 180, 270, 360)
        azimuths.forEach { az ->
            val x = left + az / 360f * (right - left)
            canvas.drawLine(x, top, x, bottom, grid)
            canvas.drawText(listOf("N", "E", "S", "W", "N")[azimuths.indexOf(az)], x - 4f, height - 4f, label)
        }
        if (points.isEmpty()) return
        val extended = listOf(points.last().copy(azimuth = points.last().azimuth - 360)) + points +
            listOf(points.first().copy(azimuth = points.first().azimuth + 360))
        val path = android.graphics.Path()
        extended.forEachIndexed { index, point ->
            val x = left + ((point.azimuth + 360f) % 360f) / 360f * (right - left)
            val y = bottom - (point.altitude + 10f).coerceIn(0f, 90f) / 90f * (bottom - top)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            if (point.azimuth in 0f..360f) canvas.drawCircle(x, y, 3f, dots)
        }
        canvas.drawPath(path, curve)
    }
}
