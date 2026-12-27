package dev.faceforge.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * The user's own lists: installed faces and favorites, newest first. The watch cannot be asked what is on it, so
 * "installed" means installed with this app. Those faces are kept on the phone, ready to be installed again.
 */
class Library(context: Context) {
    data class Item(val face: GalleryFace, val version: String?)

    private val saved = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, "items").apply { mkdirs() }
    private val oneChange = Mutex()

    private val mutableItems = MutableStateFlow(read("items") { Item(galleryFace(it.getJSONObject("face")), it.optString("version").ifEmpty { null }) })
    private val mutableFavorites = MutableStateFlow(read("favorites", ::galleryFace))
    val items: StateFlow<List<Item>> = mutableItems.asStateFlow()
    val favorites: StateFlow<List<GalleryFace>> = mutableFavorites.asStateFlow()

    fun toggleFavorite(face: GalleryFace) {
        val now = mutableFavorites.value
        val rest = now.filterNot { it.id == face.id }
        mutableFavorites.value = if (rest.size == now.size) listOf(face) + now else rest
        write("favorites", mutableFavorites.value) { it.toJson() }
    }

    suspend fun add(item: Item, zpk: ByteArray, picture: Bitmap?, draft: ByteArray?, /** The face to put it behind, instead of first. */ after: String? = null) = change {
        val id = item.face.id
        zpkFile(id).writeBytes(zpk)
        if (draft == null) draftFile(id).delete() else draftFile(id).writeBytes(draft)
        if (picture == null) pictureFile(id).delete()
        else pictureFile(id).outputStream().use { picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }
        val others = mutableItems.value.filterNot { it.face.id == id }
        val place = others.indexOfFirst { it.face.id == after } + 1
        setItems(others.take(place) + item + others.drop(place))
    }

    suspend fun remove(id: String) = change {
        setItems(mutableItems.value.filterNot { it.face.id == id })
        zpkFile(id).delete()
        pictureFile(id).delete()
        draftFile(id).delete()
    }

    suspend fun zpk(id: String): ByteArray = withContext(Dispatchers.IO) {
        try {
            zpkFile(id).readBytes()
        } catch (e: IOException) {
            throw IOException("This saved face is missing.", e)
        }
    }

    /** What the editor needs, for a face made in this app since build 25. */
    suspend fun draft(id: String): ByteArray? = withContext(Dispatchers.IO) { draftFile(id).takeIf { it.exists() }?.readBytes() }

    suspend fun picture(id: String): Bitmap? = withContext(Dispatchers.IO) {
        pictureFile(id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    }

    private suspend fun change(block: () -> Unit) = oneChange.withLock { withContext(Dispatchers.IO) { block() } }

    private fun setItems(items: List<Item>) {
        mutableItems.value = items
        write("items", items) { JSONObject().put("face", it.face.toJson()).put("version", it.version) }
    }

    private fun zpkFile(id: String) = File(folder, "$id.zpk")
    private fun draftFile(id: String) = File(folder, "$id.json")
    private fun pictureFile(id: String) = File(folder, "$id.webp")

    private fun <T> read(name: String, parse: (JSONObject) -> T): List<T> {
        val list = JSONArray(saved.getString(name, null) ?: return emptyList())
        return (0 until list.length()).map { parse(list.getJSONObject(it)) }
    }

    private fun <T> write(name: String, list: List<T>, toJson: (T) -> JSONObject) =
        saved.edit { putString(name, JSONArray(list.map(toJson)).toString()) }
}
