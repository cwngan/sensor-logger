package com.example.sensorlogger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import com.example.sensorlogger.ui.theme.SensorLoggerTheme
import com.example.sensorlogger.ui.SensorScreen
import com.example.sensorlogger.viewmodel.SensorViewModel

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: SensorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SensorLoggerTheme {
                SensorScreen(viewModel)
            }
        }
    }
}