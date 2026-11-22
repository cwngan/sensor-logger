package com.example.sensorlogger.di

import android.content.Context
import android.hardware.SensorManager
import com.example.sensorlogger.SensorLog
import com.example.sensorlogger.data.InMemorySensorRepository
import com.example.sensorlogger.data.SensorLogBuffer
import com.example.sensorlogger.data.SensorRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AccelerometerSensorLogBuffer

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class GyroscopeSensorLogBuffer

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MagnetometerSensorLogBuffer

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

    @Provides
    @Singleton
    @AccelerometerSensorLogBuffer
    fun provideAccelerometerSensorLogBuffer(): SensorLogBuffer =
        SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_ACCELERATION)

    @Provides
    @Singleton
    @GyroscopeSensorLogBuffer
    fun provideGyroscopeSensorLogBuffer(): SensorLogBuffer =
        SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_GYROSCOPE)

    @Provides
    @Singleton
    @MagnetometerSensorLogBuffer
    fun provideMagnetometerSensorLogBuffer(): SensorLogBuffer =
        SensorLogBuffer(SensorLog.SensorType.SENSOR_TYPE_MAGNETIC_FIELD)
}
