package com.ede.astrodroid

import com.ede.astrodroid.location.Latitude
import com.ede.astrodroid.location.Longitude
import com.ede.astrodroid.objects.AstronomicalObject
import com.ede.astrodroid.objects.DataModel
import java.io.File

/** Builds the model from the bundled catalog; Gradle runs unit tests from the module directory. */
fun testDataModel(): DataModel = DataModel(File("src/main/assets/sky_catalog.json").readText())

/** Looks up a catalog object by display name (DataModel keys topocentric maps by catalog id). */
fun DataModel.requireObjectByName(
    name: String,
    latitude: Latitude,
    longitude: Longitude,
): AstronomicalObject = getTopocentricObjects(latitude, longitude).values
    .firstOrNull { it.astroObject.name == name }
    ?.astroObject
    ?: error("Catalog object not found: $name")
