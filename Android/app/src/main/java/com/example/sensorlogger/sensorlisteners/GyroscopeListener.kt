package com.example.sensorlogger.sensorlisteners

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import javax.inject.Inject

class GyroscopeListener @Inject constructor(
    private val sensorManager: SensorManager
) : AbstractMotionSensorListener(
    sensorManager, Sensor.TYPE_GYROSCOPE, "gyroscope", "gyroscope-thread"
) {

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        recordSensorEvent(event)
    }
}
