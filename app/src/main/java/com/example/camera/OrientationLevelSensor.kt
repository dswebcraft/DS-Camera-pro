package com.example.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.atan2
import kotlin.math.abs

data class OrientationState(
    val rollDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val isLevel: Boolean = true,
    val motionMagnitude: Float = 0f,
    val isCameraShaking: Boolean = false
)

class OrientationLevelSensor(context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    fun observeOrientation(): Flow<OrientationState> = callbackFlow {
        val manager = sensorManager
        val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyroscope = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (manager == null || accelerometer == null) {
            trySend(OrientationState())
            awaitClose {}
            return@callbackFlow
        }

        var smoothedRoll = 0f
        var smoothedPitch = 0f
        var smoothedMotion = 0f
        var lastAx = 0f
        var lastAy = 0f
        var lastAz = 0f
        var hasLastAccel = false
        val alpha = 0.16f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
                    val gx = event.values[0]
                    val gy = event.values[1]
                    val gz = event.values[2]
                    val gyroMag = kotlin.math.sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
                    smoothedMotion = smoothedMotion * 0.65f + gyroMag * 0.35f
                    return
                }

                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]

                if (hasLastAccel) {
                    val deltaAccel = abs(ax - lastAx) + abs(ay - lastAy) + abs(az - lastAz)
                    if (gyroscope == null) {
                        smoothedMotion = smoothedMotion * 0.7f + deltaAccel * 0.3f
                    }
                }
                lastAx = ax
                lastAy = ay
                lastAz = az
                hasLastAccel = true

                val rawRoll = Math.toDegrees(atan2(ax.toDouble(), ay.toDouble())).toFloat()
                val rawPitch = Math.toDegrees(atan2(az.toDouble(), kotlin.math.sqrt((ax * ax + ay * ay).toDouble()))).toFloat()

                smoothedRoll += alpha * (rawRoll - smoothedRoll)
                smoothedPitch += alpha * (rawPitch - smoothedPitch)

                val normalizedRoll = ((smoothedRoll + 180f) % 90f).let {
                    if (it > 45f) it - 90f else if (it < -45f) it + 90f else it
                }
                val level = abs(normalizedRoll) <= 1.2f
                val shaking = if (gyroscope != null) smoothedMotion > 0.45f else smoothedMotion > 1.35f

                trySend(
                    OrientationState(
                        rollDegrees = smoothedRoll,
                        pitchDegrees = smoothedPitch,
                        isLevel = level,
                        motionMagnitude = smoothedMotion,
                        isCameraShaking = shaking
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        if (gyroscope != null) {
            manager.registerListener(listener, gyroscope, SensorManager.SENSOR_DELAY_UI)
        }
        awaitClose {
            manager.unregisterListener(listener)
        }
    }
}
