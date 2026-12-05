package com.ede.astrodroid

import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.findNavController
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import com.ede.astrodroid.databinding.ActivityMainBinding
import com.ede.astrodroid.location.LocationRequestor
import com.ede.astrodroid.horizon.HorizonProfile
import com.ede.astrodroid.horizon.HorizonProfiles
import com.ede.astrodroid.location.ObserverLocation


class MainActivity : AppCompatActivity() {

    private companion object {
        const val USAGE_GUIDE_PREFERENCES = "usage_guide"
        const val FIRST_RUN_GUIDE_SHOWN = "first_run_guide_shown"
        const val PRIVACY_POLICY_URL = "https://github.com/ede73/AstroDroid/blob/main/docs/play-store/privacy-policy.md"
    }

    private lateinit var appBarConfiguration: AppBarConfiguration
    private lateinit var binding: ActivityMainBinding
    private val location: LocationRequestor = LocationRequestor()
    val horizonProfiles by lazy { HorizonProfiles(applicationContext) }
    var horizonCaptureDraft: List<com.ede.astrodroid.horizon.HorizonPoint>? = null
    var horizonPanoramaPath: String? = null
    var horizonCapturePhotoCount: Int = 0
    var horizonCaptureCoveredSectors: Int = 0

    fun activeHorizonProfile(): HorizonProfile = horizonProfiles.active()

    fun currentObserverLocation(): Pair<Double, Double>? = location.currentLocation?.let {
        it.latitude to it.longitude
    }

    fun observerLocationStatus(): String {
        val observer = location.currentLocation
        if (observer == null) {
            val fineGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val reason = if (fineGranted || coarseGranted) {
                "Waiting for a location fix. Turn on location and move outdoors."
            } else {
                "Allow location access to show your sky."
            }
            return "Using ${ObserverLocation.FALLBACK_NAME} fallback · $reason"
        }

        val ageMs = (System.currentTimeMillis() - observer.time).coerceAtLeast(0L)
        if (ageMs >= ObserverLocation.STALE_AFTER_MS) {
            return "Using stale location from ${formatLocationAge(ageMs)} · turn on location for an updated sky."
        }
        return "Observer location updated ${formatLocationAge(ageMs)} ago"
    }

    private fun formatLocationAge(ageMs: Long): String = when {
        ageMs < 60_000L -> "less than a minute"
        ageMs < 3_600_000L -> "${ageMs / 60_000L} min"
        else -> "${ageMs / 3_600_000L} hr"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val panoramaPreferences = getSharedPreferences("horizon-review", MODE_PRIVATE)
        horizonPanoramaPath = panoramaPreferences.getString("panorama_path", null)?.takeIf { java.io.File(it).exists() }
            ?: cacheDir.listFiles().orEmpty().asSequence()
                .filter { it.isDirectory }
                .map { java.io.File(it, "stitched-horizon-panorama.jpg") }
                .filter { it.isFile && it.length() > 0L }
                .maxByOrNull { it.lastModified() }
                ?.absolutePath
        horizonPanoramaPath?.let { panoramaPreferences.edit().putString("panorama_path", it).apply() }

        setSupportActionBar(binding.toolbar)

        val navController = findNavController(R.id.nav_host_fragment_content_main)
        appBarConfiguration = AppBarConfiguration(navController.graph)
        setupActionBarWithNavController(navController, appBarConfiguration)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.fab.visibility = if (destination.id == R.id.FirstFragment) View.VISIBLE else View.GONE
            invalidateOptionsMenu()
        }

        binding.fab.setOnClickListener {
            findNavController(R.id.nav_host_fragment_content_main).navigate(R.id.action_FirstFragment_to_HorizonEditorFragment)
        }

        showFirstRunGuideOrRequestLocation()
    }

    override fun onDestroy() {
        location.stop()
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Inflate the menu; this adds items to the action bar if it is present.
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val mainOpen = findNavController(R.id.nav_host_fragment_content_main).currentDestination?.id == R.id.FirstFragment
        menu.findItem(R.id.action_horizon)?.isVisible = mainOpen
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        // Handle action bar item clicks here. The action bar will
        // automatically handle clicks on the Home/Up button, so long
        // as you specify a parent activity in AndroidManifest.xml.
        return when (item.itemId) {
            R.id.action_settings -> {
                AlertDialog.Builder(this)
                    .setTitle(R.string.catalog_credits_title)
                    .setMessage(R.string.catalog_credits)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                true
            }
            R.id.action_privacy_policy -> {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
                true
            }
            R.id.action_usage_guide -> {
                showUsageGuide()
                true
            }
            R.id.action_horizon -> {
                findNavController(R.id.nav_host_fragment_content_main).navigate(R.id.action_FirstFragment_to_HorizonEditorFragment)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showFirstRunGuideOrRequestLocation() {
        val preferences = getSharedPreferences(USAGE_GUIDE_PREFERENCES, MODE_PRIVATE)
        if (preferences.getBoolean(FIRST_RUN_GUIDE_SHOWN, false)) {
            location.getLocation(this)
            return
        }

        showUsageGuide {
            preferences.edit().putBoolean(FIRST_RUN_GUIDE_SHOWN, true).apply()
            location.getLocation(this)
        }
    }

    private fun showUsageGuide(onDismiss: (() -> Unit)? = null) {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.usage_guide_title)
            .setMessage(R.string.usage_guide_message)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        onDismiss?.let { callback -> dialog.setOnDismissListener { callback() } }
        dialog.show()
    }

    override fun onSupportNavigateUp(): Boolean {
        val navController = findNavController(R.id.nav_host_fragment_content_main)
        return navController.navigateUp(appBarConfiguration)
                || super.onSupportNavigateUp()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LocationRequestor.locationPermissionCode) {
            return
        }
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            location.getLocation(this)
            Toast.makeText(this, "Permission Granted", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Permission Denied", Toast.LENGTH_SHORT).show()
        }
    }
}
