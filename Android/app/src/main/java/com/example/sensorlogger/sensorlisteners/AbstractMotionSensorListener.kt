package com.example.sensorlogger.sensorlisteners

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.example.sensorlogger.data.SensorLogBuffer
import com.example.sensorlogger.data.SensorReading
import com.example.sensorlogger.telnet.TelnetClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

abstract class AbstractMotionSensorListener(
    private val sensorManager: SensorManager,
    private val sensorType: Int,
    private val sensorName: String,
    private val threadName: String
) : SensorEventListener {
    private val _readings = MutableStateFlow<List<SensorReading>>(emptyList())
    val readings: StateFlow<List<SensorReading>> = _readings

    private var workerThread: HandlerThread? = null
    private var sensorLogBuffer: SensorLogBuffer? = null
    private val streamingScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var streamingJob: Job? = null

    fun clearReadings() {
        _readings.value = emptyList()
    }

    suspend fun start(sensorLogBuffer: SensorLogBuffer) {
        val sensor = sensorManager.getDefaultSensor(sensorType)
            ?: error("$sensorName sensor is not available on this device")

        stop()
        this.sensorLogBuffer = sensorLogBuffer

        val thread = HandlerThread(threadName)
        thread.start()
        workerThread = thread
        sensorManager.registerListener(
            this,
            sensor,
            SensorManager.SENSOR_DELAY_GAME,
            Handler(thread.looper)
        )
    }

    suspend fun stop() {
        sensorManager.unregisterListener(this)
        workerThread?.quitSafely()
        workerThread = null
        sensorLogBuffer = null
        withContext(Dispatchers.IO) {
            streamingJob?.cancelAndJoin()
            streamingJob = null
        }
    }

    fun startStreaming(telnetClient: TelnetClient) {
        streamingJob?.cancel()
        streamingJob = streamingScope.launch {
            readings.collect { currentReadings ->
                val latest = currentReadings.lastOrNull() ?: return@collect
                telnetClient.sendCommandAndRead(
                    "sensor set $sensorName " + latest.value.joinToString(":")
                )
            }
        }
    }

    fun stopStreaming() {
        streamingJob?.cancel()
        streamingJob = null
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    protected fun recordSensorEvent(event: SensorEvent) {
        val values = event.values.copyOf()
        _readings.update {
            it + SensorReading(
                timestamp = System.currentTimeMillis(),
                value = values.toList()
            )
        }
        sensorLogBuffer?.recordEntry(values, event.timestamp)
    }
}
