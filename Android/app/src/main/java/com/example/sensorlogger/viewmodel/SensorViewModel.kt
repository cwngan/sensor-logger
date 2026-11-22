package com.example.sensorlogger.viewmodel

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.data.SensorReading
import com.example.sensorlogger.data.SensorRepository
import com.example.sensorlogger.sensormanagers.MotionSensorManager
import com.example.sensorlogger.telnet.TelnetClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

@HiltViewModel
class SensorViewModel @Inject constructor(
    private val repository: SensorRepository,
    private val motionSensorManager: MotionSensorManager
) : ViewModel() {
    val readings: StateFlow<List<SensorReading>> = repository.readings
    val accelerometerRecords: StateFlow<List<SensorLog.SensorLogRecord>> =
        motionSensorManager.accelerometerRecords
    val gyroscopeRecords: StateFlow<List<SensorLog.SensorLogRecord>> =
        motionSensorManager.gyroscopeRecords
    val magnetometerRecords: StateFlow<List<SensorLog.SensorLogRecord>> =
        motionSensorManager.magnetometerRecords

    private val _telnetResponse = MutableStateFlow("")
    val telnetResponse: StateFlow<String> = _telnetResponse.asStateFlow()

    private val _streamingEnabled = MutableStateFlow(false)
    val streamingEnabled: StateFlow<Boolean> = _streamingEnabled.asStateFlow()

    var telnetClient: TelnetClient

    init {
        val host = "localhost"
        val port = 12345
        telnetClient = TelnetClient(host, port)
        viewModelScope.launch {
            if (!telnetClient.connect()) {
                Log.e("SensorViewModel", "Failed to connect to $host:$port")
            }
            telnetClient.readResponse()
            telnetClient.sendCommandAndRead("auth $AUTH_TOKEN")
        }
    }

    fun startMotionSensor() {
        repository.clearReadings()
        viewModelScope.launch {
            motionSensorManager.start()
            if (_streamingEnabled.value) {
                motionSensorManager.startStreaming(telnetClient)
            }
        }
    }

    fun stopMotionSensor() {
        viewModelScope.launch {
            motionSensorManager.stop()
        }
    }

    fun exportSensorData(context: Context, sensorType: SensorLog.SensorType): Intent {
        val logBuffer = motionSensorManager.getLogBuffer(sensorType)
        val records = logBuffer.records.value
        val tempFile = File(context.cacheDir, "${sensorType.name.lowercase()}_sensor_export.bin")
        writeSensorData(tempFile, records)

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

    private fun writeSensorData(targetFile: File, records: List<SensorLog.SensorLogRecord>) {
        val sensorLogFile = SensorLog.SensorLogFile.newBuilder()
            .addAllRecords(records)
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
        const val AUTH_TOKEN = "7QgEvH19BXd1Oyq6"
    }
}
