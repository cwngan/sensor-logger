package com.example.sensorlogger.di

import android.content.Context
import android.hardware.SensorManager
import com.example.sensorlogger.data.InMemorySensorRepository
import com.example.sensorlogger.data.SensorRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SensorModule {
    @Binds
    @Singleton
    abstract fun bindSensorRepository(
        repository: InMemorySensorRepository
    ): SensorRepository
}

@Module
@InstallIn(SingletonComponent::class)
class SensorManagerModule {
    @Provides
    @Singleton
    fun provideeSensorManager(@ApplicationContext context: Context): SensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
}
