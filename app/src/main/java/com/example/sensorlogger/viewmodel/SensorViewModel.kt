package com.example.sensorlogger.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.sensorlogger.data.SensorReading
import com.example.sensorlogger.data.SensorRepository
import com.example.sensorlogger.sensormanagers.MotionSensorManager
import com.example.sensorlogger.telnet.TelnetClient
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class SensorViewModel @Inject constructor(
    private val repository: SensorRepository,
    private val motionSensorManager: MotionSensorManager
) : ViewModel() {
    val readings: StateFlow<List<SensorReading>> = repository.readings

    private val _telnetResponse = MutableStateFlow("")
    val telnetResponse: StateFlow<String> = _telnetResponse.asStateFlow()

    fun startMotionSensor() {
        repository.clearReadings()
        motionSensorManager.start()
    }

    fun stopMotionSensor() {
        motionSensorManager.stop()
    }

    fun pingLocalTelnetServer() {
        viewModelScope.launch {
            val host = "localhost"
            val port = 12345
            val client = TelnetClient(host, port)
            val response = try {
                if (!client.connect()) {
                    "Failed to connect to $host:$port"
                } else {
                    client.readResponse()
                    client.sendCommandAndRead("auth $AUTH_TOKEN")
                    val res = client.sendCommandAndRead("ping")
                    client.sendCommandAndRead("exit")

                    res
                }
            } finally {
                client.disconnect()
            }

            _telnetResponse.value = response
        }
    }

    override fun onCleared() {
        motionSensorManager.stop()
        super.onCleared()
    }

    companion object {
        const val AUTH_TOKEN = "7QgEvH19BXd1Oyq6"
    }
}
