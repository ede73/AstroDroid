package com.ede.astrodroid.horizon

import android.content.Context
import org.json.JSONArray
import java.util.UUID

class HorizonProfiles(context: Context) {
    private val prefs = context.getSharedPreferences("horizon_profiles", Context.MODE_PRIVATE)

    fun all(): List<HorizonProfile> = runCatching {
        val saved = JSONArray(prefs.getString("profiles", "[]"))
        (0 until saved.length()).map { HorizonProfile.fromJson(saved.getJSONObject(it)) }
    }.getOrDefault(emptyList()).ifEmpty { listOf(HorizonProfile.flat()) }

    fun active(): HorizonProfile {
        val profiles = all()
        return profiles.firstOrNull { it.id == prefs.getString("active", "default") } ?: profiles.first()
    }

    fun setActive(profileId: String) { prefs.edit().putString("active", profileId).apply() }

    fun save(profile: HorizonProfile) {
        val profiles = all().filterNot { it.id == profile.id } + profile
        persist(profiles)
    }

    fun add(name: String, points: List<HorizonPoint>): HorizonProfile = HorizonProfile(
        UUID.randomUUID().toString(), name.ifBlank { "My horizon" }, points.sortedBy { it.azimuth }
    ).also { save(it) }

    private fun persist(profiles: List<HorizonProfile>) {
        val array = JSONArray()
        profiles.forEach { array.put(it.toJson()) }
        prefs.edit().putString("profiles", array.toString()).apply()
    }
}
