package com.example.sensorlogger.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.viewmodel.SensorViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun SensorView(viewModel: SensorViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val readings by viewModel.readings.collectAsState()
    val accelerometerRecords by viewModel.accelerometerRecords.collectAsState()
    val gyroscopeRecords by viewModel.gyroscopeRecords.collectAsState()
    val magnetometerRecords by viewModel.magnetometerRecords.collectAsState()
    val telnetResponse by viewModel.telnetResponse.collectAsState()
    val streamingEnabled by viewModel.streamingEnabled.collectAsState()
    val readingCountsBySecond = readings
        .groupingBy { (it.timestamp / 1000L) * 1000L }
        .eachCount()
        .toList()
        .sortedByDescending { it.first }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Sensor readings",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(text = "${readings.size} readings logged")
        Text(text = "Accelerometer: ${accelerometerRecords.size} records buffered")
        Text(text = "Gyroscope: ${gyroscopeRecords.size} records buffered")
        Text(text = "Magnetometer: ${magnetometerRecords.size} records buffered")
        Text(text = "Readings per second")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = { viewModel.startMotionSensor() }) {
                Text("Restart capturing")
            }
            Button(onClick = viewModel::stopMotionSensor) {
                Text("Stop capturing")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Stream sensor data to emulator")
            Switch(
                checked = streamingEnabled,
                onCheckedChange = viewModel::setStreamingEnabled
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SensorExportButton(
                text = "Export accel",
                sensorType = SensorLog.SensorType.SENSOR_TYPE_ACCELERATION,
                onExport = { sensorType ->
                    val intent = viewModel.exportSensorData(context, sensorType)
                    context.startActivity(Intent.createChooser(intent, "Share acceleration data"))
                }
            )
            SensorExportButton(
                text = "Export gyro",
                sensorType = SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE,
                onExport = { sensorType ->
                    val intent = viewModel.exportSensorData(context, sensorType)
                    context.startActivity(Intent.createChooser(intent, "Share gyroscope data"))
                }
            )
            SensorExportButton(
                text = "Export mag",
                sensorType = SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD,
                onExport = { sensorType ->
                    val intent = viewModel.exportSensorData(context, sensorType)
                    context.startActivity(Intent.createChooser(intent, "Share magnetic field data"))
                }
            )
        }

        Button(
            onClick = { viewModel.pingLocalTelnetServer() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Ping localhost:12345")
        }

        Text(
            text = if (telnetResponse.isBlank()) "No response yet" else telnetResponse,
            style = MaterialTheme.typography.bodyLarge
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(readingCountsBySecond) { (secondTimestamp, count) ->
                ReadingCountRow(secondTimestamp = secondTimestamp, count = count)
            }
        }
    }
}

@Composable
private fun SensorExportButton(
    text: String,
    sensorType: SensorLog.SensorType,
    onExport: (SensorLog.SensorType) -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = { onExport(sensorType) },
        modifier = modifier
    ) {
        Text(text)
    }
}

@Composable
private fun ReadingCountRow(secondTimestamp: Long, count: Int) {
    Text(
        text = "${
            DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(secondTimestamp))
        }: $count readings",
        modifier = Modifier.fillMaxWidth()
    )
}
