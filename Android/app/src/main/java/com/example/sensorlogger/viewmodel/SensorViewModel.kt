package com.example.sensorlogger.viewmodel

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.sensormanagers.MotionSensorManager
import com.example.sensorlogger.telnet.TelnetClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

@HiltViewModel
class SensorViewModel @Inject constructor(
    private val motionSensorManager: MotionSensorManager
) : ViewModel() {
    val accelerometerRecords: StateFlow<List<SensorLog.SensorLogEntry>> =
        motionSensorManager.accelerometerLogBuffer.entries
    val gyroscopeRecords: StateFlow<List<SensorLog.SensorLogEntry>> =
        motionSensorManager.gyroscopeLogBuffer.entries
    val magnetometerRecords: StateFlow<List<SensorLog.SensorLogEntry>> =
        motionSensorManager.magnetometerLogBuffer.entries

    private val _telnetResponse = MutableStateFlow("")
    val telnetResponse: StateFlow<String> = _telnetResponse.asStateFlow()

    private val _streamingEnabled = MutableStateFlow(false)
    val streamingEnabled: StateFlow<Boolean> = _streamingEnabled.asStateFlow()

    private val _telnetHost = MutableStateFlow(DEFAULT_HOST)
    val telnetHost: StateFlow<String> = _telnetHost.asStateFlow()
    private val _telnetPort = MutableStateFlow(DEFAULT_PORT.toString())
    val telnetPort: StateFlow<String> = _telnetPort.asStateFlow()

    private var telnetClient = TelnetClient(DEFAULT_HOST, DEFAULT_PORT)
    private var captureJob: Job? = null
    private var captureStartedAtMs: Long? = null
    private val _latestCaptureDurationMs = MutableStateFlow<Long?>(null)
    val latestCaptureDurationMs: StateFlow<Long?> = _latestCaptureDurationMs.asStateFlow()

    init {
        connectTelnet(DEFAULT_HOST, DEFAULT_PORT.toString())
    }

    fun connectTelnet(host: String, portText: String) {
        val normalizedHost = host.trim()
        val port = portText.toIntOrNull()
        if (normalizedHost.isEmpty() || port == null || port !in 1..65535) {
            _telnetResponse.value = "Enter a host and a port from 1 to 65535"
            return
        }

        _telnetHost.value = normalizedHost
        _telnetPort.value = port.toString()
        viewModelScope.launch {
            telnetClient.disconnect()
            val client = TelnetClient(normalizedHost, port)
            telnetClient = client
            if (!client.connect()) {
                _telnetResponse.value = "Connection failed: $normalizedHost:$port"
                Log.e("SensorViewModel", "Failed to connect to $normalizedHost:$port")
                return@launch
            }
            client.readResponse()
            _telnetResponse.value = client.sendCommandAndRead("auth $AUTH_TOKEN")
                .ifBlank { "Connected to $normalizedHost:$port; authentication response was empty" }
            if (_streamingEnabled.value) {
                motionSensorManager.startStreaming(client)
            }
        }
    }

    fun startMotionSensor(durationSeconds: Int) {
        if (durationSeconds <= 0) {
            _telnetResponse.value = "Capture duration must be greater than zero seconds"
            return
        }

        captureJob?.cancel()
        captureJob = viewModelScope.launch {
            motionSensorManager.clearReadings()
            motionSensorManager.start()
            captureStartedAtMs = SystemClock.elapsedRealtime()
            _latestCaptureDurationMs.value = null
            if (_streamingEnabled.value) {
                motionSensorManager.startStreaming(telnetClient)
            }
            delay(durationSeconds * 1_000L)
            motionSensorManager.stop()
            finishCaptureDuration()
            captureJob = null
        }
    }

    fun stopMotionSensor() {
        captureJob?.cancel()
        captureJob = null
        viewModelScope.launch {
            motionSensorManager.stop()
            finishCaptureDuration()
        }
    }

    private fun finishCaptureDuration() {
        val startedAt = captureStartedAtMs ?: return
        _latestCaptureDurationMs.value = SystemClock.elapsedRealtime() - startedAt
        captureStartedAtMs = null
    }

    fun exportSensorData(context: Context, sensorType: SensorLog.SensorType): Intent {
        val logBuffer = motionSensorManager.getLogBuffer(sensorType)
        val entries = logBuffer.entries.value
        val header = logBuffer.header.value
        val tempFile = File(context.cacheDir, "${sensorType.name.lowercase()}_sensor_export.bin")
        writeSensorData(tempFile, header, entries)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            tempFile
        )

        return Intent(Intent.ACTION_SEND).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_SUBJECT, "${sensorType.name.lowercase()} sensor export")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun writeSensorData(
        targetFile: File,
        header: SensorLog.SensorLogHeader,
        entries: List<SensorLog.SensorLogEntry>
    ) {
        val sensorLogFile = SensorLog.SensorLogFile.newBuilder()
            .setHeader(header)
            .addAllEntries(entries)
            .build()
        FileOutputStream(targetFile).use { outputStream ->
            sensorLogFile.writeTo(outputStream)
        }
    }

    fun pingLocalTelnetServer() {
        viewModelScope.launch {
            val response = try {
                telnetClient.sendCommandAndRead("ping")
            } catch (e: Exception) {
                Log.e("SensorViewModel", "Error occurred while pinging local telnet server", e)
                ""
            }

            _telnetResponse.value = response
        }
    }

    fun setStreamingEnabled(enabled: Boolean) {
        _streamingEnabled.value = enabled
        if (enabled) {
            motionSensorManager.startStreaming(telnetClient)
        } else {
            motionSensorManager.stopStreaming()
        }
    }

    override fun onCleared() {
        motionSensorManager.stopStreaming()
        stopMotionSensor()
    }

    companion object {
        const val DEFAULT_HOST = "localhost"
        const val DEFAULT_PORT = 12345
        const val AUTH_TOKEN = "7QgEvH19BXd1Oyq6"
    }
}
