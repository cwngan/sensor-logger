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
import javax.inject.Inject

class GyroscopeListener @Inject constructor(
    private val sensorManager: SensorManager
) : SensorEventListener {
    private val _readings = MutableStateFlow<List<SensorReading>>(emptyList())
    val readings: StateFlow<List<SensorReading>> = _readings
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var workerThread: HandlerThread? = null
    private var sensorLogBuffer: SensorLogBuffer? = null

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    fun clearReadings() {
        _readings.value = emptyList()
    }

    suspend fun start(sensorLogBuffer: SensorLogBuffer) {
        if (gyroscope == null) {
            error("Gyroscope is not available on this device")
        }

        stop()
        this.sensorLogBuffer = sensorLogBuffer

        val thread = HandlerThread("gyroscope-thread")
        thread.start()
        workerThread = thread

        sensorManager.registerListener(
            this,
            gyroscope,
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
            job?.cancelAndJoin()
        }
    }

    fun startStreaming(telnetClient: TelnetClient) {
        job?.cancel()
        job = scope.launch {
            readings.collect {
                if (it.isEmpty()) return@collect
                telnetClient.sendCommandAndRead(
                    "sensor set gyroscope " + it.last().value.joinToString(":")
                )
            }
        }
    }

    fun stopStreaming() {
        job?.cancel()
        job = null
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        val sensorReading = SensorReading(
            timestamp = System.currentTimeMillis(),
            value = event.values.toList()
        )

        _readings.update { it + sensorReading }

        sensorLogBuffer?.recordEntry(
            values = event.values,
            timestamp = event.timestamp
        )
    }
}
