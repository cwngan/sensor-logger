package com.example.sensorlogger.viewmodel

import androidx.lifecycle.ViewModel
import com.example.sensorlogger.data.SensorReading
import com.example.sensorlogger.data.SensorRepository
import com.example.sensorlogger.sensormanagers.MotionSensorManager
import kotlinx.coroutines.flow.StateFlow
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SensorViewModel @Inject constructor(
    private val repository: SensorRepository,
    private val motionSensorManager: MotionSensorManager
) : ViewModel() {
    val readings: StateFlow<List<SensorReading>> = repository.readings

    fun startMotionSensor() {
        repository.clearReadings()
        motionSensorManager.start()
    }

    fun stopMotionSensor() {
        motionSensorManager.stop()
    }

    override fun onCleared() {
        motionSensorManager.stop()
        super.onCleared()
    }
}
