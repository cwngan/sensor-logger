package com.example.sensorlogger.data

import com.example.sensorlogger.SensorLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class SensorLogBuffer(
    private val sensorType: SensorLog.SensorType
) {
    private val _records = MutableStateFlow<List<SensorLog.SensorLogRecord>>(emptyList())
    val records: StateFlow<List<SensorLog.SensorLogRecord>> = _records.asStateFlow()

    fun clear() {
        _records.value = emptyList()
    }

    fun recordSessionHeader(sessionId: Long, deviceName: String, startedAt: Long) {
        _records.update {
            it + SensorLog.SensorLogRecord.newBuilder()
                .setHeader(
                    SensorLog.SensorLogHeader.newBuilder()
                        .setSessionId(sessionId)
                        .setDeviceName(deviceName)
                        .setStartedAt(startedAt)
                        .setSchemaVersion(1)
                        .build()
                )
                .build()
        }
    }

    fun recordEntry(values: FloatArray, timestamp: Long) {
        val finiteValues = values.filter { value -> !value.isNaN() && !value.isInfinite() }
        if (finiteValues.isEmpty()) return

        _records.update {
            it + SensorLog.SensorLogRecord.newBuilder()
                .setEntry(
                    SensorLog.SensorLogEntry.newBuilder()
                        .setSensor(sensorType)
                        .addAllValues(finiteValues.map { value -> value.toDouble() })
                        .setTimestamp(timestamp)
                        .build()
                )
                .build()
        }
    }
}
