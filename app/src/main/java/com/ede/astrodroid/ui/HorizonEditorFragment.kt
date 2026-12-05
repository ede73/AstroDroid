package com.ede.astrodroid.ui

import android.net.Uri
import android.hardware.GeomagneticField
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.core.os.bundleOf
import androidx.navigation.fragment.findNavController
import com.ede.astrodroid.MainActivity
import com.ede.astrodroid.R
import com.ede.astrodroid.databinding.FragmentHorizonEditorBinding
import com.ede.astrodroid.horizon.HorizonPoint
import com.ede.astrodroid.horizon.HorizonProfile
import com.ede.astrodroid.horizon.HorizonProfiles
import com.ede.astrodroid.horizon.HorizonSweep
import com.ede.astrodroid.sensors.NewSensorListener
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

class HorizonEditorFragment : Fragment() {
    private var _binding: FragmentHorizonEditorBinding? = null
    private val binding get() = _binding!!
    private lateinit var profiles: HorizonProfiles
    private lateinit var sensor: NewSensorListener
    private var selected: HorizonProfile = HorizonProfile.flat()
    private var heading = 0f
    private var pointingAltitude = 0f
    private var roll = 0f
    private var sweeping = false
    private val sweep = HorizonSweep()
    private var filteredEast = Float.NaN
    private var filteredNorth = Float.NaN
    private var filteredUp = Float.NaN
    private var lastSweepUiUpdateMs = 0L
    private var magneticDeclination = 0f
    private var pendingExport: HorizonProfile? = null

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importProfile(uri)
    }
    private val panoramaFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) estimateFromPanorama(uri)
    }
    private val exportText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) pendingExport?.let { profile -> write(uri) { it.write(profile.exportText().toByteArray(Charsets.UTF_8)) } }
    }
    private val exportZip = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) pendingExport?.let { profile -> write(uri) { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("landscape.ini"))
                zip.write(stellariumIni(profile).toByteArray(Charsets.UTF_8)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("horizon.txt"))
                zip.write(profile.exportText().toByteArray(Charsets.UTF_8)); zip.closeEntry()
                zip.putNextEntry(ZipEntry("README.txt"))
                zip.write("Install this ZIP in Stellarium through Sky and viewing options > Landscapes > Add/Install landscape. The horizon is a plain azimuth/altitude list, also compatible with Cartes du Ciel.\n".toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
        } }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentHorizonEditorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        profiles = (activity as MainActivity).horizonProfiles
        refreshProfiles(profiles.active())
        (activity as? MainActivity)?.horizonPanoramaPath?.let(::loadPanoramaPreview)
        binding.panoramaPreview.setOnHorizonPointChanged { adjustedPoints ->
            selected = selected.copy(points = adjustedPoints, azimuthOffset = 0f, altitudeOffset = 0f)
            binding.azimuthAdjustment.progress = 300
            binding.altitudeAdjustment.progress = 150
            binding.pointsText.setText(formatPoints(adjustedPoints))
            refreshPlot()
        }
        binding.pointsText.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshPlot()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        binding.profileSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val profile = profiles.all().getOrNull(position) ?: return
                if (profile.id != selected.id) {
                    selected = profile
                    profiles.setActive(profile.id)
                    showProfile(profile)
                }
            }
        }
        binding.azimuthAdjustment.setOnSeekBarChangeListener(adjustmentListener {
            selected = selected.copy(azimuthOffset = it)
            refreshPlot()
        })
        binding.altitudeAdjustment.setOnSeekBarChangeListener(adjustmentListener {
            selected = selected.copy(altitudeOffset = it)
            refreshPlot()
        })
        binding.addCurrentPoint.setOnClickListener { addPoint(heading, phoneAltitude()) }
        binding.cameraSweep.setOnClickListener {
            findNavController().navigate(R.id.action_HorizonEditorFragment_to_HorizonCaptureFragment)
        }
        binding.verifyPanorama.setOnClickListener {
            val panoramaPath = (activity as? MainActivity)?.horizonPanoramaPath
            if (panoramaPath == null || !java.io.File(panoramaPath).exists()) {
                toast("Stitch a panorama first, then verify it here.")
            } else {
                runCatching { saveProfile(showToast = false) }
                    .onSuccess { findNavController().navigate(R.id.action_HorizonEditorFragment_to_HorizonCaptureFragment, bundleOf("proof_mode" to true)) }
                    .onFailure { toast(it.message ?: "Check the horizon points.") }
            }
        }
        binding.toggleSweep.setOnClickListener {
            if (!sweeping) {
                sweep.clear()
                lastSweepUiUpdateMs = 0L
                sweeping = true
                binding.toggleSweep.text = "Finish sweep"
                toast("Keep the phone's top edge on the skyline and turn slowly. Short shake is smoothed; each sector uses a median.")
            } else {
                sweeping = false
                binding.toggleSweep.text = "Start 360° sweep"
                val points = sweep.points()
                if (points.size >= 2) binding.pointsText.setText(formatPoints(points))
                val coverage = sweep.coveredSectors
                toast(if (coverage < 60) "Captured $coverage/72 bearings. Fill the gaps manually or sweep those directions again." else "Captured $coverage/72 bearings. Review the line and correct any gaps.")
            }
        }
        binding.newProfile.setOnClickListener { createProfile() }
        binding.saveProfile.setOnClickListener { runCatching { saveProfile() }.onFailure { toast(it.message ?: "Check the horizon points.") } }
        binding.importProfile.setOnClickListener { importFile.launch(arrayOf("text/plain", "text/*", "application/octet-stream")) }
        binding.estimateFromPanorama.setOnClickListener { panoramaFile.launch("image/*") }
        binding.exportProfile.setOnClickListener {
            runCatching { currentEditedProfile() }.onSuccess { profile ->
                pendingExport = profile
                exportText.launch("${slug(profile.name)}.txt")
            }.onFailure { toast(it.message ?: "Check the horizon points.") }
        }
        binding.exportStellarium.setOnClickListener {
            runCatching { currentEditedProfile() }.onSuccess { profile ->
                pendingExport = profile
                exportZip.launch("${slug(profile.name)}-stellarium.zip")
            }.onFailure { toast(it.message ?: "Check the horizon points.") }
        }
        val location = (activity as? MainActivity)?.currentObserverLocation() ?: (37.405 to -122.108)
        magneticDeclination = GeomagneticField(
            location.first.toFloat(), location.second.toFloat(), 0f, System.currentTimeMillis()
        ).declination
        sensor = NewSensorListener(requireContext()) { matrix, _, _, phoneRoll ->
            // Keep the editor, camera finder, and panorama on the same rear-camera axis.
            val east = -matrix[2]
            val north = -matrix[5]
            val up = -matrix[8]
            if (filteredEast.isNaN()) {
                filteredEast = east
                filteredNorth = north
                filteredUp = up
            } else {
                val smoothing = 0.35f
                filteredEast = filteredEast + (east - filteredEast) * smoothing
                filteredNorth = filteredNorth + (north - filteredNorth) * smoothing
                filteredUp = filteredUp + (up - filteredUp) * smoothing
            }
            val magnitude = sqrt(filteredEast * filteredEast + filteredNorth * filteredNorth + filteredUp * filteredUp)
            if (magnitude < 0.001f) return@NewSensorListener
            var magneticBearing = Math.toDegrees(atan2(filteredEast, filteredNorth).toDouble()).toFloat()
            if (magneticBearing < 0f) magneticBearing += 360f
            heading = (magneticBearing + magneticDeclination + 360f) % 360f
            pointingAltitude = Math.toDegrees(asin((filteredUp / magnitude).coerceIn(-1f, 1f).toDouble())).toFloat()
            roll = phoneRoll
            binding.captureReadout.text = if (sweeping) {
                sweep.add(heading, phoneAltitude())
                val now = SystemClock.elapsedRealtime()
                if (now - lastSweepUiUpdateMs >= 250L) {
                    lastSweepUiUpdateMs = now
                    binding.horizonPlot.setPoints(sweep.points())
                }
                String.format(Locale.US, "Sweep coverage %d/%d · bearing %.1f° · altitude %.1f°", sweep.coveredSectors, sweep.sectorCount, heading, phoneAltitude())
            } else {
                String.format(Locale.US, "True bearing %.1f° · skyline altitude %.1f° · roll %.1f°", heading, phoneAltitude(), roll)
            }
        }
        sensor.start(requireContext())
    }

    private fun phoneAltitude(): Float = pointingAltitude.coerceIn(-10f, 90f)

    private fun addPoint(azimuth: Float, altitude: Float) {
        val points = runCatching { parseEditorPoints().toMutableList() }.getOrDefault(mutableListOf())
        val normalized = ((azimuth % 360f) + 360f) % 360f
        points.removeAll { kotlin.math.abs(it.azimuth - normalized) < 2.5f }
        points.add(HorizonPoint(normalized, altitude.coerceIn(-10f, 90f)))
        binding.pointsText.setText(formatPoints(points))
    }

    private fun parseEditorPoints(): List<HorizonPoint> = HorizonProfile.parseText(
        binding.pointsText.text.toString(), binding.profileName.text.toString(), selected.id
    ).points

    private fun currentEditedProfile() = selected.copy(
        name = binding.profileName.text.toString().trim().ifBlank { selected.name },
        points = parseEditorPoints(),
        azimuthOffset = (binding.azimuthAdjustment.progress - 300) / 10f,
        altitudeOffset = (binding.altitudeAdjustment.progress - 150) / 10f
    )

    private fun refreshPlot() {
        if (_binding == null) return
        val adjusted = runCatching { currentEditedProfile().adjustedPoints() }.getOrDefault(emptyList())
        binding.horizonPlot.setPoints(adjusted)
        binding.panoramaPreview.setHorizon(adjusted)
    }

    private fun refreshProfiles(active: HorizonProfile) {
        val all = profiles.all()
        binding.profileSpinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, all.map { it.name })
        selected = active
        binding.profileSpinner.setSelection(all.indexOfFirst { it.id == active.id }.coerceAtLeast(0))
        showProfile(active)
    }

    private fun showProfile(profile: HorizonProfile) {
        selected = profile
        binding.profileName.setText(profile.name)
        binding.pointsText.setText(formatPoints(profile.points))
        binding.azimuthAdjustment.progress = (profile.azimuthOffset.coerceIn(-30f, 30f) * 10f + 300f).roundToInt()
        binding.altitudeAdjustment.progress = (profile.altitudeOffset.coerceIn(-15f, 15f) * 10f + 150f).roundToInt()
        updateAdjustmentLabels()
        refreshPlot()
    }

    private fun saveProfile(showToast: Boolean = true) {
        selected = currentEditedProfile()
        profiles.save(selected)
        profiles.setActive(selected.id)
        refreshProfiles(selected)
        if (showToast) toast("${selected.name} saved and active.")
    }

    private fun createProfile() {
        val input = android.widget.EditText(requireContext()).apply { hint = "Profile name"; setSingleLine() }
        AlertDialog.Builder(requireContext()).setTitle("New horizon profile").setView(input)
            .setPositiveButton("Create") { _, _ ->
                val profile = profiles.add(input.text.toString(), runCatching { parseEditorPoints() }.getOrDefault(profiles.active().points))
                    .copy(azimuthOffset = selected.azimuthOffset, altitudeOffset = selected.altitudeOffset)
                profiles.save(profile)
                profiles.setActive(profile.id)
                refreshProfiles(profile)
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun importProfile(uri: Uri) {
        try {
            val content = requireContext().contentResolver.openInputStream(uri)?.use { input -> BufferedReader(InputStreamReader(input)).readText() }
                ?: error("Could not read the selected file.")
            val filename = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Imported horizon"
            val profile = HorizonProfile.parseText(content, filename.replace('_', ' '), java.util.UUID.randomUUID().toString())
            profiles.save(profile); profiles.setActive(profile.id); refreshProfiles(profile)
            toast("Imported ${profile.name}.")
        } catch (error: Exception) { toast(error.message ?: "Could not import horizon file.") }
    }

    private fun estimateFromPanorama(uri: Uri) {
        try {
            val resolver = requireContext().contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            require(bounds.outWidth >= 72 && bounds.outHeight >= 36) { "The selected image could not be read." }
            require(kotlin.math.abs(bounds.outWidth.toFloat() / bounds.outHeight - 2f) < 0.18f) {
                "Choose a full 2:1 equirectangular panorama for a 360° estimate."
            }
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > 720 || bounds.outHeight / sampleSize > 360) sampleSize *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: error("The selected image could not be decoded.")
            val width = bitmap.width
            val height = bitmap.height
            val firstBearing = binding.panoramaStartAzimuth.text.toString().toFloatOrNull() ?: 0f
            val points = (0 until 72).map { bin ->
                val x = ((bin + 0.5f) / 72f * width).toInt().coerceIn(0, width - 1)
                var bestY = height / 2
                var bestContrast = Float.NEGATIVE_INFINITY
                val low = (height * 0.16f).toInt().coerceAtLeast(4)
                val high = (height * 0.70f).toInt().coerceAtMost(height - 5)
                for (y in low..high) {
                    val above = luminance(bitmap.getPixel(x, y - 3))
                    val below = luminance(bitmap.getPixel(x, y + 3))
                    val contrast = above - below
                    if (contrast > bestContrast) { bestContrast = contrast; bestY = y }
                }
                val azimuth = (firstBearing + (bin + 0.5f) * 5f) % 360f
                val altitude = (90f - bestY.toFloat() / (height - 1).coerceAtLeast(1) * 180f).coerceIn(-10f, 90f)
                HorizonPoint(azimuth, altitude)
            }.sortedBy { it.azimuth }
            binding.pointsText.setText(formatPoints(points))
            binding.panoramaPreview.setPanorama(bitmap)
            refreshPlot()
            toast("Rough photo estimate loaded. Correct any false edges in the preview or point list.")
        } catch (error: Exception) { toast(error.message ?: "Could not estimate a horizon from this photo.") }
    }

    private fun luminance(color: Int): Float =
        (android.graphics.Color.red(color) * 0.2126f + android.graphics.Color.green(color) * 0.7152f + android.graphics.Color.blue(color) * 0.0722f) / 255f

    private fun adjustmentListener(onChange: (Float) -> Unit) = object : android.widget.SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
            val value = if (seekBar?.id == R.id.azimuth_adjustment) (progress - 300) / 10f else (progress - 150) / 10f
            onChange(value)
            updateAdjustmentLabels()
        }
        override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
    }

    private fun updateAdjustmentLabels() {
        if (_binding == null) return
        binding.azimuthAdjustmentLabel.text = String.format(Locale.US, "Rotate horizon clockwise: %+.1f°", (binding.azimuthAdjustment.progress - 300) / 10f)
        binding.altitudeAdjustmentLabel.text = String.format(Locale.US, "Raise/lower horizon: %+.1f°", (binding.altitudeAdjustment.progress - 150) / 10f)
    }

    private fun write(uri: Uri, block: (java.io.OutputStream) -> Unit) {
        runCatching { requireContext().contentResolver.openOutputStream(uri)?.use(block) ?: error("Could not create file.") }
            .onSuccess { toast("Export saved.") }.onFailure { toast(it.message ?: "Export failed.") }
    }

    private fun stellariumIni(profile: HorizonProfile): String = """[landscape]
name = ${profile.name.replace("\n", " ").replace("\r", " ")}
type = polygonal
author = AstroDroid
description = Local obstruction horizon exported from AstroDroid
polygonal_horizon_list = horizon.txt
polygonal_horizon_list_mode = azDeg_altDeg
polygonal_angle_rotatez = 0
ground_color = 0.12,0.12,0.16
""".trimIndent() + "\n"

    private fun formatPoints(points: List<HorizonPoint>) = points.sortedBy { it.azimuth }.joinToString("\n") {
        String.format(Locale.US, "%.2f  %.2f", it.azimuth, it.altitude)
    }

    private fun slug(value: String) = value.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "horizon" }
    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()

    override fun onDestroyView() {
        if (::sensor.isInitialized) sensor.stop(requireContext())
        _binding?.panoramaPreview?.setPanorama(null)
        super.onDestroyView(); _binding = null
    }

    private fun loadPanoramaPreview(path: String) {
        if (_binding == null) return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 1024 || bounds.outHeight / sampleSize > 512) sampleSize *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?.let(binding.panoramaPreview::setPanorama)
    }

    override fun onResume() {
        super.onResume()
        val host = activity as? MainActivity ?: return
        val draft = host.horizonCaptureDraft ?: return
        if (_binding != null && draft.size >= 2) {
            binding.pointsText.setText(formatPoints(draft))
            refreshPlot()
            host.horizonPanoramaPath?.let(::loadPanoramaPreview)
            binding.captureReadout.text = "${host.horizonCapturePhotoCount} photos · ${host.horizonCaptureCoveredSectors}/72 bearings covered · partial sweeps are valid; blank directions stay open. Review the panorama and adjust the horizon, then save and use it."
        }
        host.horizonCaptureDraft = null
    }
}
