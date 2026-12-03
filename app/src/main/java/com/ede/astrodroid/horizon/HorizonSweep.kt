package com.ede.astrodroid.horizon

import java.util.ArrayDeque
import java.util.TreeMap
import kotlin.math.floor

/** Robustly combines repeated pointing measurements into fixed azimuth sectors. */
class HorizonSweep(
    private val sectorDegrees: Int = 5,
    private val samplesPerSector: Int = 7
) {
    private val measurements = TreeMap<Int, ArrayDeque<Float>>()
    val sectorCount: Int get() = 360 / sectorDegrees
    val coveredSectors: Int get() = measurements.size

    fun clear() = measurements.clear()

    fun add(azimuth: Float, altitude: Float) {
        val normalizedAzimuth = ((azimuth % 360f) + 360f) % 360f
        val sector = (floor(normalizedAzimuth / sectorDegrees + 0.5f).toInt() % sectorCount)
        val samples = measurements.getOrPut(sector) { ArrayDeque() }
        samples.addLast(altitude.coerceIn(-10f, 90f))
        while (samples.size > samplesPerSector) samples.removeFirst()
    }

    /** A newly saved photo is an explicit correction for this bearing; replace its prior altitude. */
    fun replace(azimuth: Float, altitude: Float) {
        val normalizedAzimuth = ((azimuth % 360f) + 360f) % 360f
        val sector = (floor(normalizedAzimuth / sectorDegrees + 0.5f).toInt() % sectorCount)
        measurements[sector] = ArrayDeque<Float>().apply { addLast(altitude.coerceIn(-10f, 90f)) }
    }

    fun points(): List<HorizonPoint> = measurements.map { (sector, readings) ->
        val sorted = readings.sorted()
        val middle = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[middle]
        else (sorted[middle - 1] + sorted[middle]) / 2f
        HorizonPoint((sector * sectorDegrees).toFloat(), median)
    }
}
