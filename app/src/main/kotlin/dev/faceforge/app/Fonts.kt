package dev.faceforge.app

import android.content.Context
import android.graphics.Typeface
import dev.faceforge.core.FontMatcher
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.ShapeReader
import dev.faceforge.core.TextElement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/** Open source fonts for new faces: finds the closest one and downloads it once, from Google Fonts or this project. */
class Fonts(private val context: Context) {
    private val folder = File(context.filesDir, "fonts").apply { mkdirs() }
    private val loaded = mutableMapOf<String, Typeface>()
    private val matcher by lazy { FontMatcher(context.assets.open("fonts.bin")) }

    /** Reads values by their shape. */
    suspend fun read(image: RgbaImage) = withContext(Dispatchers.Default) { ShapeReader(matcher).read(image) }

    suspend fun match(image: RgbaImage, texts: List<TextElement>): List<TextElement> = withContext(Dispatchers.Default) { matcher.match(image, texts) }

    /** Null until [load] has fetched it. */
    fun typeface(name: String): Typeface? = loaded[name]
    fun file(name: String) = File(folder, "$name.ttf")

    suspend fun load(name: String) = withContext(Dispatchers.IO) {
        if (name in loaded) return@withContext
        val file = file(name)
        if (!file.exists()) {
            val bytes = try { fetch(address(name), 5_000_000) } catch (e: IOException) {
                throw IOException("Couldn't download the font ${fontLabel(name)}. Check your connection or pick another font.", e)
            }
            val partial = File(folder, "partial").apply { writeBytes(bytes) }
            partial.renameTo(file) // never leaves half a font behind
        }
        loaded[name] = try { Typeface.Builder(file).build() } catch (e: RuntimeException) { null } ?: run {
            file.delete()
            throw IOException("The font ${fontLabel(name)} doesn't work. Pick another font.")
        }
    }

    private fun address(name: String): String {
        val (family, weight) = name.split('@').takeIf { it.size == 2 } ?: return "https://$OWN_FONTS/$name.ttf"
        // Google sends only the characters a face needs, a few kilobytes.
        val characters = URLEncoder.encode("0123456789:.%°-ABCDEFGHIJKLMNOPQRSTUVWXYZ", "UTF-8")
        val css = String(fetch("https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}:wght@$weight&text=$characters", 100_000))
        return Regex("""url\((https://fonts\.gstatic\.com/[^)]+)\) format\('truetype'\)""").find(css)?.groupValues?.get(1)
            ?: throw IOException("No usable font file")
    }

    private companion object {
        const val OWN_FONTS = "raw.githubusercontent.com/MrMEC/AmazWatch/${BuildConfig.GALLERY_BRANCH}/fonts"
    }
}

/** "Chakra Petch@700" as people write it. */
fun fontLabel(name: String): String {
    val family = name.substringBefore('@')
    return when (name.substringAfter('@', "")) {
        "300" -> "$family Light"
        "700" -> "$family Bold"
        else -> family.replace('-', ' ')
    }
}
