package com.example.sensorlogger.data

import com.example.sensorlogger.SensorLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class SensorLogBuffer(
    private val sensorType: SensorLog.SensorType
) {
    private val _entries = MutableStateFlow<List<SensorLog.SensorLogEntry>>(emptyList())
    val entries: StateFlow<List<SensorLog.SensorLogEntry>> = _entries.asStateFlow()

    private val _header =
        MutableStateFlow<SensorLog.SensorLogHeader>(SensorLog.SensorLogHeader.newBuilder().build())
    val header: StateFlow<SensorLog.SensorLogHeader> = _header.asStateFlow()

    fun clear() {
        _entries.value = emptyList()
    }

    fun recordSessionHeader(sessionId: Long, deviceName: String, startedAt: Long) {
        _header.update {
            SensorLog.SensorLogHeader.newBuilder()
                .setSessionId(sessionId)
                .setDeviceName(deviceName)
                .setStartedAt(startedAt)
                .setSchemaVersion(1)
                .build()
        }
    }

    fun recordEntry(values: FloatArray, timestamp: Long) {
        val finiteValues = values.filter { value -> !value.isNaN() && !value.isInfinite() }
        if (finiteValues.isEmpty()) return

        _entries.update {
            it + SensorLog.SensorLogEntry.newBuilder()
                .setSensor(sensorType)
                .addAllValues(finiteValues.map { value -> value.toDouble() })
                .setTimestamp(timestamp)
                .build()
        }
    }
}
