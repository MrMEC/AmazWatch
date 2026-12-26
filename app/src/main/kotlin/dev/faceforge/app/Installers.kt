package dev.faceforge.app

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val GADGETBRIDGE = "nodomain.freeyourgadget.gadgetbridge"

/** Writes a file other apps may read, and returns its content:// address. */
fun exportFile(context: Context, name: String, bytes: ByteArray): Uri {
    val directory = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(directory, name)
    file.writeBytes(bytes)
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

fun shareFile(context: Context, uri: Uri, mime: String) {
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Save or share"))
}

/**
 * Hands device.zip to Gadgetbridge, which already speaks the Zepp OS Bluetooth protocol.
 * Returns false when Gadgetbridge is not installed.
 */
fun openInGadgetbridge(context: Context, deviceZip: Uri): Boolean {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(deviceZip, "application/zip")
        .setPackage(GADGETBRIDGE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return try {
        context.startActivity(view)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

/**
 * Backup for Zepp versions that refuse a link to this phone: a public file host that needs no account
 * and deletes the file after a week. Returns the text to put in the QR code.
 */
suspend fun uploadTemporarily(zpk: ByteArray): String = withContext(Dispatchers.IO) {
    val boundary = "amazwatch-${System.currentTimeMillis()}"
    val connection = URL("https://tmpfile.link/api/upload").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.doOutput = true
        connection.setRequestProperty("User-Agent", "AmazWatch")
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.outputStream.use { out ->
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"face.zpk\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
            out.write(zpk)
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        if (connection.responseCode != 200) throw IOException("The file host refused the upload (${connection.responseCode}). Try again later.")
        val link = JSONObject(connection.inputStream.bufferedReader().readText()).optString("downloadLink")
        if (!Regex("""https://[\w.-]+/[\w./-]+\.zpk""").matches(link)) throw IOException("The file host sent an unexpected answer. Try again later.")
        "zpkd1://" + link.removePrefix("https://")
    } finally {
        connection.disconnect()
    }
}

/** False when Zepp is not installed. */
fun openZepp(context: Context): Boolean {
    val launch = context.packageManager.getLaunchIntentForPackage("com.huami.watch.hmwatchmanager") ?: return false
    context.startActivity(launch)
    return true
}

/** False when nothing on the phone can open a web page. */
fun openPage(context: Context, address: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    true
} catch (e: ActivityNotFoundException) {
    false
}

fun qrBitmap(text: String, size: Int = 900): Bitmap {
    val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 3))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** Saves the QR to the gallery so Zepp's scanner can open it, replacing older ones that no longer work. */
fun saveToGallery(context: Context, bitmap: Bitmap) {
    val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val resolver = context.contentResolver
    runCatching {
        resolver.delete(
            images, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
            arrayOf(context.packageName, "amazwatch-qr-%"),
        )
    }
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "amazwatch-qr-${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AmazWatch")
    }
    val uri = resolver.insert(images, values) ?: throw IOException("Could not create the picture")
    resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ?: throw IOException("Could not write the picture")
}
