package com.ede.astrodroid.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import android.hardware.GeomagneticField
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.core.os.bundleOf
import androidx.navigation.fragment.findNavController
import com.ede.astrodroid.MainActivity
import com.ede.astrodroid.R
import com.ede.astrodroid.databinding.FragmentAstroBinding
import com.ede.astrodroid.location.ObserverLocation
import com.ede.astrodroid.objects.SkyDisplayOptions
import com.ede.astrodroid.objects.SkyDisplayOptionsStore
import com.ede.astrodroid.sensors.NewSensorListener
import com.ede.astrodroid.threedee.renderer.AstronomicalObjectRenderer


/**
 * A simple [Fragment] subclass as the default destination in the navigation.
 *  C:\users\ede\appdata\local\android\sdk\platform-tools\adb.exe connect 192.168.1.51:37635
 */
class AstroFragment : Fragment() {

    private companion object {
        const val ORIENTATION_STATS_INTERVAL_MS = 100L
        const val ORIENTATION_RENDER_THRESHOLD = 0.0015f
    }

    private var _binding: FragmentAstroBinding? = null
    private val binding get() = _binding!!
    private lateinit var sensors: NewSensorListener
    private lateinit var skyRenderer: AstronomicalObjectRenderer
    @Volatile private var verticalFieldOfView = 90f
    @Volatile private var displayOptions = SkyDisplayOptions()
    private lateinit var displayOptionsStore: SkyDisplayOptionsStore
    @Volatile private var deviceToWorld = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f
    )
    private var lastStatsUpdateMs = 0L
    private val framePendingOrRendering = AtomicBoolean(false)
    private val statusHandler = Handler(Looper.getMainLooper())
    private var orientationStatus = "Checking orientation sensors…"
    private val statusRefresh = object : Runnable {
        override fun run() {
            updateStatus()
            statusHandler.postDelayed(this, 10_000L)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAstroBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        displayOptionsStore = SkyDisplayOptionsStore(requireContext())
        displayOptions = displayOptionsStore.load()

        binding.glStarView.setEGLContextClientVersion(3) // TODO: 3?

        //        binding.buttonFirst.setOnClickListener {
        //            findNavController().navigate(R.id.action_FirstFragment_to_SecondFragment)
        //        }

        // Set the Renderer for drawing on the GLSurfaceView
        val labelOverlay = binding.skyLabelOverlay
        skyRenderer = AstronomicalObjectRenderer(
            context = requireContext().applicationContext,
            getDeviceToWorld = { deviceToWorld },
            getObserverLocation = { (activity as? MainActivity)?.currentObserverLocation() },
            getVerticalFieldOfView = { verticalFieldOfView },
            getDisplayOptions = { displayOptions },
            getHorizonProfile = { (activity as? MainActivity)?.activeHorizonProfile() ?: com.ede.astrodroid.horizon.HorizonProfile.flat() },
            onLabelsChanged = { labels -> labelOverlay.setSkyLabels(labels) },
            onObjectSelected = { selection ->
                // Runs on the GL thread; the fragment may have been detached or already navigated away.
                activity?.runOnUiThread {
                    if (_binding == null || !isAdded) return@runOnUiThread
                    if (findNavController().currentDestination?.id != R.id.FirstFragment) return@runOnUiThread
                    if (selection == null) {
                        Toast.makeText(requireContext(), "No visible object here. Try tapping a bright point or zooming in.", Toast.LENGTH_SHORT).show()
                    } else {
                        findNavController().navigate(
                            R.id.action_FirstFragment_to_SecondFragment,
                            bundleOf(
                                "name" to selection.name,
                                "kind" to selection.kind,
                                "identifiers" to selection.identifiers,
                                "magnitude" to selection.magnitude,
                                "altitude" to selection.altitude,
                                "azimuth" to selection.azimuth,
                                "rightAscension" to selection.rightAscension,
                                "declination" to selection.declination,
                            )
                        )
                    }
                }
            },
            onFrameRendered = { orientation -> onFrameRendered(orientation) }
        )
        binding.glStarView.setRenderer(skyRenderer)
        binding.glStarView.renderMode = android.opengl.GLSurfaceView.RENDERMODE_WHEN_DIRTY
        sensors = NewSensorListener(
            requireContext(),
            onStatusChanged = { status ->
                orientationStatus = status
                activity?.runOnUiThread { updateStatus() }
            }
        ) { matrix, azimuth, pitch, roll ->
            val corrected = rotateMagneticNorthToTrueNorth(matrix)
            deviceToWorld = corrected
            val now = SystemClock.elapsedRealtime()
            if (now - lastStatsUpdateMs >= ORIENTATION_STATS_INTERVAL_MS) {
                lastStatsUpdateMs = now
                updateOrientation(azimuth, pitch, roll)
            }
            requestLatestFrame()
        }
        requestLatestFrame()

        installDisplayControls()
        installSkyGestures()
        updateViewAngle()
        updateStatus()
        statusHandler.post(statusRefresh)
    }

    private fun installDisplayControls() {
        binding.checkStars.setOnCheckedChangeListener { _, checked ->
            updateDisplayOptions(displayOptions.copy(showStars = checked))
        }
        binding.checkPlanets.setOnCheckedChangeListener { _, checked ->
            updateDisplayOptions(displayOptions.copy(showPlanets = checked))
        }
        binding.checkGalaxies.setOnCheckedChangeListener { _, checked ->
            updateDisplayOptions(displayOptions.copy(showGalaxies = checked))
        }
        binding.checkNames.setOnCheckedChangeListener { _, checked ->
            updateDisplayOptions(displayOptions.copy(showNames = checked))
            if (!checked) binding.skyLabelOverlay.setSkyLabels(emptyList())
        }
        binding.seekMagnitude.max = 120
        binding.seekMagnitude.progress = ((displayOptions.magnitudeLimit + 2f) * 10f)
            .toInt().coerceIn(0, 120)
        binding.seekMagnitude.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val limit = -2f + progress / 10f
                if (fromUser) {
                    updateDisplayOptions(displayOptions.copy(magnitudeLimit = limit))
                }
                updateMagnitudeLabel(limit)
            }

            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) = Unit
        })
        updateMagnitudeLabel(displayOptions.magnitudeLimit)
        binding.checkStars.isChecked = displayOptions.showStars
        binding.checkPlanets.isChecked = displayOptions.showPlanets
        binding.checkGalaxies.isChecked = displayOptions.showGalaxies
        binding.checkNames.isChecked = displayOptions.showNames
    }

    private fun updateDisplayOptions(options: SkyDisplayOptions) {
        displayOptions = options
        displayOptionsStore.save(options)
        requestLatestFrame()
    }

    private fun updateMagnitudeLabel(limit: Float) {
        binding.textMagnitudeLimit.text = if (limit >= 10f) {
            "Magnitude: all"
        } else {
            String.format("Magnitude ≤ %.1f", limit)
        }
    }

    private fun installSkyGestures() {
        binding.buttonToggleStats.setOnClickListener {
            setStatsVisible(binding.debugFields.visibility != View.VISIBLE)
        }
        val scaleDetector = ScaleGestureDetector(
            requireContext(),
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    verticalFieldOfView =
                        (verticalFieldOfView / detector.scaleFactor).coerceIn(15f, 120f)
                    updateViewAngle()
                    requestLatestFrame()
                    return true
                }
            }
        )
        val swipeDetector = GestureDetector(
            requireContext(),
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                    if (!scaleDetector.isInProgress) {
                        val tapX = event.x
                        val tapY = event.y
                        binding.glStarView.queueEvent {
                            skyRenderer.selectObjectAt(tapX, tapY, resources.displayMetrics.density)
                        }
                    }
                    return true
                }

                override fun onFling(
                    start: MotionEvent?, end: MotionEvent, velocityX: Float, velocityY: Float
                ): Boolean {
                    val startY = start?.y ?: return false
                    val deltaY = end.y - startY
                    if (kotlin.math.abs(deltaY) < 80f || kotlin.math.abs(velocityY) < 100f) {
                        return false
                    }
                    setStatsVisible(deltaY >= 0f)
                    return true
                }
            }
        )
        binding.glStarView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            swipeDetector.onTouchEvent(event)
            true
        }
    }

    // Calculate and update the current view in form of x * y degrees
    private fun updateViewAngle() {
        binding.textViewAngularView.text = String.format(
            "Point phone back at sky · %.0f° view · tap object · pinch to zoom · swipe up/down to hide/show panel",
            verticalFieldOfView
        )
    }

    private fun setStatsVisible(visible: Boolean) {
        binding.debugFields.visibility = if (visible) View.VISIBLE else View.GONE
        binding.buttonToggleStats.text = if (visible) "Hide stats" else "Show stats"
    }

    private fun updateOrientation(heading: Float, pitch: Float, roll: Float) {
        binding.tvPhoneHeading.text = String.format("Heading: %f", heading)
        binding.tvPhonePitch.text = String.format("Pitch: %f", pitch)
        binding.tvPhoneRoll.text = String.format("Roll: %f", roll)
    }

    private fun updateStatus() {
        val locationStatus = (activity as? MainActivity)?.observerLocationStatus()
            ?: "Observer location unavailable · using Mountain View. Allow location access to use your sky."
        binding.textLocationStatus.text = locationStatus
        binding.textOrientationStatus.text = orientationStatus
    }

    // Called from the GL thread too; requestRender() is thread-safe but the binding may be gone.
    private fun requestLatestFrame() {
        val view = _binding?.glStarView ?: return
        if (framePendingOrRendering.compareAndSet(false, true)) {
            view.requestRender()
        }
    }

    private fun onFrameRendered(renderedOrientation: FloatArray) {
        framePendingOrRendering.set(false)
        val latest = deviceToWorld
        val moved = renderedOrientation.indices.any {
            kotlin.math.abs(latest[it] - renderedOrientation[it]) >= ORIENTATION_RENDER_THRESHOLD
        }
        if (moved) requestLatestFrame()
    }

    private fun rotateMagneticNorthToTrueNorth(matrix: FloatArray): FloatArray {
        val (latitude, longitude) = (activity as? MainActivity)?.currentObserverLocation()
            ?: (ObserverLocation.FALLBACK_LATITUDE to ObserverLocation.FALLBACK_LONGITUDE)
        val declination = magneticDeclinationRadians(latitude, longitude)
        val sin = kotlin.math.sin(declination)
        val cos = kotlin.math.cos(declination)
        val corrected = matrix.copyOf()
        for (column in 0..2) {
            val magneticEast = matrix[column]
            val magneticNorth = matrix[3 + column]
            corrected[column] = cos * magneticEast + sin * magneticNorth
            corrected[3 + column] = -sin * magneticEast + cos * magneticNorth
        }
        return corrected
    }

    // GeomagneticField is a spherical-harmonic model; recompute only when location changes or hourly.
    private var cachedDeclinationKey: Triple<Double, Double, Long>? = null
    private var cachedDeclination = 0f

    private fun magneticDeclinationRadians(latitude: Double, longitude: Double): Float {
        val hour = System.currentTimeMillis() / 3_600_000L
        val key = Triple(latitude, longitude, hour)
        if (key != cachedDeclinationKey) {
            cachedDeclination = Math.toRadians(
                GeomagneticField(
                    latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis()
                ).declination.toDouble()
            ).toFloat()
            cachedDeclinationKey = key
        }
        return cachedDeclination
    }

    override fun onDestroyView() {
        statusHandler.removeCallbacks(statusRefresh)
        super.onDestroyView()
        _binding = null
    }

    override fun onResume() {
        super.onResume()
        val view = _binding ?: return
        view.glStarView.onResume()
        sensors.start(requireContext())
        framePendingOrRendering.set(false)
        requestLatestFrame()
    }

    override fun onPause() {
        // Release the EGL render thread and stop the 50 Hz sensor while backgrounded.
        _binding?.glStarView?.onPause()
        if (::sensors.isInitialized) sensors.stop(requireContext())
        super.onPause()
    }
}
