package io.github.jzadl.betterglasses.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.data.protocol.CommandId
import io.github.jzadl.betterglasses.data.protocol.FrameAssembler
import io.github.jzadl.betterglasses.data.protocol.FrameCodec
import io.github.jzadl.betterglasses.data.protocol.FrameMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns exactly one [BluetoothGatt]. Writes are serialised and every frame waits
 * for the platform's write callback before the next fragment is sent.
 */
@SuppressLint("MissingPermission")
class AbMateTransport(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null

    private var sequence = 0
    private val assembler = FrameAssembler()
    private val writeMutex = Mutex()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<FrameMessage>>()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _notifications = MutableSharedFlow<FrameMessage>(
        extraBufferCapacity = 128,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val notifications: SharedFlow<FrameMessage> = _notifications.asSharedFlow()

    @Volatile private var connectionWaiter: CompletableDeferred<Int>? = null
    @Volatile private var discoveryWaiter: CompletableDeferred<Boolean>? = null
    @Volatile private var notifyWaiter: CompletableDeferred<Boolean>? = null
    @Volatile private var writeWaiter: CompletableDeferred<Int>? = null

    suspend fun connect(address: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        val manager = adapter
            ?: return@withContext AppResult.Failure(AppError.BluetoothUnavailable)
        if (!runCatching { manager.isEnabled }.getOrDefault(false)) {
            return@withContext AppResult.Failure(AppError.BluetoothUnavailable)
        }

        close()

        val device = runCatching { manager.getRemoteDevice(address) }.getOrElse {
            return@withContext AppResult.Failure(AppError.DeviceNotFound)
        }

        val connection = CompletableDeferred<Int>()
        connectionWaiter = connection
        val newGatt = runCatching {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull()
        if (newGatt == null) {
            connectionWaiter = null
            return@withContext AppResult.Failure(AppError.DeviceNotFound)
        }
        gatt = newGatt

        val connectStatus = withTimeoutOrNull(15_000) { connection.await() }
        connectionWaiter = null
        if (connectStatus == null) {
            close()
            return@withContext AppResult.Failure(AppError.Timeout)
        }
        if (connectStatus != BluetoothGatt.GATT_SUCCESS) {
            close()
            return@withContext AppResult.Failure(AppError.Gatt(connectStatus))
        }

        val discovery = CompletableDeferred<Boolean>()
        discoveryWaiter = discovery
        val discoveryStarted = runCatching { newGatt.discoverServices() }.getOrDefault(false)
        if (!discoveryStarted) {
            discoveryWaiter = null
            close()
            return@withContext AppResult.Failure(AppError.Protocol("Could not start service discovery."))
        }
        val discovered = withTimeoutOrNull(10_000) { discovery.await() } ?: false
        discoveryWaiter = null
        if (!discovered) {
            close()
            return@withContext AppResult.Failure(
                AppError.Protocol("The glasses did not expose the fdb3 control service."),
            )
        }

        val notify = notifyCharacteristic
        if (notify == null) {
            close()
            return@withContext AppResult.Failure(AppError.Protocol("Notify characteristic ff18 is missing."))
        }
        if (!runCatching { newGatt.setCharacteristicNotification(notify, true) }.getOrDefault(false)) {
            close()
            return@withContext AppResult.Failure(AppError.Protocol("Could not subscribe to glasses notifications."))
        }
        val descriptor = notify.getDescriptor(TransportSpec.CCCD_UUID)
        if (descriptor == null) {
            close()
            return@withContext AppResult.Failure(AppError.Protocol("Notification descriptor is missing."))
        }
        val notifyDeferred = CompletableDeferred<Boolean>()
        notifyWaiter = notifyDeferred
        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val descriptorStarted = runCatching { newGatt.writeDescriptor(descriptor) }.getOrDefault(false)
        if (!descriptorStarted) {
            notifyWaiter = null
            close()
            return@withContext AppResult.Failure(AppError.Protocol("Could not enable notifications."))
        }
        val notificationsEnabled = withTimeoutOrNull(5_000) { notifyDeferred.await() } ?: false
        notifyWaiter = null
        if (!notificationsEnabled) {
            close()
            return@withContext AppResult.Failure(AppError.Protocol("The glasses did not confirm notifications."))
        }

        runCatching { newGatt.requestMtu(TransportSpec.TARGET_MTU) }
        assembler.reset()
        _connected.value = true
        AppResult.Success(Unit)
    }

    /**
     * Sends one logical message. Returns the response for the same opcode, or an
     * empty success for fire-and-forget commands.
     */
    suspend fun send(
        command: Int,
        payload: ByteArray,
        timeoutMs: Long = 6_000,
        expectResponse: Boolean = true,
    ): AppResult<FrameMessage> {
        if (command in CommandId.blocked) {
            return AppResult.Failure(
                AppError.Protocol("Command 0x${command.toString(16)} is blocked by the safety policy."),
            )
        }
        if (gatt == null) {
            return AppResult.Failure(AppError.Protocol("The glasses are not connected."))
        }

        val deferred = if (expectResponse) {
            CompletableDeferred<FrameMessage>().also { pending[command] = it }
        } else {
            null
        }

        val encoded = FrameCodec.encode(command, payload, sequence)
        sequence = encoded.nextSequence

        val writeError = writeMutex.withLock {
            var error: AppError? = null
            for (frame in encoded.frames) {
                val status = writeFrame(frame)
                if (status == null) {
                    error = AppError.Timeout
                    break
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    error = AppError.Gatt(status)
                    break
                }
                delay(8)
            }
            error
        }

        if (writeError != null) {
            pending.remove(command)
            return AppResult.Failure(writeError)
        }
        if (deferred == null) {
            return AppResult.Success(FrameMessage(0, command, CommandId.TYPE_REQUEST, ByteArray(0)))
        }

        val message = withTimeoutOrNull(timeoutMs) {
            try {
                deferred.await()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        pending.remove(command)
        return if (message == null) {
            AppResult.Failure(AppError.Timeout)
        } else {
            AppResult.Success(message)
        }
    }

    fun close() {
        _connected.value = false
        assembler.reset()
        failPending()
        writeWaiter = null
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeCharacteristic = null
        notifyCharacteristic = null
        connectionWaiter?.let { if (!it.isCompleted) it.complete(-1) }
        connectionWaiter = null
        discoveryWaiter?.let { if (!it.isCompleted) it.complete(false) }
        discoveryWaiter = null
        notifyWaiter?.let { if (!it.isCompleted) it.complete(false) }
        notifyWaiter = null
    }

    private fun failPending() {
        val error = IOException("Bluetooth connection closed")
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }

    private suspend fun writeFrame(frame: ByteArray): Int? {
        val gatt = gatt ?: return -1
        val characteristic = writeCharacteristic ?: return -1
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

        val waiter = CompletableDeferred<Int>()
        writeWaiter = waiter

        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                frame,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            )
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = frame
            @Suppress("DEPRECATION")
            if (gatt.writeCharacteristic(characteristic)) BluetoothGatt.GATT_SUCCESS else -1
        }
        if (started != BluetoothGatt.GATT_SUCCESS) {
            writeWaiter = null
            return started
        }

        val status = withTimeoutOrNull(2_000) { waiter.await() }
        writeWaiter = null
        return status
    }

    private fun handleNotification(value: ByteArray) {
        for (message in assembler.offer(value)) {
            pending[message.command]?.let { waiter ->
                if (message.type == CommandId.TYPE_RESPONSE || message.type == CommandId.TYPE_NOTIFICATION) {
                    waiter.complete(message)
                }
            }
            _notifications.tryEmit(message)
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        this@AbMateTransport.gatt = gatt
                        connectionWaiter?.complete(BluetoothGatt.GATT_SUCCESS)
                    } else {
                        connectionWaiter?.complete(status)
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    _connected.value = false
                    connectionWaiter?.complete(if (status == BluetoothGatt.GATT_SUCCESS) -1 else status)
                    failPending()
                    runCatching { gatt.close() }
                    if (this@AbMateTransport.gatt === gatt) {
                        this@AbMateTransport.gatt = null
                        writeCharacteristic = null
                        notifyCharacteristic = null
                    }
                }

                else -> {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        connectionWaiter?.complete(status)
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                discoveryWaiter?.complete(false)
                return
            }
            val service = gatt.getService(TransportSpec.SERVICE_UUID)
            val write = service?.getCharacteristic(TransportSpec.WRITE_UUID)
            val notify = service?.getCharacteristic(TransportSpec.NOTIFY_UUID)
            if (write == null || notify == null) {
                discoveryWaiter?.complete(false)
                return
            }
            writeCharacteristic = write
            notifyCharacteristic = notify
            discoveryWaiter?.complete(true)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (descriptor.uuid == TransportSpec.CCCD_UUID) {
                notifyWaiter?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (characteristic.uuid == TransportSpec.WRITE_UUID) {
                writeWaiter?.complete(status)
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (characteristic.uuid == TransportSpec.NOTIFY_UUID) {
                @Suppress("DEPRECATION")
                characteristic.value?.let { handleNotification(it) }
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == TransportSpec.NOTIFY_UUID) {
                handleNotification(value)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            // Best effort: the stock app also tolerates a refused MTU request.
        }
    }
}
