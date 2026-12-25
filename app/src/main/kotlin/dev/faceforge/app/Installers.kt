package dev.faceforge.app

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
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
 * Zepp Developer Mode installs from a QR code holding `zpkd1://host/path.zpk`. Zepp swaps the
 * scheme for https and downloads the file, so it needs a public web address: a phone-local
 * server will not do. This uploads the package to a public GitHub repository you own.
 */
class GitHubPublisher(private val repository: String, private val token: String) {

    /** Returns the text to put in the QR code. */
    suspend fun publish(fileName: String, zpk: ByteArray): String = withContext(Dispatchers.IO) {
        require(Regex("""[\w.-]+/[\w.-]+""").matches(repository)) { "Write the repository as owner/name" }
        val connection = URL("https://api.github.com/repos/$repository/contents/faces/$fileName")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "PUT"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val body = JSONObject().put("message", "Add $fileName").put("branch", BRANCH)
                .put("content", Base64.encodeToString(zpk, Base64.NO_WRAP))
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            when (val code = connection.responseCode) {
                200, 201 -> Unit
                401, 403 -> throw IOException("GitHub refused the token. It needs Contents: read and write on this repository.")
                404 -> throw IOException("GitHub cannot find $repository, or its '$BRANCH' branch, with this token")
                else -> throw IOException("GitHub upload failed ($code)")
            }
            val download = JSONObject(connection.inputStream.bufferedReader().readText())
                .getJSONObject("content").getString("download_url")
            // Private repositories return a link with an expiring token, which Zepp cannot use.
            if ("token=" in download) throw IOException("$repository is private. Zepp can only download from a public repository.")
            if (!download.startsWith("https://raw.githubusercontent.com/")) throw IOException("GitHub returned an unexpected address")
            "zpkd1://" + download.removePrefix("https://")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Faces stay off `main`, so `main` can be locked against the token used here. */
        const val BRANCH = "faces"
    }
}

fun qrBitmap(text: String, size: Int = 900): Bitmap {
    val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 3))
    val pixels = IntArray(size * size) { if (bits.get(it % size, it / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

/** Saves the QR to the gallery so Zepp's scanner can open it on the same phone. */
fun saveToGallery(context: Context, bitmap: Bitmap, name: String) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/AmazWatch")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Could not create the picture")
    context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ?: throw IOException("Could not write the picture")
}
