package com.example.sensorlogger.sensorlisteners

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorManager
import javax.inject.Inject

class AccelerometerListener @Inject constructor(
    private val sensorManager: SensorManager
) : AbstractMotionSensorListener(
    sensorManager, Sensor.TYPE_ACCELEROMETER, "acceleration", "accelerometer-thread"
) {

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        recordSensorEvent(event)
    }
}
