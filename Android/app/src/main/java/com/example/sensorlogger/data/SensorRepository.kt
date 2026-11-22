package com.example.sensorlogger.data

import com.example.sensorlogger.sensormanagers.MotionSensorManager
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class SensorReading(
    val timestamp: Long,
    val value: List<Float>
)

interface SensorRepository {
    val readings: StateFlow<List<SensorReading>>

    fun clearReadings()
}

@Singleton
class InMemorySensorRepository @Inject constructor(
    private val motionSensorManager: MotionSensorManager
) : SensorRepository {
    override val readings: StateFlow<List<SensorReading>> = motionSensorManager.readings

    override fun clearReadings() {
        motionSensorManager.clearReadings()
    }
}
