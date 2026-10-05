package com.example.sensorlogger.telnet

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets

class TelnetClient(
    var host: String = "localhost",
    var port: Int = 23,
    private val connectionTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 2_000
) {
    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var inputStream: InputStream? = null

    @Volatile
    private var outputStream: OutputStream? = null

    private val connectionMutex = Mutex()

    companion object {
        private const val TAG = "TelnetClient"
    }

    val isConnected: Boolean
        get() = socket?.let { it.isConnected && !it.isClosed } == true

    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        Log.d(TAG, "connect() called for $host:$port")
        connectionMutex.withLock {
            if (isConnected) {
                Log.d(TAG, "connect() already connected to $host:$port")
                return@withLock true
            }

            closeConnectionLocked()

            return@withLock try {
                val newSocket = Socket()
                newSocket.connect(InetSocketAddress(host, port), connectionTimeoutMs)
                newSocket.soTimeout = readTimeoutMs
                socket = newSocket
                inputStream = newSocket.getInputStream()
                outputStream = newSocket.getOutputStream()
                Log.d(TAG, "connect() successful for $host:$port")
                true
            } catch (e: IOException) {
                Log.e(TAG, "Failed to connect to Telnet server at $host:$port", e)
                closeConnectionLocked()
                false
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Invalid Telnet host/port: $host:$port", e)
                closeConnectionLocked()
                false
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        Log.d(TAG, "disconnect() called for $host:$port")
        connectionMutex.withLock {
            closeConnectionLocked()
        }
    }

    private suspend fun sendCommand(command: String): Boolean = withContext(Dispatchers.IO) {
        Log.d(TAG, "sendCommand() called with command=$command")
        val sanitizedCommand = command.trimEnd('\r', '\n')
        if (sanitizedCommand.isEmpty()) {
            Log.d(TAG, "sendCommand() ignored empty command")
            return@withContext true
        }

        connectionMutex.withLock {
            if (!isConnected || outputStream == null) {
                Log.w(
                    TAG,
                    "Attempted to send command while Telnet client is not connected: $command"
                )
                return@withLock false
            }

            return@withLock try {
                val bytes = (sanitizedCommand + "\r\n").toByteArray(StandardCharsets.UTF_8)
                outputStream!!.write(bytes)
                outputStream!!.flush()
                Log.d(TAG, "sendCommand() sent successfully: $sanitizedCommand")
                true
            } catch (e: IOException) {
                Log.e(TAG, "Failed to send Telnet command: $sanitizedCommand", e)
                closeConnectionLocked()
                false
            }
        }
    }

    suspend fun readAll(timeoutMs: Int = readTimeoutMs): String = withContext(Dispatchers.IO) {
        Log.d(TAG, "readAll() called with timeoutMs=$timeoutMs")
        connectionMutex.withLock {
            val activeInputStream = inputStream ?: run {
                Log.w(TAG, "readAll() no input stream available")
                return@withLock ""
            }
            val activeSocket = socket ?: run {
                Log.w(TAG, "readAll() no socket available")
                return@withLock ""
            }

            if (!isConnected) {
                Log.w(TAG, "Attempted to read response while Telnet client is not connected")
                return@withLock ""
            }

            return@withLock try {
                activeSocket.soTimeout = timeoutMs
                val buffer = ByteArray(4096)
                val builder = StringBuilder()

                while (true) {
                    val readCount = activeInputStream.read(buffer)
                    if (readCount == -1) {
                        break
                    }
                    if (readCount > 0) {
                        builder.append(String(buffer, 0, readCount, StandardCharsets.UTF_8))
                    }
                }

                val response = builder.toString()
                Log.d(TAG, "readResponse() received: ${response.take(500)}")
                response
            } catch (_: SocketTimeoutException) {
                Log.w(TAG, "readResponse() timed out waiting for OK from $host:$port")
                ""
            } catch (e: IOException) {
                Log.e(TAG, "Failed to read Telnet response from $host:$port", e)
                closeConnectionLocked()
                ""
            } finally {
                activeSocket.soTimeout = readTimeoutMs
            }
        }
    }

    suspend fun readResponse(timeoutMs: Int = readTimeoutMs): String = withContext(Dispatchers.IO) {
        Log.d(TAG, "readResponse() called with timeoutMs=$timeoutMs")
        connectionMutex.withLock {
            val activeInputStream = inputStream ?: run {
                Log.w(TAG, "readResponse() no input stream available")
                return@withLock ""
            }
            val activeSocket = socket ?: run {
                Log.w(TAG, "readResponse() no socket available")
                return@withLock ""
            }

            if (!isConnected) {
                Log.w(TAG, "Attempted to read response while Telnet client is not connected")
                return@withLock ""
            }

            return@withLock try {
                activeSocket.soTimeout = timeoutMs
                val buffer = ByteArray(4096)
                val builder = StringBuilder()
                var totalRead = 0

                while (true) {
                    val readCount = activeInputStream.read(buffer)
                    if (readCount == -1) {
                        break
                    }
                    if (readCount > 0) {
                        val chunk = String(buffer, 0, readCount, StandardCharsets.UTF_8)
                        builder.append(chunk)
                        totalRead += readCount
                        if (chunk.trimEnd('\n', '\r').endsWith("OK")) {
                            break
                        }
                    }
                }

                val response = builder.toString().dropLast(4)
                Log.d(TAG, "readResponse() received: ${response.take(500)}")
                response
            } catch (_: SocketTimeoutException) {
                Log.w(TAG, "readResponse() timed out waiting for OK from $host:$port")
                ""
            } catch (e: IOException) {
                Log.e(TAG, "Failed to read Telnet response from $host:$port", e)
                closeConnectionLocked()
                ""
            } finally {
                activeSocket.soTimeout = readTimeoutMs
            }
        }
    }

    suspend fun sendCommandAndRead(command: String, timeoutMs: Int = readTimeoutMs): String =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "sendCommandAndRead() called for command=$command timeoutMs=$timeoutMs")
            if (!sendCommand(command)) {
                Log.w(TAG, "sendCommandAndRead() failed to send command=$command")
                return@withContext ""
            }
            val result = readResponse(timeoutMs)
            Log.d(TAG, "sendCommandAndRead() completed with result=${result.take(500)}")
            result
        }

    private fun closeConnectionLocked() {
        Log.d(TAG, "closeConnectionLocked() called")
        try {
            outputStream?.flush()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to flush Telnet output stream during disconnect", e)
        }

        try {
            outputStream?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to close Telnet output stream", e)
        }

        try {
            inputStream?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to close Telnet input stream", e)
        }

        try {
            socket?.close()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to close Telnet socket", e)
        }

        outputStream = null
        inputStream = null
        socket = null
        Log.d(TAG, "closeConnectionLocked() completed")
    }
}