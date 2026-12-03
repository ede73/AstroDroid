package com.ede.astrodroid.objects

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.roundToInt

/** Persists the user's sky filters independently from fragment and activity recreation. */
class SkyDisplayOptionsStore(context: Context) {
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun load(): SkyDisplayOptions {
        val defaults = SkyDisplayOptions()
        return SkyDisplayOptions(
            showStars = readBoolean(KEY_SHOW_STARS, defaults.showStars),
            showPlanets = readBoolean(KEY_SHOW_PLANETS, defaults.showPlanets),
            showGalaxies = readBoolean(KEY_SHOW_GALAXIES, defaults.showGalaxies),
            showNames = readBoolean(KEY_SHOW_NAMES, defaults.showNames),
            magnitudeLimit = readMagnitudeLimit(defaults.magnitudeLimit)
        )
    }

    fun save(options: SkyDisplayOptions) {
        preferences.edit()
            .putBoolean(KEY_SHOW_STARS, options.showStars)
            .putBoolean(KEY_SHOW_PLANETS, options.showPlanets)
            .putBoolean(KEY_SHOW_GALAXIES, options.showGalaxies)
            .putBoolean(KEY_SHOW_NAMES, options.showNames)
            .putFloat(KEY_MAGNITUDE_LIMIT, sanitizeMagnitudeLimit(options.magnitudeLimit))
            .apply()
    }

    private fun readMagnitudeLimit(default: Float): Float {
        val stored = try {
            preferences.getFloat(KEY_MAGNITUDE_LIMIT, default)
        } catch (_: ClassCastException) {
            default
        }
        return sanitizeMagnitudeLimit(stored)
    }

    private fun readBoolean(key: String, default: Boolean): Boolean = try {
        preferences.getBoolean(key, default)
    } catch (_: ClassCastException) {
        default
    }

    private fun sanitizeMagnitudeLimit(value: Float): Float {
        if (!value.isFinite()) return SkyDisplayOptions().magnitudeLimit
        val clamped = value.coerceIn(MIN_MAGNITUDE_LIMIT, MAX_MAGNITUDE_LIMIT)
        return (clamped * 10f).roundToInt() / 10f
    }

    companion object {
        private const val PREFERENCES_NAME = "sky_display_options"
        private const val KEY_SHOW_STARS = "show_stars"
        private const val KEY_SHOW_PLANETS = "show_planets"
        private const val KEY_SHOW_GALAXIES = "show_galaxies"
        private const val KEY_SHOW_NAMES = "show_names"
        private const val KEY_MAGNITUDE_LIMIT = "magnitude_limit"
        private const val MIN_MAGNITUDE_LIMIT = -2f
        private const val MAX_MAGNITUDE_LIMIT = 10f
    }
}
