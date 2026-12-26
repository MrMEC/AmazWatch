package dev.faceforge.core

import java.io.IOException
import java.util.zip.CRC32
import kotlin.math.min

/**
 * The conversation that puts a watch face on a Zepp OS watch over Bluetooth.
 *
 * No key is involved: the watch accepts it while the Zepp app holds the signed-in connection, which
 * Android shares between apps. Every reply is `10 command status ...`, and all numbers are little endian.
 */
class FaceTransfer(private val link: Link) {
    /** Blocking access to the two characteristics. Calls throw [IOException] when the watch goes quiet. */
    interface Link {
        val packetSize: Int
        fun command(bytes: ByteArray)
        fun data(bytes: ByteArray)
        fun reply(): ByteArray
    }

    /** [deviceZip] is the device part of the package, not the whole .zpk. */
    fun send(deviceZip: ByteArray, onProgress: (Float) -> Unit = {}) {
        val size = deviceZip.size
        link.command(byteArrayOf(PARAMETERS))
        val parameters = expect(PARAMETERS)
        val chunk = if (parameters.size >= 6) number(parameters, 4, 2) else 0
        if (chunk <= 0) throw IOException("The watch sent an unexpected answer (${hex(parameters)}).")

        val crc = CRC32().apply { update(deviceZip) }.value.toInt()
        link.command(byteArrayOf(INFO, WATCHFACE) + bytes(size, 4) + bytes(crc, 4) + bytes(chunk, 2) + byteArrayOf(0, -1))
        expect(INFO)
        link.command(byteArrayOf(START, 1))
        expect(START)

        var offset = 0
        var stalls = 0
        while (offset < size) {
            val end = min(offset + chunk, size)
            for (from in offset until end step link.packetSize) {
                link.data(deviceZip.copyOfRange(from, min(from + link.packetSize, end)))
            }
            // The watch says where to continue, which can be earlier if it missed something.
            val answer = expect(PROGRESS)
            val next = number(answer, 2, 4)
            if (next !in 0..size) throw IOException("The watch sent an unexpected answer (${hex(answer)}).")
            if (next <= offset && ++stalls > 3) throw IOException("The transfer stopped making progress.")
            offset = next
            onProgress(offset.toFloat() / size)
        }
        link.command(byteArrayOf(COMPLETE))
        expect(COMPLETE)
        link.command(byteArrayOf(FINALIZE))
        expect(FINALIZE)
    }

    private fun expect(command: Byte): ByteArray {
        repeat(20) {
            val reply = link.reply()
            if (reply.size < 3 || reply[0] != RESPONSE || reply[1] != command) return@repeat // meant for something else
            if (command == PROGRESS && reply.size >= 6) return reply
            if (reply[2] == SUCCESS) return reply
            throw IOException(
                when {
                    command == INFO && reply[2] == LOW_BATTERY -> "The watch battery is too low. Charge it and try again."
                    command == START && reply[2] == NO_SPACE -> "The watch is full. Delete a watch face and try again."
                    else -> "The watch refused the face (${hex(reply)})."
                },
            )
        }
        throw IOException("The watch did not answer.")
    }

    private companion object {
        const val RESPONSE: Byte = 0x10
        const val SUCCESS: Byte = 0x01
        const val LOW_BATTERY: Byte = 0x22
        const val NO_SPACE: Byte = 0x47
        const val WATCHFACE: Byte = 0x08
        const val PARAMETERS = 0xD0.toByte()
        const val INFO = 0xD2.toByte()
        const val START = 0xD3.toByte()
        const val PROGRESS = 0xD4.toByte()
        const val COMPLETE = 0xD5.toByte()
        const val FINALIZE = 0xD6.toByte()

        fun bytes(value: Int, count: Int) = ByteArray(count) { (value ushr (8 * it)).toByte() }
        fun number(from: ByteArray, at: Int, count: Int) = (0 until count).fold(0) { n, i -> n or ((from[at + i].toInt() and 0xFF) shl (8 * i)) }
        fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02x".format(it) }
    }
}
