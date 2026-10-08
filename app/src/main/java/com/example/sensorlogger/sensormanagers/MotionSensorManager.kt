package com.example.sensorlogger.sensormanagers

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.example.sensorlogger.sensorlisteners.AccelerometerListener
import com.example.sensorlogger.sensorlisteners.GyroscopeListener
import com.example.sensorlogger.telnet.TelnetClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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