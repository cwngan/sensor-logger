package com.example.sensorlogger.sensormanagers

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.example.sensorlogger.sensorlisteners.AccelerometerListener
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MotionSensorManager @Inject constructor(
    @ApplicationContext context: Context,
    private val accelerometerListener: AccelerometerListener
) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var workerThread: HandlerThread? = null

    val readings = accelerometerListener.readings

    fun clearReadings() {
        accelerometerListener.clearReadings()
    }

    @Synchronized
    fun start() {
        if (accelerometer == null) {
            error("Accelerometer is not available on this device")
        }

        stop()

        val thread = HandlerThread("accelerometer-thread")
        thread.start()
        workerThread = thread

        sensorManager.registerListener(
            accelerometerListener,
            accelerometer,
            SensorManager.SENSOR_DELAY_NORMAL,
            Handler(thread.looper)
        )
    }

    @Synchronized
    fun stop() {
        sensorManager.unregisterListener(accelerometerListener)

        workerThread?.quitSafely()
        workerThread = null
    }

}