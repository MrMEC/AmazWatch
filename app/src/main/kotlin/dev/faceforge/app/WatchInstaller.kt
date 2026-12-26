package dev.faceforge.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import dev.faceforge.core.FaceTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Sends a face straight to the watch. Zepp stays connected: Android lets several apps use one Bluetooth
 * connection, and Zepp's sign-in on that connection covers the transfer.
 */
@SuppressLint("MissingPermission") // the screen asks for BLUETOOTH_CONNECT first
class WatchInstaller(private val context: Context, private val watchName: String) {

    suspend fun install(deviceZip: ByteArray, onProgress: (Float) -> Unit) = runInterruptible(Dispatchers.IO) {
        val manager = context.getSystemService(BluetoothManager::class.java)
        if (manager?.adapter?.isEnabled != true) throw IOException("Turn on Bluetooth and try again.")
        val watches = (manager.getConnectedDevices(BluetoothProfile.GATT) + manager.adapter.bondedDevices)
            .distinctBy { it.address }
            .filter { it.name?.contains(watchName, ignoreCase = true) == true && it.type != BluetoothDevice.DEVICE_TYPE_CLASSIC }
        if (watches.isEmpty()) throw IOException("No $watchName found. Open Zepp, wait until the watch is connected, then try again.")

        var problem: IOException? = null
        for (watch in watches) { // the watch can be listed twice, once for phone calls
            val connection = Connection(watch)
            try {
                connection.open()
            } catch (e: IOException) {
                problem = e
                connection.close()
                continue
            }
            try {
                FaceTransfer(connection).send(deviceZip, onProgress)
                return@runInterruptible
            } finally {
                connection.close()
            }
        }
        throw problem!!
    }

    private inner class Connection(private val watch: BluetoothDevice) : BluetoothGattCallback(), FaceTransfer.Link {
        private val events = LinkedBlockingQueue<Pair<String, Int>>()
        private val replies = LinkedBlockingQueue<ByteArray>()
        private var gatt: BluetoothGatt? = null
        private lateinit var control: BluetoothGattCharacteristic
        private lateinit var data: BluetoothGattCharacteristic
        @Volatile private var lost = false
        override var packetSize = 20
            private set

        fun open() {
            val gatt = watch.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE) ?: throw IOException("Bluetooth is not available.")
            this.gatt = gatt
            await(CONNECTED, 20, "Could not connect to the watch. Keep it close, check that Zepp shows it as connected, and try again.")
            if (gatt.requestMtu(247)) runCatching { await(MTU, 5, "") }
            gatt.discoverServices()
            await(SERVICES, 20, "The watch did not list its Bluetooth services.")
            val service = gatt.getService(uuid("1530"))
            control = service?.getCharacteristic(uuid("1531")) ?: throw IOException("This watch does not offer direct installs.")
            data = service.getCharacteristic(uuid("1532")) ?: throw IOException("This watch does not offer direct installs.")
            gatt.setCharacteristicNotification(control, true)
            control.getDescriptor(NOTIFY)?.let { descriptor ->
                retry { gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
                await(DESCRIPTOR, 10, "The watch did not allow the transfer.")
            }
            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        }

        fun close() {
            // Closes only this app's use of the connection. Zepp keeps its own.
            gatt?.disconnect()
            gatt?.close()
        }

        override fun command(bytes: ByteArray) = write(control, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        override fun data(bytes: ByteArray) = write(data, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        override fun reply(): ByteArray {
            repeat(60) {
                replies.poll(1, TimeUnit.SECONDS)?.let { return it }
                if (lost) throw IOException(LOST)
            }
            throw IOException("The watch stopped answering. Open Zepp, wait until the watch is connected, then try again.")
        }

        private fun write(to: BluetoothGattCharacteristic, bytes: ByteArray, type: Int) {
            retry { gatt!!.writeCharacteristic(to, bytes, type) }
            await(WRITTEN, 15, "The watch did not accept the data.")
        }

        /** Android allows one request at a time, so a busy answer only means "in a moment". */
        private fun retry(request: () -> Int) {
            var code = BluetoothStatusCodes.ERROR_UNKNOWN
            repeat(200) {
                if (lost) throw IOException(LOST)
                code = request()
                if (code == BluetoothStatusCodes.SUCCESS) return
                Thread.sleep(25)
            }
            throw IOException("Bluetooth is busy (code $code). Try again in a moment.")
        }

        private fun await(event: String, seconds: Int, problem: String) {
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds.toLong())
            while (true) {
                val (name, status) = events.poll(end - System.nanoTime(), TimeUnit.NANOSECONDS) ?: throw IOException(problem)
                if (name == GONE) throw IOException(if (event == CONNECTED) problem else LOST)
                if (name != event) continue
                if (status != BluetoothGatt.GATT_SUCCESS) throw IOException("$problem (code $status)")
                return
            }
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) events += CONNECTED to status
            if (newState == BluetoothProfile.STATE_DISCONNECTED) { lost = true; events += GONE to status }
        }
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) packetSize = (mtu - 3).coerceIn(20, 244)
            events += MTU to status
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) { events += SERVICES to status }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) { events += DESCRIPTOR to status }
        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) { events += WRITTEN to status }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == control.uuid) replies += value
        }
    }

    private companion object {
        const val CONNECTED = "connected"
        const val GONE = "gone"
        const val MTU = "mtu"
        const val SERVICES = "services"
        const val DESCRIPTOR = "descriptor"
        const val WRITTEN = "written"
        const val LOST = "The Bluetooth connection to the watch was lost. Keep the watch close and try again."
        val NOTIFY: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        fun uuid(short: String): UUID = UUID.fromString("0000$short-0000-3512-2118-0009af100700")
    }
}
