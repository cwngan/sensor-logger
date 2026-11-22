package com.example.sensorlogger.sensormanagers

import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.data.SensorLogBuffer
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

    val accelerometerLogBuffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_ACCELERATION)
    val gyroscopeLogBuffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE)
    val magnetometerLogBuffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD)

    val accelerometerRecords = accelerometerLogBuffer.records
    val gyroscopeRecords = gyroscopeLogBuffer.records
    val magnetometerRecords = magnetometerLogBuffer.records

    fun clearReadings() {
        accelerometerListener.clearReadings()
        gyroscopeListener.clearReadings()
        magnetometerListener.clearReadings()
        accelerometerLogBuffer.clear()
        gyroscopeLogBuffer.clear()
        magnetometerLogBuffer.clear()
    }

    suspend fun start() {
        val startedAt = System.currentTimeMillis()
        accelerometerLogBuffer.recordSessionHeader(
            sessionId = startedAt,
            deviceName = "android-device",
            startedAt = startedAt
        )
        gyroscopeLogBuffer.recordSessionHeader(
            sessionId = startedAt,
            deviceName = "android-device",
            startedAt = startedAt
        )
        magnetometerLogBuffer.recordSessionHeader(
            sessionId = startedAt,
            deviceName = "android-device",
            startedAt = startedAt
        )

        accelerometerListener.start(accelerometerLogBuffer)
        gyroscopeListener.start(gyroscopeLogBuffer)
        magnetometerListener.start(magnetometerLogBuffer)
    }

    fun startStreaming(telnetClient: TelnetClient) {
        accelerometerListener.startStreaming(telnetClient)
        gyroscopeListener.startStreaming(telnetClient)
        magnetometerListener.startStreaming(telnetClient)
    }

    fun stopStreaming() {
        accelerometerListener.stopStreaming()
        gyroscopeListener.stopStreaming()
        magnetometerListener.stopStreaming()
    }

    suspend fun stop() {
        accelerometerListener.stop()
        gyroscopeListener.stop()
        magnetometerListener.stop()
    }

    fun getLogBuffer(sensorType: SensorLog.SensorType): SensorLogBuffer = when (sensorType) {
        SensorLog.SensorType.SENSOR_TYPE_ACCELERATION -> accelerometerLogBuffer
        SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE -> gyroscopeLogBuffer
        SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD -> magnetometerLogBuffer
        else -> accelerometerLogBuffer
    }
}