package com.ede.astrodroid.location

/** Location used to keep the sky populated before a device location is available. */
object ObserverLocation {
    const val FALLBACK_NAME = "Mountain View"
    const val FALLBACK_LATITUDE = 37.405
    const val FALLBACK_LONGITUDE = -122.108
    const val STALE_AFTER_MS = 15 * 60 * 1000L
}
