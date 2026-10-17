package com.example.sensorlogger.sensormanagers

import com.example.sensorlogger.sensorlisteners.AccelerometerListener
import com.example.sensorlogger.sensorlisteners.GyroscopeListener
import com.example.sensorlogger.telnet.TelnetClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MotionSensorManager @Inject constructor(
    private val accelerometerListener: AccelerometerListener,
    private val gyroscopeListener: GyroscopeListener,
) {
    val readings = accelerometerListener.readings

    fun clearReadings() {
        accelerometerListener.clearReadings()
        gyroscopeListener.clearReadings()
    }

    suspend fun start() {
        accelerometerListener.start()
        gyroscopeListener.start()
    }

    fun startStreaming(telnetClient: TelnetClient) {
        accelerometerListener.startStreaming(telnetClient)
        gyroscopeListener.startStreaming(telnetClient)
    }

    suspend fun stop() {
        accelerometerListener.stop()
        gyroscopeListener.stop()
    }

}