package com.example.sensorlogger.ui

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.sensorlogger.data.SensorReading
import com.example.sensorlogger.viewmodel.SensorViewModel
import java.text.DateFormat
import java.util.Date

@Composable
fun SensorScreen(viewModel: SensorViewModel, modifier: Modifier = Modifier) {
    val readings by viewModel.readings.collectAsState()
    val telnetResponse by viewModel.telnetResponse.collectAsState()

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
            items(readings.asReversed()) { reading ->
                ReadingRow(reading)
            }
        }
    }
}

@Composable
private fun ReadingRow(reading: SensorReading) {
    Text(
        text = "${
            DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(reading.timestamp))
        }: ${reading.value}",
        modifier = Modifier.fillMaxWidth()
    )
}
