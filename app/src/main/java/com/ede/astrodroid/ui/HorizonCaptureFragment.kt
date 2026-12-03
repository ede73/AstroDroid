package com.ede.astrodroid.ui

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.camera2.CameraCharacteristics
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.ede.astrodroid.MainActivity
import com.ede.astrodroid.databinding.FragmentHorizonCaptureBinding
import com.ede.astrodroid.horizon.HorizonPoint
import com.ede.astrodroid.horizon.HorizonPanoramaStitcher
import com.ede.astrodroid.horizon.HorizonSweep
import com.ede.astrodroid.sensors.NewSensorListener
import java.io.File
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

class HorizonCaptureFragment : Fragment() {
    private var _binding: FragmentHorizonCaptureBinding? = null
    private val binding get() = _binding!!
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var stitchExecutor: ExecutorService
    private lateinit var sensors: NewSensorListener
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private val sweep = HorizonSweep()
    private var capturing = false
    private var captureStarted = false
    private var capturePending = false
    private var fov = 65f
    private var captureStep = 22f
    private var proofMode = false
    private var heading = Float.NaN
    private var pointingAltitude = 0f
    private var magneticDeclination = 0f
    private var filteredEast = Float.NaN
    private var filteredNorth = Float.NaN
    private var filteredUp = Float.NaN
    private var speedWindowBearing = Float.NaN
    private var speedWindowTimeMs = 0L
    private var speedDegreesPerSecond = 0f
    private var recoveryTarget: Float? = null
    private var lastCaptureBearing: Float? = null
    private var photoCount = 0
    private var photoSequence = 0
    private val capturedFrames = mutableListOf<HorizonPanoramaStitcher.Frame>()
    private var lastStatusUpdateMs = 0L
    private lateinit var sessionDirectory: File

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else showStatus("Camera permission is needed for the live finder.")
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = FragmentHorizonCaptureBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        cameraExecutor = Executors.newSingleThreadExecutor()
        stitchExecutor = Executors.newSingleThreadExecutor()
        proofMode = arguments?.getBoolean("proof_mode") == true
        if (proofMode) {
            binding.startCapture.visibility = View.GONE
            binding.finishCapture.visibility = View.GONE
            binding.captureStatus.text = "Hold the camera level and turn around. The panorama follows your direction; its blue line marks the saved horizon."
            binding.coverageStatus.text = "PANORAMA PROOF MODE · CAMERA LEVEL · TURN AROUND"
            binding.cameraOverlay.setProofMode(true)
            val host = activity as? MainActivity
            host?.horizonPanoramaPath?.let(::loadProofPanorama)
            host?.horizonProfiles?.active()?.adjustedPoints()?.let(binding.cameraOverlay::setReferenceHorizon)
        }
        val location = (activity as? MainActivity)?.currentObserverLocation() ?: (37.405 to -122.108)
        magneticDeclination = GeomagneticField(
            location.first.toFloat(), location.second.toFloat(), 0f, System.currentTimeMillis()
        ).declination
        sensors = NewSensorListener(requireContext()) { matrix, _, _, phoneRoll -> onOrientation(matrix, phoneRoll) }
        (activity as? MainActivity)?.horizonProfiles?.active()?.adjustedPoints()?.let(binding.cameraOverlay::setReferenceHorizon)
        binding.startCapture.setOnClickListener { toggleCapture() }
        binding.finishCapture.setOnClickListener { finishCapture() }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(requireContext())
        future.addListener({
            if (_binding == null) return@addListener
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.cameraPreview.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(binding.cameraPreview.display.rotation)
                    .build()
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                cameraProvider = provider
                imageCapture = capture
                fov = calculateHorizontalFov(camera!!.cameraInfo)
                captureStep = (fov * 0.42f).coerceIn(12f, 28f)
                showStatus(String.format(Locale.US, "Live finder ready · camera field of view about %.0f°. Put the crosshair on the skyline.", fov))
                updateCoverageStatus()
            } catch (error: Exception) {
                showStatus(error.message ?: "Could not start the camera.")
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun calculateHorizontalFov(cameraInfo: androidx.camera.core.CameraInfo): Float = runCatching {
        val info = Camera2CameraInfo.from(cameraInfo)
        val physicalSize: SizeF? = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val focalLengths = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val orientation = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val size = physicalSize ?: return@runCatching 65f
        val focalLength = focalLengths?.minOrNull() ?: return@runCatching 65f
        val horizontalSensorSize = if (orientation % 180 == 90) size.height else size.width
        Math.toDegrees(2.0 * kotlin.math.atan(horizontalSensorSize.toDouble() / (2.0 * focalLength.toDouble()))).toFloat()
            .coerceIn(35f, 120f)
    }.getOrDefault(65f)

    private fun onOrientation(matrix: FloatArray, phoneRoll: Float) {
        if (_binding == null) return
        // The rear camera looks away from the screen, along device -Z. The rotation
        // matrix maps device coordinates into east/north/up world coordinates.
        val east = -matrix[2]
        val north = -matrix[5]
        val up = -matrix[8]
        if (filteredEast.isNaN()) {
            filteredEast = east
            filteredNorth = north
            filteredUp = up
        } else {
            val smoothing = 0.30f
            filteredEast += (east - filteredEast) * smoothing
            filteredNorth += (north - filteredNorth) * smoothing
            filteredUp += (up - filteredUp) * smoothing
        }
        val magnitude = sqrt(filteredEast * filteredEast + filteredNorth * filteredNorth + filteredUp * filteredUp)
        if (magnitude < 0.001f) return
        var magneticBearing = Math.toDegrees(atan2(filteredEast.toDouble(), northAxis().toDouble())).toFloat()
        if (magneticBearing < 0f) magneticBearing += 360f
        heading = (magneticBearing + magneticDeclination + 360f) % 360f
        pointingAltitude = Math.toDegrees(asin((filteredUp / magnitude).coerceIn(-1f, 1f).toDouble())).toFloat()
        val now = SystemClock.elapsedRealtime()
        var delta = 0f
        if (speedWindowBearing.isNaN()) {
            speedWindowBearing = heading
            speedWindowTimeMs = now
        } else if (now - speedWindowTimeMs >= 160L) {
            delta = signedBearingDelta(speedWindowBearing, heading)
            val seconds = ((now - speedWindowTimeMs).coerceAtLeast(1L)) / 1000f
            val instantSpeed = if (kotlin.math.abs(delta) < 0.5f) 0f else kotlin.math.abs(delta) / seconds
            speedDegreesPerSecond = speedDegreesPerSecond * 0.62f + instantSpeed * 0.38f
            speedWindowBearing = heading
            speedWindowTimeMs = now
        }

        binding.cameraOverlay.setCurrentPointing(heading, pointingAltitude, verticalFieldOfView(), fov, phoneRoll)

        if (capturing) {
            updateMotionPrompt(delta)
            if (speedDegreesPerSecond <= 38f && recoveryTarget == null) sweep.add(heading, pointingAltitude)
            if (recoveryTarget == null && !capturePending && lastCaptureBearing?.let { kotlin.math.abs(signedBearingDelta(it, heading)) >= captureStep } == true && speedDegreesPerSecond <= 38f) {
                takePhoto(heading, pointingAltitude)
            }
            if (now - lastStatusUpdateMs >= 150L) {
                lastStatusUpdateMs = now
                binding.cameraOverlay.setRecordedHorizon(sweep.points())
                updateCoverageStatus()
            }
        } else if (now - lastStatusUpdateMs >= 300L) {
            lastStatusUpdateMs = now
            binding.coverageStatus.text = String.format(Locale.US, "Bearing %.0f° · pointing altitude %+.1f°", heading, pointingAltitude)
        }
    }

    private fun northAxis() = filteredNorth

    private fun updateMotionPrompt(delta: Float) {
        if (speedDegreesPerSecond > 38f) {
            if (recoveryTarget == null) {
                val sweepDirection = if (delta >= 0f) 1f else -1f
                val lastBearing = lastCaptureBearing ?: heading
                recoveryTarget = (lastBearing + sweepDirection * captureStep + 360f) % 360f
            }
            val turnBack = recoveryArrowFor(recoveryTarget!!)
            binding.cameraOverlay.setRecoveryDirection(turnBack)
            showStatus("Too fast. Follow the red arrow back to the missed photo position, then continue slowly.")
            return
        }
        val target = recoveryTarget ?: run {
            binding.cameraOverlay.setRecoveryDirection(0)
            showStatus(if (photoCount == 0) "Keep the cross on the skyline and turn slowly."
                else "Photo $photoCount saved · amber frames show coverage. Keep the cross on the skyline.")
            return
        }
        val tolerance = (captureStep * 0.35f).coerceAtLeast(3f)
        if (kotlin.math.abs(signedBearingDelta(heading, target)) <= tolerance) {
            recoveryTarget = null
            binding.cameraOverlay.setRecoveryDirection(0)
            showStatus("Gap revisited. Continue slowly; missed sectors will be photographed.")
        } else {
            val turnBack = recoveryArrowFor(target)
            binding.cameraOverlay.setRecoveryDirection(turnBack)
            showStatus("Follow the red arrow to the missed photo position.")
        }
    }

    private fun recoveryArrowFor(target: Float): Int =
        if (signedBearingDelta(heading, target) < 0f) -1 else 1

    private fun verticalFieldOfView(): Float {
        val previewWidth = binding.cameraPreview.width.coerceAtLeast(1).toFloat()
        val previewHeight = binding.cameraPreview.height.coerceAtLeast(1).toFloat()
        return Math.toDegrees(2.0 * kotlin.math.atan(
            kotlin.math.tan(Math.toRadians(fov.toDouble() / 2.0)) * previewHeight / previewWidth
        )).toFloat().coerceIn(18f, 120f)
    }

    private fun toggleCapture() {
        if (imageCapture == null || heading.isNaN()) {
            toast("Wait for the camera and compass to become ready.")
            return
        }
        if (!capturing) {
            capturing = true
            if (!captureStarted) {
                sweep.clear()
                binding.cameraOverlay.clear()
                photoCount = 0
                photoSequence = 0
                capturedFrames.clear()
                capturePending = false
                recoveryTarget = null
                binding.cameraOverlay.setRecoveryDirection(0)
                lastCaptureBearing = null
                speedDegreesPerSecond = 0f
                speedWindowBearing = heading
                speedWindowTimeMs = SystemClock.elapsedRealtime()
                sessionDirectory = File(requireContext().cacheDir, "horizon-capture-${System.currentTimeMillis()}").apply { mkdirs() }
                captureStarted = true
                binding.startCapture.text = "Pause capture"
                showStatus("Capture started. Keep the cross on the skyline; amber marks show saved bearings.")
                takePhoto(heading, pointingAltitude)
            } else {
                binding.startCapture.text = "Pause capture"
                showStatus("Capture resumed. Amber marks show the existing photo coverage.")
            }
        } else {
            capturing = false
            binding.startCapture.text = "Resume capture"
            binding.cameraOverlay.setRecoveryDirection(0)
            showStatus("Capture paused. Amber marks show photographed bearings; use Stitch & review or resume.")
        }
        updateCoverageStatus()
    }

    private fun takePhoto(bearing: Float, altitude: Float) {
        val imageCapture = imageCapture ?: return
        if (capturePending) return
        capturePending = true
        lastCaptureBearing = bearing
        photoSequence += 1
        val file = File(sessionDirectory, "horizon-%03d.jpg".format(photoSequence))
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        imageCapture.takePicture(options, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                activity?.runOnUiThread {
                    if (_binding != null) {
                        capturePending = false
                        val frame = HorizonPanoramaStitcher.Frame(file, bearing, altitude, fov)
                        val replaceIndex = capturedFrames.indexOfFirst {
                            kotlin.math.abs(signedBearingDelta(it.bearing, bearing)) <= captureStep * 0.40f
                        }
                        val replaced = replaceIndex >= 0
                        if (replaced) {
                            capturedFrames[replaceIndex].file.delete()
                            capturedFrames[replaceIndex] = frame
                        } else {
                            capturedFrames += frame
                        }
                        photoCount = capturedFrames.size
                        sweep.replace(bearing, altitude)
                        val footprintReplaced = binding.cameraOverlay.addFootprint(PhotoFootprint(bearing, fov, altitude))
                        binding.cameraOverlay.setRecordedHorizon(sweep.points())
                        showStatus(if (replaced || footprintReplaced) "Photo updated at this bearing · the new horizon reading replaced the old one."
                            else "Photo $photoCount saved · amber marks show its bearing. Keep the cross on the horizon.")
                        binding.coverageStatus.text = String.format(Locale.US, "%d photos · %d/72 sectors · bearing %.0f° · altitude %+.1f° · %.0f°/s", photoCount, binding.cameraOverlay.coverageSectors(), heading, altitude, speedDegreesPerSecond)
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                activity?.runOnUiThread {
                    if (_binding != null) {
                        capturePending = false
                        lastCaptureBearing = capturedFrames.lastOrNull()?.bearing
                        showStatus("Photo failed: ${exception.message ?: "camera error"}")
                    }
                }
            }
        })
    }

    private fun updateCoverageStatus() {
        if (_binding == null) return
        binding.coverageStatus.text = String.format(Locale.US, "%d photos · %d/72 sectors · bearing %.0f° · altitude %+.1f° · %.0f°/s", photoCount, binding.cameraOverlay.coverageSectors(), heading, pointingAltitude, speedDegreesPerSecond)
    }

    private fun finishCapture() {
        capturing = false
        if (capturePending) {
            toast("Wait for the current photo to finish saving, then use the horizon.")
            return
        }
        val points = sweep.points()
        if (points.size < 2) {
            toast("Capture at least two different bearings first.")
            return
        }
        if (capturedFrames.size < 2) {
            toast("Take at least two photos before stitching the panorama.")
            return
        }
        captureStarted = false
        binding.finishCapture.isEnabled = false
        binding.startCapture.isEnabled = false
        val frames = capturedFrames.toList()
        val output = File(sessionDirectory, "stitched-horizon-panorama.jpg")
        showStatus("Stitching photo 0 of ${frames.size}…")
        stitchExecutor.execute {
            val stitched = runCatching {
                HorizonPanoramaStitcher.stitch(frames, output, onStage = { message ->
                    activity?.runOnUiThread { if (_binding != null) showStatus(message) }
                }, onProgress = { completed, total ->
                    activity?.runOnUiThread {
                        if (_binding != null) showStatus("Stitching photo $completed of $total…")
                    }
                })
            }
            activity?.runOnUiThread {
                if (_binding == null) return@runOnUiThread
                stitched.onSuccess { result ->
                    result.bitmap.recycle()
                    val covered = binding.cameraOverlay.coverageSectors()
                    (activity as? MainActivity)?.apply {
                        horizonCaptureDraft = points
                        horizonPanoramaPath = result.file.absolutePath
                        horizonCapturePhotoCount = frames.size
                        horizonCaptureCoveredSectors = covered
                        getSharedPreferences("horizon-review", android.content.Context.MODE_PRIVATE)
                            .edit().putString("panorama_path", result.file.absolutePath).apply()
                    }
                    if (covered < 60) toast("Stitched panorama is ready. Captured $covered/72 photo sectors; inspect gaps and correct the overlay.")
                    findNavController().popBackStack()
                }.onFailure { error ->
                    binding.finishCapture.isEnabled = true
                    binding.startCapture.isEnabled = true
                    captureStarted = true
                    showStatus("Could not stitch the panorama: ${error.message ?: "photo processing failed"}. Resume or retake the sweep.")
                }
            }
        }
    }

    private fun signedBearingDelta(from: Float, to: Float): Float = ((to - from + 540f) % 360f) - 180f

    private fun showStatus(message: String) { if (_binding != null) binding.captureStatus.text = message }
    private fun toast(message: String) = Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()

    private fun loadProofPanorama(path: String) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 1024 || bounds.outHeight / sampleSize > 512) sampleSize *= 2
        android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?.let(binding.cameraOverlay::setPanorama)
    }

    override fun onDestroyView() {
        if (::sensors.isInitialized) sensors.stop(requireContext())
        cameraProvider?.unbindAll()
        _binding?.cameraOverlay?.clear()
        _binding?.cameraOverlay?.setPanorama(null)
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
        if (::stitchExecutor.isInitialized) stitchExecutor.shutdown()
        super.onDestroyView()
        _binding = null
    }
}
