package com.ede.astrodroid.horizon

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

data class HorizonPoint(val azimuth: Float, val altitude: Float)

data class HorizonProfile(
    val id: String,
    val name: String,
    val points: List<HorizonPoint>,
    /** Positive values rotate the obstruction clockwise/eastward in azimuth. */
    val azimuthOffset: Float = 0f,
    /** Positive values raise the entire obstruction line. */
    val altitudeOffset: Float = 0f
) {
    fun altitudeAt(azimuth: Float): Float {
        if (points.isEmpty()) return 0f
        val sorted = points.sortedBy { it.azimuth }
        val az = (((azimuth - azimuthOffset) % 360f) + 360f) % 360f
        val before = sorted.lastOrNull { it.azimuth <= az } ?: sorted.last().copy(azimuth = sorted.last().azimuth - 360f)
        val after = sorted.firstOrNull { it.azimuth >= az } ?: sorted.first().copy(azimuth = sorted.first().azimuth + 360f)
        if (abs(after.azimuth - before.azimuth) < 0.0001f) return (before.altitude + altitudeOffset).coerceIn(-10f, 90f)
        val fraction = (az - before.azimuth) / (after.azimuth - before.azimuth)
        return (before.altitude + fraction * (after.altitude - before.altitude) + altitudeOffset).coerceIn(-10f, 90f)
    }

    fun adjustedPoints(): List<HorizonPoint> = points.map { point ->
        HorizonPoint(
            ((point.azimuth + azimuthOffset) % 360f + 360f) % 360f,
            (point.altitude + altitudeOffset).coerceIn(-10f, 90f)
        )
    }.sortedBy { it.azimuth }

    fun exportText(): String = buildString {
        appendLine("# AstroDroid horizon profile: $name")
        appendLine("# Azimuth (degrees from true north, eastward)  Altitude (degrees above level horizon)")
        adjustedPoints().forEach { appendLine(String.format(Locale.US, "%.2f %.2f", it.azimuth, it.altitude)) }
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("azimuthOffset", azimuthOffset).put("altitudeOffset", altitudeOffset).put(
        "points", JSONArray().also { array ->
            points.sortedBy { it.azimuth }.forEach { array.put(JSONArray().put(it.azimuth).put(it.altitude)) }
        }
    )

    companion object {
        fun parseText(text: String, name: String, id: String): HorizonProfile {
            val points = text.lineSequence().mapNotNull { raw ->
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) return@mapNotNull null
                val values = line.split(Regex("[,;\\s]+"))
                require(values.size >= 2) { "Each row needs azimuth and altitude." }
                val azimuth = values[0].toFloatOrNull() ?: error("Invalid azimuth: ${values[0]}")
                val altitude = values[1].toFloatOrNull() ?: error("Invalid altitude: ${values[1]}")
                require(azimuth in 0f..360f && altitude in -10f..90f) { "Azimuth must be 0–360° and altitude −10–90°." }
                HorizonPoint(if (azimuth == 360f) 0f else azimuth, altitude)
            }.toList().sortedBy { it.azimuth }
            require(points.size >= 2) { "A profile needs at least two horizon points." }
            require(points.zipWithNext().none { (a, b) -> abs(a.azimuth - b.azimuth) < 0.01f }) { "Azimuths must be unique." }
            return HorizonProfile(id, name, points)
        }

        fun fromJson(json: JSONObject) = HorizonProfile(
            json.getString("id"), json.getString("name"),
            json.getJSONArray("points").let { array ->
                (0 until array.length()).map { i ->
                    val pair = array.getJSONArray(i)
                    HorizonPoint(pair.getDouble(0).toFloat(), pair.getDouble(1).toFloat())
                }
            },
            json.optDouble("azimuthOffset", 0.0).toFloat(),
            json.optDouble("altitudeOffset", 0.0).toFloat()
        )

        fun flat(id: String = "default", name: String = "Level horizon") =
            HorizonProfile(id, name, listOf(HorizonPoint(0f, 0f), HorizonPoint(180f, 0f)))
    }
}
