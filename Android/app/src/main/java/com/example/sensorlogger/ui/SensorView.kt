package com.example.sensorlogger.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.viewmodel.SensorViewModel

@Composable
fun SensorView(viewModel: SensorViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val accelerometerRecords by viewModel.accelerometerRecords.collectAsState()
    val gyroscopeRecords by viewModel.gyroscopeRecords.collectAsState()
    val magnetometerRecords by viewModel.magnetometerRecords.collectAsState()
    val telnetResponse by viewModel.telnetResponse.collectAsState()
    val streamingEnabled by viewModel.streamingEnabled.collectAsState()
    val connectedHost by viewModel.telnetHost.collectAsState()
    val connectedPort by viewModel.telnetPort.collectAsState()
    val latestCaptureDurationMs by viewModel.latestCaptureDurationMs.collectAsState()
    var host by remember { mutableStateOf(connectedHost) }
    var port by remember { mutableStateOf(connectedPort) }
    var captureDurationSeconds by remember { mutableStateOf("10") }
    val captureStartTimestamp = accelerometerRecords.firstOrNull()?.timestamp ?: 0L
    val readingCountsBySecond = accelerometerRecords
        .groupingBy { (it.timestamp - captureStartTimestamp) / 1_000_000_000L }
        .eachCount()
        .toList()

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Sensor readings",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(text = "Accelerometer: ${accelerometerRecords.size} records buffered")
        Text(text = "Gyroscope: ${gyroscopeRecords.size} records buffered")
        Text(text = "Magnetometer: ${magnetometerRecords.size} records buffered")
        latestCaptureDurationMs?.let { durationMs ->
            Text(text = "Latest capture duration: ${"%.2f".format(durationMs / 1000.0)} seconds")
        }
        Text(text = "Readings per second")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text("Emulator host") },
                singleLine = true,
                modifier = Modifier.weight(2f)
            )
            OutlinedTextField(
                value = port,
                onValueChange = { port = it.filter(Char::isDigit) },
                label = { Text("Port") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Button(onClick = { viewModel.connectTelnet(host, port) }) {
            Text("Connect to emulator")
        }
        OutlinedTextField(
            value = captureDurationSeconds,
            onValueChange = { captureDurationSeconds = it.filter(Char::isDigit) },
            label = { Text("Capture duration (seconds)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = {
                viewModel.startMotionSensor(captureDurationSeconds.toIntOrNull() ?: 0)
            }) {
                Text("Start timed capture")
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
            Text("Ping $connectedHost:$connectedPort")
        }

        Text(
            text = if (telnetResponse.isBlank()) "No response yet" else telnetResponse,
            style = MaterialTheme.typography.bodyLarge
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(readingCountsBySecond.asReversed()) { (secondTimestamp, count) ->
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
        text = "${secondTimestamp}s: $count readings",
        modifier = Modifier.fillMaxWidth()
    )
}
