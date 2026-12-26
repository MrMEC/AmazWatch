package dev.faceforge.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A face made by someone else, listed in gallery/catalog.json of this project's repository. */
data class GalleryFace(
    val id: String,
    val name: String,
    val author: String,
    val license: String,
    /** The author's own page, which also holds the source code. */
    val source: String,
    val sha256: String,
)

/** Reads the gallery from the repository, so new faces show up without a new version of the app. */
class Gallery(context: Context) {
    private val folder = File(context.cacheDir, "gallery").apply { mkdirs() }

    /** The newest list, or the last one seen when there is no connection. */
    suspend fun faces(): List<GalleryFace> = withContext(Dispatchers.IO) {
        val saved = File(folder, "catalog.json")
        try {
            val text = download("catalog.json")
            parse(String(text)).also { saved.writeBytes(text) }
        } catch (e: IOException) {
            if (!saved.exists()) throw IOException("Could not load the gallery. Check your internet connection.", e)
            parse(saved.readText())
        }
    }

    suspend fun preview(face: GalleryFace): Bitmap? = withContext(Dispatchers.IO) {
        val saved = File(folder, "${face.sha256}.webp") // a new version of a face gets a new picture
        try {
            val bytes = if (saved.exists()) saved.readBytes() else download("previews/${face.id}.webp")
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { if (!saved.exists()) saved.writeBytes(bytes) }
        } catch (e: IOException) {
            null
        }
    }

    /** The .zpk, only if it is exactly the file the list promises. */
    suspend fun zpk(face: GalleryFace): ByteArray = withContext(Dispatchers.IO) {
        val bytes = try {
            download("faces/${face.id}.zpk")
        } catch (e: IOException) {
            throw IOException("Could not download ${face.name}. Check your internet connection.", e)
        }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (sha256 != face.sha256) throw IOException("${face.name} has just changed. Go back, open the gallery again and retry.")
        bytes
    }

    private fun parse(text: String): List<GalleryFace> {
        val list = JSONObject(text).getJSONArray("faces")
        return (0 until list.length()).map { list.getJSONObject(it) }.map {
            GalleryFace(
                it.getString("id"), it.getString("name"), it.getString("author"), it.getString("license"),
                it.getString("source"), it.getString("sha256"),
            )
        }
    }

    private fun download(path: String): ByteArray {
        val connection = URL("https://$HOST/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            if (connection.responseCode != 200) throw IOException("The server answered ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val HOST = "raw.githubusercontent.com/MrMEC/AmazWatch/${BuildConfig.GALLERY_BRANCH}/gallery"

        /** Text for a QR code that lets Zepp download the face itself. */
        fun onlineLink(face: GalleryFace) = "zpkd1://$HOST/faces/${face.id}.zpk"
    }
}
