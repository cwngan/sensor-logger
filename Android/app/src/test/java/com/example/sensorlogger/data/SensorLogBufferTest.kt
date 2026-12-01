package com.example.sensorlogger.data

import com.example.sensorlogger.SensorLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorLogBufferTest {
    @Test
    fun recordsSessionHeaderIncludingSensorType() {
        val buffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE)

        buffer.recordSessionHeader(
            sessionId = 42L,
            deviceName = "test-device",
            startedAt = 1234L
        )

        val header = buffer.header.value
        assertEquals(42L, header.sessionId)
        assertEquals("test-device", header.deviceName)
        assertEquals(1234L, header.startedAt)
        assertEquals(1, header.schemaVersion)
        assertEquals(SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE, header.sensor)
    }

    @Test
    fun recordsValuesAndMonotonicTimestampInEntry() {
        val buffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_ACCELERATION)

        buffer.recordEntry(floatArrayOf(1.25f, -2.5f, 3.75f), 9_876_543_210L)

        val entry = buffer.entries.value.single()
        assertEquals(listOf(1.25, -2.5, 3.75), entry.valuesList)
        assertEquals(9_876_543_210L, entry.timestamp)
    }

    @Test
    fun ignoresEntryWhenAllValuesAreNonFinite() {
        val buffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD)

        buffer.recordEntry(
            floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY),
            10L
        )

        assertTrue(buffer.entries.value.isEmpty())
    }

    @Test
    fun clearRemovesEntries() {
        val buffer = SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD)
        buffer.recordEntry(floatArrayOf(1f, 2f, 3f), 10L)

        buffer.clear()

        assertTrue(buffer.entries.value.isEmpty())
    }
}
