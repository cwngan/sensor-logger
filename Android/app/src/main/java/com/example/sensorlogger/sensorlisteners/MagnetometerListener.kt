package com.example.sensorlogger.sensorlisteners

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import javax.inject.Inject

class MagnetometerListener @Inject constructor(
    private val sensorManager: SensorManager
) : AbstractMotionSensorListener(
    sensorManager, Sensor.TYPE_MAGNETIC_FIELD, "magnetic-field", "magnetometer-thread"
) {

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        recordSensorEvent(event)
    }
}
