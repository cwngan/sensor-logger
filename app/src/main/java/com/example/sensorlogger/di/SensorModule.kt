package com.example.sensorlogger.di

import com.example.sensorlogger.data.InMemorySensorRepository
import com.example.sensorlogger.data.SensorRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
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
