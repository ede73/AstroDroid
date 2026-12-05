package com.ede.astrodroid.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager

// Prefer Android's fused rotation vector (gyro + accelerometer + magnetometer)
// over rebuilding orientation from two independently sampled sensors.
class NewSensorListener(
    context: Context,
    private val onStatusChanged: (String) -> Unit = {},
    private val orientation: (FloatArray, Float, Float, Float) -> Unit,
) : CommonSensorListener() {
    private var lastStatus: String? = null

    /** Registers for fused rotation updates; pair every call with [stop]. */
    fun start(context: Context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotationVector == null) {
            publishStatus("Orientation unavailable · this device has no rotation sensor; the sky stays visible but will not follow the phone.")
        } else if (!sensorManager.registerListener(this, rotationVector, SensorManager.SENSOR_DELAY_GAME)) {
            publishStatus("Orientation unavailable · close other sensor-heavy apps and reopen AstroDroid; the sky stays visible.")
        } else {
            publishStatus("Waiting for orientation · move the phone gently in a figure eight to calibrate.")
        }
    }

    private fun publishStatus(status: String) {
        if (lastStatus != status) {
            lastStatus = status
            onStatusChanged(status)
        }
    }

    override fun stop(context: Context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager.unregisterListener(this)
    }


    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        if (event.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return
        val unreliable = event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
            event.accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW
        if (unreliable) {
            publishStatus("Orientation unreliable · move away from magnets and gently rotate the phone to calibrate.")
        } else {
            publishStatus("Orientation sensing active · move the phone in a figure eight if pointing seems off.")
        }
        // Keep using the fused attitude while reporting low confidence so the view can
        // keep moving instead of freezing during magnetometer calibration.
        val rotationMatrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        val angles = FloatArray(3)
        SensorManager.getOrientation(rotationMatrix, angles)
        var azimuth = Math.toDegrees(angles[0].toDouble()).toFloat() % 360f
        if (azimuth < 0f) azimuth += 360f
        // Contract with the renderers is degrees: azimuth, pitch, roll.
        orientation(
            rotationMatrix.copyOf(),
            azimuth,
            Math.toDegrees(angles[1].toDouble()).toFloat(),
            Math.toDegrees(angles[2].toDouble()).toFloat()
        )
    }

    override fun onAccuracyChanged(event: Sensor?, accuracy: Int) {
        if (event?.type != Sensor.TYPE_ROTATION_VECTOR) return
        if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
            accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW) {
            publishStatus("Orientation unreliable · move away from magnets and gently rotate the phone to calibrate.")
        } else {
            publishStatus("Orientation sensing active · move the phone in a figure eight if pointing seems off.")
        }
    }

    override fun onFlushCompleted(event: Sensor?) {
        //TODO("Not yet implemented")
    }
}
