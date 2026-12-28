package dev.faceforge.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.faceforge.core.ZpkPackager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * A face made by someone else. Those in gallery/catalog.json are stored in this project's repository. Those in
 * gallery/links.json stay on the site they were shared on, and the phone fetches one when its user picks it.
 */
data class GalleryFace(
    val id: String,
    val name: String,
    val author: String,
    val license: String?,
    /** The author's own page. */
    val source: String,
    val sha256: String?,
    /** Downloads on the author's page, the main one first. Empty for a stored face. */
    val versions: List<Version> = emptyList(),
) {
    data class Version(val name: String, val url: String)

    val isLink get() = versions.isNotEmpty()

    /** The gallery holds the file itself. */
    val isStored get() = sha256 != null

    /** The line under the name. */
    val credit get() = author.ifEmpty { if (isMade) "Made by you" else "From your phone" }

    /** Made in this app from a screenshot. */
    val isMade get() = id.startsWith(MADE)

    /** Other makers' faces are not uploaded anywhere: putting copies online is up to them. An edited copy names its maker too. */
    val mayGoOnline get() = license != null || isMade && author.isEmpty()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("author", author).put("license", license)
        .put("source", source).put("sha256", sha256).apply {
            if (isLink) put("versions", JSONArray(versions.map { JSONObject().put("name", it.name).put("url", it.url) }))
        }

    companion object {
        const val MADE = "made-"
        const val COPY = "copy-"
    }
}

fun galleryFace(json: JSONObject): GalleryFace {
    val versions = json.optJSONArray("versions")?.let { list ->
        (0 until list.length()).map { list.getJSONObject(it) }.map { GalleryFace.Version(it.getString("name"), it.getString("url")) }
    }
    return GalleryFace(
        json.getString("id"), json.getString("name"), json.getString("author"), json.optString("license").ifEmpty { null },
        json.getString("source"), json.optString("sha256").ifEmpty { null }, versions.orEmpty(),
    )
}

/** Reads the gallery from the repository, so new faces show up without a new version of the app. */
class Gallery(context: Context) {
    private val folder = File(context.cacheDir, "gallery").apply { mkdirs() }
    private val onePage = Mutex()
    private val asked = mutableSetOf<String>()

    /** The newest list, or the last one seen when there is no connection. */
    suspend fun faces(): List<GalleryFace> = coroutineScope {
        val links = async { runCatching { list("links.json") }.getOrDefault(emptyList()) } // the rest works without them
        list("catalog.json") + links.await()
    }

    private suspend fun list(name: String): List<GalleryFace> = withContext(Dispatchers.IO) {
        val saved = File(folder, name)
        try {
            val text = patiently { download(name) }
            parse(String(text)).also { saved.writeBytes(text) }
        } catch (e: IOException) {
            if (!saved.exists()) throw IOException("Couldn't load the gallery. Check your connection.", e)
            parse(saved.readText())
        }
    }

    /** A phone that just woke up or changed networks often fails once and works a moment later. */
    private suspend fun <T> patiently(attempt: () -> T): T {
        for (pause in listOf(1_000L, 3_000L)) {
            try { return attempt() } catch (e: IOException) { delay(pause) }
        }
        return attempt()
    }

    suspend fun preview(face: GalleryFace): Bitmap? = withContext(Dispatchers.IO) {
        val saved = File(folder, "${face.sha256 ?: face.id}.webp") // a new version of a face gets a new picture
        try {
            if (saved.exists()) return@withContext BitmapFactory.decodeFile(saved.path)
            if (face.isLink) return@withContext pagePicture(face)?.also { picture ->
                saved.outputStream().use { picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
            }
            val bytes = download("previews/${face.id}.webp")
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { saved.writeBytes(bytes) }
        } catch (e: IOException) {
            null
        }
    }

    suspend fun avatar(face: GalleryFace): Bitmap? = withContext(Dispatchers.IO) {
        val login = Regex("https://github\\.com/([\\w-]+)/.*").matchEntire(face.source)?.groupValues?.get(1) ?: return@withContext null
        val saved = File(folder, "maker-$login.png")
        try {
            val bytes = if (saved.exists()) saved.readBytes() else fetch("https://github.com/$login.png?size=80", 1_000_000).also(saved::writeBytes)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: IOException) {
            null
        }
    }

    /** The picture a page offers for links to it. One page at a time and never twice, to go easy on the site. */
    private suspend fun pagePicture(face: GalleryFace): Bitmap? = onePage.withLock {
        if (!asked.add(face.id)) return@withLock null
        val page = String(fetch(face.source, 2_000_000))
        val tag = Regex("<meta[^>]*og:image[\"'][^>]*>").find(page)?.value ?: return@withLock null
        val address = Regex("content=[\"']([^\"']+)[\"']").find(tag)?.groupValues?.get(1)?.replace("&amp;", "&") ?: return@withLock null
        val bytes = fetch(URL(URL(face.source), address).toString(), 10_000_000)
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withLock null
        val scale = 320f / maxOf(picture.width, picture.height)
        if (scale >= 1f) picture
        else Bitmap.createScaledBitmap(picture, (picture.width * scale).toInt().coerceAtLeast(1), (picture.height * scale).toInt().coerceAtLeast(1), true)
    }

    /** A linked face as its page serves it. */
    suspend fun linked(face: GalleryFace, version: GalleryFace.Version): ZpkPackager.Packages = withContext(Dispatchers.IO) {
        val bytes = try {
            fetch(version.url, 40_000_000)
        } catch (e: IOException) {
            throw IOException("Could not download ${face.name} from its page (${e.message}).", e)
        }
        if (String(bytes, 0, minOf(bytes.size, 200)).trimStart().startsWith("<")) {
            throw IOException("The site blocked this download. Get it from its page instead.")
        }
        ZpkPackager.open(bytes)
    }

    /** The .zpk, only if it is exactly the file the list promises. */
    suspend fun zpk(face: GalleryFace): ByteArray = withContext(Dispatchers.IO) {
        val bytes = try {
            download("faces/${face.id}.zpk")
        } catch (e: IOException) {
            throw IOException("Couldn't download ${face.name}. Check your connection.", e)
        }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (sha256 != face.sha256) throw IOException("${face.name} has just changed. Go back, open the gallery again and retry.")
        bytes
    }

    private fun parse(text: String): List<GalleryFace> {
        val list = JSONObject(text).getJSONArray("faces")
        return (0 until list.length()).map { galleryFace(list.getJSONObject(it)) }
    }

    private fun download(path: String) = fetch("https://$HOST/$path", 40_000_000)

    companion object {
        private const val HOST = "raw.githubusercontent.com/MrMEC/AmazWatch/${BuildConfig.GALLERY_BRANCH}/gallery"

        /** Text for a QR code that lets Zepp download the face itself. */
        fun onlineLink(face: GalleryFace) = "zpkd1://$HOST/faces/${face.id}.zpk"
    }
}

/** Downloads a file of at most [limit] bytes. */
fun fetch(address: String, limit: Int): ByteArray {
    if (!address.startsWith("https://")) throw IOException("The address is not secure")
    val connection = URL(address).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.setRequestProperty("User-Agent", "AmazWatch")
        if (connection.responseCode in listOf(400, 404)) throw FileNotFoundException("The server answered ${connection.responseCode}")
        if (connection.responseCode != 200) throw IOException("The server answered ${connection.responseCode}")
        val bytes = connection.inputStream.use { it.readNBytes(limit + 1) }
        if (bytes.size > limit) throw IOException("The file is too large")
        return bytes
    } finally {
        connection.disconnect()
    }
}
