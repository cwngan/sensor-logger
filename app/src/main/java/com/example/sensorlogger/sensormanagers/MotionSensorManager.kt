package com.example.sensorlogger.sensormanagers

import com.example.sensorlogger.sensorlisteners.AccelerometerListener
import com.example.sensorlogger.sensorlisteners.GyroscopeListener
import com.example.sensorlogger.sensorlisteners.MagnetometerListener
import com.example.sensorlogger.telnet.TelnetClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MotionSensorManager @Inject constructor(
    private val accelerometerListener: AccelerometerListener,
    private val gyroscopeListener: GyroscopeListener,
    private val magnetometerListener: MagnetometerListener
) {
    val readings = accelerometerListener.readings

    fun clearReadings() {
        accelerometerListener.clearReadings()
        gyroscopeListener.clearReadings()
        magnetometerListener.clearReadings()
    }

    suspend fun start() {
        accelerometerListener.start()
        gyroscopeListener.start()
        magnetometerListener.start()
    }

    fun startStreaming(telnetClient: TelnetClient) {
        accelerometerListener.startStreaming(telnetClient)
        gyroscopeListener.startStreaming(telnetClient)
        magnetometerListener.startStreaming(telnetClient)
    }

    suspend fun stop() {
        accelerometerListener.stop()
        gyroscopeListener.stop()
        magnetometerListener.stop()
    }

}