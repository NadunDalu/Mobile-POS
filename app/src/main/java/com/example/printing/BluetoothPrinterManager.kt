package com.example.printing

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.UUID

data class BtPrinterDevice(
    val name: String,
    val address: String,
    val isBonded: Boolean
)

class BluetoothPrinterManager(private val context: Context) {

    // Standard Bluetooth Serial Port Profile (SPP) UUID used by thermal printers
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    }

    private val _discoveredDevices = MutableStateFlow<List<BtPrinterDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<BtPrinterDevice>> = _discoveredDevices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private var receiverRegistered = false

    private val discoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                    device?.let { dev ->
                        if (!hasConnectPermission()) return
                        val address = dev.address ?: return
                        val name = dev.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Printer ($address)"
                        val entry = BtPrinterDevice(
                            name = name,
                            address = address,
                            isBonded = dev.bondState == BluetoothDevice.BOND_BONDED
                        )
                        val current = _discoveredDevices.value.toMutableList()
                        if (current.none { it.address == address }) {
                            current.add(entry)
                            _discoveredDevices.value = current
                        }
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                }
            }
        }
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    fun hasAllPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun isBluetoothAvailable(): Boolean = bluetoothAdapter != null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun loadPairedDevices(): List<BtPrinterDevice> {
        if (!hasConnectPermission()) return emptyList()
        val adapter = bluetoothAdapter ?: return emptyList()
        val bonded = adapter.bondedDevices.orEmpty().map { dev ->
            BtPrinterDevice(
                name = dev.name?.takeIf { it.isNotBlank() } ?: "Paired Device",
                address = dev.address,
                isBonded = true
            )
        }
        val existingUnbonded = _discoveredDevices.value.filter { item ->
            bonded.none { it.address == item.address }
        }
        _discoveredDevices.value = bonded + existingUnbonded
        return _discoveredDevices.value
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Result<Unit> {
        val adapter = bluetoothAdapter
            ?: return Result.failure(IllegalStateException("Bluetooth hardware is not available on this device."))
        if (!adapter.isEnabled) {
            return Result.failure(IllegalStateException("Please turn on Bluetooth first."))
        }
        if (!hasAllPermissions()) {
            return Result.failure(SecurityException("Bluetooth permissions are required to scan for printers."))
        }

        loadPairedDevices()
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            ContextCompat.registerReceiver(
                context,
                discoveryReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
        if (adapter.isDiscovering) {
            adapter.cancelDiscovery()
        }
        val started = adapter.startDiscovery()
        _isScanning.value = started
        return if (started) Result.success(Unit)
        else Result.failure(IllegalStateException("Unable to start Bluetooth discovery."))
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        try {
            if (hasAllPermissions() && bluetoothAdapter?.isDiscovering == true) {
                bluetoothAdapter?.cancelDiscovery()
            }
        } catch (_: Exception) {
        }
        _isScanning.value = false
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(discoveryReceiver)
            } catch (_: Exception) {
            }
            receiverRegistered = false
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun printBytes(deviceAddress: String, payload: ByteArray): Result<Unit> = withContext(Dispatchers.IO) {
        if (deviceAddress.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No printer selected. Configure a Bluetooth printer in Settings."))
        }
        val adapter = bluetoothAdapter
            ?: return@withContext Result.failure(IllegalStateException("Bluetooth is not supported on this device."))
        if (!adapter.isEnabled) {
            return@withContext Result.failure(IllegalStateException("Bluetooth is turned off."))
        }
        if (!hasConnectPermission()) {
            return@withContext Result.failure(SecurityException("Bluetooth connect permission not granted."))
        }

        return@withContext try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
            val device = adapter.getRemoteDevice(deviceAddress)
            val socket = device.createRfcommSocketToServiceRecord(sppUuid)
            socket.use { rfcomm ->
                rfcomm.connect()
                rfcomm.outputStream.use { stream ->
                    stream.write(payload)
                    stream.flush()
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Print failed: ${e.localizedMessage ?: "Printer unreachable"}"))
        }
    }
}
