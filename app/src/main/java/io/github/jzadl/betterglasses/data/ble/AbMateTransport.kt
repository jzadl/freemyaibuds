package io.github.jzadl.betterglasses.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
import io.github.jzadl.betterglasses.core.toHex
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    @Volatile private var mtuWaiter: CompletableDeferred<Int>? = null

    /**
     * Write type chosen from the ff17 characteristic's properties at
     * discovery time (DEFAULT when WRITE is offered, else NO_RESPONSE).
     */
    @Volatile private var writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

    /**
     * Payload bytes per frame. Starts at the stock default (15); stock
     * raises it via `setMaxPacketSize(deviceReported)` after probing info
     * key `0xFF` — mirrored by [setMaxPacketSize].
     */
    @Volatile private var fragmentPayloadSize = FrameCodec.DEFAULT_FRAGMENT_SIZE

    fun setMaxPacketSize(totalPacketSize: Int) {
        val payload = (totalPacketSize - FrameCodec.HEADER_SIZE).coerceIn(10, 240)
        fragmentPayloadSize = payload
        log("setMaxPacketSize total=$totalPacketSize fragmentPayload=$payload")
    }

    private val logLines = ArrayDeque<String>()

    /** Recent transport events (stages, writes, notifications) for diagnostics export. */
    fun diagnostics(): List<String> = synchronized(logLines) { logLines.toList() }

    /** Adds a caller-provided line (e.g. Wi-Fi session stages) to diagnostics. */
    fun userLog(message: String) = log(message)

    private fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(logLines) {
            logLines.addLast("[$time] $message")
            while (logLines.size > MAX_LOG_LINES) logLines.removeFirst()
        }
    }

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

        log("connectGatt $address")
        val connectStatus = withTimeoutOrNull(15_000) { connection.await() }
        connectionWaiter = null
        log("connection status=${connectStatus}")
        if (connectStatus == null) {
            close()
            return@withContext AppResult.Failure(AppError.Timeout)
        }
        if (connectStatus != BluetoothGatt.GATT_SUCCESS) {
            close()
            return@withContext AppResult.Failure(AppError.Gatt(connectStatus))
        }

        // One discovery retry: a first-attempt failure to expose fdb3 was
        // observed on hardware (2026-12-09) while later attempts connected.
        var discovered = false
        for (attempt in 1..2) {
            val discovery = CompletableDeferred<Boolean>()
            discoveryWaiter = discovery
            val discoveryStarted = runCatching { newGatt.discoverServices() }.getOrDefault(false)
            log("discoverServices attempt=$attempt started=$discoveryStarted")
            if (!discoveryStarted) {
                discoveryWaiter = null
                break
            }
            discovered = withTimeoutOrNull(10_000) { discovery.await() } ?: false
            discoveryWaiter = null
            log("discovery attempt=$attempt ok=$discovered writeProps=${writeCharacteristic?.properties} notifyProps=${notifyCharacteristic?.properties}")
            if (discovered) break
            delay(800)
        }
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
        log("notifications enabled=$notificationsEnabled")
        if (!notificationsEnabled) {
            close()
            return@withContext AppResult.Failure(AppError.Protocol("The glasses did not confirm notifications."))
        }

        // Await MTU negotiation before the first write: frames are 25 bytes,
        // larger than the default MTU payload (20), so writing during the
        // negotiation can fail or be dropped by the stack.
        val mtuDeferred = CompletableDeferred<Int>()
        mtuWaiter = mtuDeferred
        val mtuStarted = runCatching { newGatt.requestMtu(TransportSpec.TARGET_MTU) }.getOrDefault(false)
        val negotiatedMtu = if (mtuStarted) {
            withTimeoutOrNull(2_500) { mtuDeferred.await() }
        } else {
            null
        }
        mtuWaiter = null
        log("mtu started=$mtuStarted negotiated=$negotiatedMtu")
        assembler.reset()
        // Stock resets hostSeqNum/response state per connection
        // (DeviceCommManager.reset); mirror it instead of continuing
        // sequence numbers from a previous session in this process.
        sequence = 0
        _connected.value = true
        log("connected")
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

        val encoded = FrameCodec.encode(command, payload, sequence, fragmentSize = fragmentPayloadSize)
        sequence = encoded.nextSequence
        log("send cmd=0x${command.toString(16)} payload=${payload.size}B frames=${encoded.frames.size} expectResponse=$expectResponse")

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
        if (message == null) log("timeout cmd=0x${command.toString(16)} after ${timeoutMs}ms")
        pending.remove(command)
        return if (message == null) {
            AppResult.Failure(AppError.Timeout)
        } else {
            AppResult.Success(message)
        }
    }

    /**
     * Ensures the system bond exists (stock `CreateBondOperation` /
     * `BondProfileHelper.bind`): no-op when already bonded, otherwise
     * `createBond()` and wait for the bond-state broadcast.
     */
    suspend fun ensureBond(address: String): AppResult<Unit> = withContext(Dispatchers.IO) {
        val manager = adapter
            ?: return@withContext AppResult.Failure(AppError.BluetoothUnavailable)
        val device = runCatching { manager.getRemoteDevice(address) }.getOrElse {
            return@withContext AppResult.Failure(AppError.DeviceNotFound)
        }
        val initial = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)
        log("ensureBond bondState=$initial")
        if (initial == BluetoothDevice.BOND_BONDED) return@withContext AppResult.Success(Unit)

        val waiter = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                @Suppress("DEPRECATION")
                val changed = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.address ?: return
                if (changed != address) return
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDED -> waiter.complete(true)
                    BluetoothDevice.BOND_NONE -> waiter.complete(false)
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            val started = runCatching { device.createBond() }.getOrDefault(false)
            log("ensureBond createBond started=$started")
            val current = runCatching { device.bondState }.getOrDefault(BluetoothDevice.BOND_NONE)
            if (!started && current != BluetoothDevice.BOND_BONDING) {
                return@withContext AppResult.Failure(AppError.BondRejected)
            }
            val bonded = withTimeoutOrNull(30_000) { waiter.await() } ?: false
            log("ensureBond result bonded=$bonded")
            if (bonded) AppResult.Success(Unit) else AppResult.Failure(AppError.BondRejected)
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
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
        characteristic.writeType = writeType

        val waiter = CompletableDeferred<Int>()
        writeWaiter = waiter

        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                frame,
                writeType,
            )
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = frame
            @Suppress("DEPRECATION")
            if (gatt.writeCharacteristic(characteristic)) BluetoothGatt.GATT_SUCCESS else -1
        }
        if (started != BluetoothGatt.GATT_SUCCESS) {
            writeWaiter = null
            log("writeFrame started status=$started len=${frame.size} type=$writeType")
            return started
        }

        val status = withTimeoutOrNull(2_000) { waiter.await() }
        writeWaiter = null
        log("writeFrame callback status=$status len=${frame.size}")
        return status
    }

    private fun handleNotification(value: ByteArray) {
        log("notify ${value.size}B: ${value.take(48).toByteArray().toHex()}")
        for (message in assembler.offer(value)) {
            log("assembled cmd=0x${message.command.toString(16)} type=${message.type} payload=${message.payload.size}B")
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
            writeType = if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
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
            // Tolerated either way (stock tolerates a refused MTU), but
            // connect() waits for this callback before the first write.
            // Platform order is (mtu, status) — hardware log confirms.
            log("onMtuChanged mtu=$mtu status=$status")
            mtuWaiter?.let { if (!it.isCompleted) it.complete(mtu) }
        }
    }

    private companion object {
        const val MAX_LOG_LINES = 300
    }
}
