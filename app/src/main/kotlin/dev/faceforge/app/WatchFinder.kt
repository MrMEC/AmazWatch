package dev.faceforge.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Finds the watch. It deliberately does not open a GATT connection: a watch that Zepp or
 * Gadgetbridge is using is already connected, and a second client would only fight with it.
 * The README explains what a direct transport would have to do.
 */
class WatchFinder(private val context: Context) {

    sealed interface Result {
        data class Found(val name: String, val address: String, val paired: Boolean) : Result
        data object NotFound : Result
        data object BluetoothOff : Result
        data object PermissionMissing : Result
        data class ScanFailed(val code: Int) : Result
    }

    fun hasPermissions(): Boolean =
        PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    @SuppressLint("MissingPermission") // checked by hasPermissions()
    suspend fun find(): Result {
        if (!hasPermissions()) return Result.PermissionMissing
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) return Result.BluetoothOff
        return try {
            // A paired watch usually stops advertising, so look at the paired list first.
            adapter.bondedDevices.firstOrNull { matches(it.name) }
                ?.let { return Result.Found(it.name, it.address, paired = true) }
            val scanner = adapter.bluetoothLeScanner ?: return Result.BluetoothOff
            withTimeoutOrNull(SCAN_MILLIS) {
                suspendCancellableCoroutine { continuation ->
                    val callback = object : ScanCallback() {
                        override fun onScanResult(callbackType: Int, result: ScanResult) {
                            val name = result.scanRecord?.deviceName ?: result.device.name
                            if (matches(name) && continuation.isActive) {
                                scanner.stopScan(this)
                                continuation.resume(Result.Found(name!!, result.device.address, paired = false))
                            }
                        }

                        override fun onScanFailed(errorCode: Int) {
                            if (continuation.isActive) continuation.resume(Result.ScanFailed(errorCode))
                        }
                    }
                    val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
                    scanner.startScan(emptyList(), settings, callback)
                    continuation.invokeOnCancellation { runCatching { scanner.stopScan(callback) } }
                }
            } ?: Result.NotFound
        } catch (e: SecurityException) {
            Result.PermissionMissing // revoked while we were scanning
        }
    }

    /** VERIFY: the advertised name can change with firmware. The Square model is excluded on purpose. */
    private fun matches(name: String?): Boolean =
        name != null && name.contains("Active 2", ignoreCase = true) && !name.contains("Square", ignoreCase = true)

    companion object {
        private const val SCAN_MILLIS = 12_000L
        val PERMISSIONS = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    }
}
