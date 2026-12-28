package dev.faceforge.app

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import dev.faceforge.core.FontFile
import dev.faceforge.core.FontMatcher
import dev.faceforge.core.RgbaImage
import dev.faceforge.core.ShapeReader
import dev.faceforge.core.TextElement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

/** Read well on screens. They come with the app, in assets/appfonts, except [ROBOTO]. */
val APP_FONTS = listOf(ROBOTO, "Inter", "Open Sans", "Atkinson Hyperlegible", "Lexend", "Nunito", "Montserrat", "Rubik", "Oswald", "Orbitron", "Lora", "JetBrains Mono")

/** For values on watch faces, in assets/watchfonts. */
val WATCH_FONTS = listOf(
    "Orbitron@700", "Oswald@700", "Bebas Neue@400", "Rajdhani@700", "Teko@700", "Chakra Petch@700", "Exo 2@700", "Quantico@700", "Audiowide@400", "Michroma@400",
    "Russo One@400", "Anton@400", "Montserrat@300", "Poiret One@400", "Bodoni Moda@700", "Righteous@400", "Share Tech Mono@400", "VT323@400", "Press Start 2P@400",
)

const val ROBOTO = "Roboto"

/** Ends the name of a font from the user's own file, where others have their weight. */
private const val OWN = "@own"

/**
 * The fonts of the app and of new faces. A name is one of [APP_FONTS], "Family@weight", or a file in this project's fonts folder.
 * For faces it finds the closest one to a picture and downloads it once, from Google Fonts or this project, unless it comes with the app.
 */
class Fonts(private val context: Context) {
    // Those of build 49 and earlier lack most signs and accented letters.
    private val folder = File(context.filesDir, "fonts3").apply { mkdirs(); listOf("fonts", "fonts2").forEach { File(context.filesDir, it).deleteRecursively() } }
    private val ownFolder = File(context.filesDir, "ownfonts").apply { mkdirs() }
    private val loaded = ConcurrentHashMap<String, Typeface>()
    private val families = ConcurrentHashMap<String, FontFamily>()
    private val mutableOwn = MutableStateFlow(ownNames())
    /** From files that the user added. */
    val own: StateFlow<List<String>> = mutableOwn.asStateFlow()
    private val matcher by lazy { FontMatcher(context.assets.open("fonts.bin")) }

    /** Reads values by their shape. */
    suspend fun read(image: RgbaImage) = withContext(Dispatchers.Default) { ShapeReader(matcher).read(image) }

    suspend fun match(image: RgbaImage, texts: List<TextElement>): List<TextElement> = withContext(Dispatchers.Default) { matcher.match(image, texts) }

    /** Null until [load] has fetched it. */
    fun typeface(name: String): Typeface? = loaded[name]
    private fun file(name: String) = if (name.endsWith(OWN)) File(ownFolder, name.removeSuffix(OWN) + ".ttf") else File(folder, "$name.ttf")
    private fun ownNames() = ownFolder.list().orEmpty().filter { it.endsWith(".ttf") }.map { it.removeSuffix(".ttf") + OWN }.sortedBy { it.lowercase() }

    fun copy(name: String, to: File) {
        val from = if (name in WATCH_FONTS) context.assets.open("watchfonts/$name.ttf") else file(name).inputStream()
        from.use { input -> to.outputStream().use { input.copyTo(it) } }
    }

    /** To write with in the app. Null for a font that would first have to be downloaded. */
    fun family(name: String): FontFamily? = families[name] ?: made(name)?.also { families[name] = it }

    @OptIn(ExperimentalTextApi::class)
    private fun made(name: String): FontFamily? {
        val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
        fun weight(it: FontWeight) = FontVariation.Settings(FontVariation.weight(it.weight))
        return when {
            // Comes with the app, because phones replace the system font: Samsung's has no medium weight.
            name == ROBOTO -> FontFamily(weights.map { Font(R.font.roboto, it, variationSettings = weight(it)) })
            name in APP_FONTS -> FontFamily(weights.map { Font("appfonts/$name.ttf", context.assets, it, variationSettings = weight(it)) })
            name in WATCH_FONTS -> FontWeight(name.substringAfter('@').toInt()).let { FontFamily(Font("watchfonts/$name.ttf", context.assets, it, variationSettings = weight(it))) }
            name.endsWith(OWN) && file(name).exists() -> {
                val file = file(name)
                val variable = FontFile.read(file.readBytes(), name)?.variable == true
                FontFamily((if (variable) weights else weights.take(1)).map { Font(file, it, variationSettings = weight(it)) })
            }
            else -> null
        }
    }

    /** Adds the font in a file, or all fonts in a zip, as font sites offer them. Gives their names. */
    suspend fun add(uri: Uri): List<String> = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(LARGEST + 1) } ?: throw IOException("Couldn't open the file.")
        if (bytes.size > LARGEST) throw IOException("The file is too large.")
        val title = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val files = if (bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) unzip(bytes) else listOf(title.orEmpty() to bytes)
        val names = files.mapNotNull { (name, data) -> keep(data, name.substringAfterLast('/').substringBeforeLast('.')) }.distinct()
        mutableOwn.value = ownNames()
        names.ifEmpty { throw IOException("No TTF or OTF font found.") }
    }

    private fun unzip(bytes: ByteArray): List<Pair<String, ByteArray>> = ZipInputStream(bytes.inputStream()).use { zip ->
        var room = LARGEST
        generateSequence { zip.nextEntry }
            .filter { it.name.substringAfterLast('.').lowercase() in listOf("ttf", "otf") && !it.name.startsWith("__MACOSX") }
            .map { entry ->
                val data = zip.readNBytes(room + 1)
                if (data.size > room) throw IOException("The file is too large.")
                room -= data.size
                entry.name to data
            }.toList()
    }

    /** Null when the phone can't use it. */
    private fun keep(bytes: ByteArray, title: String): String? {
        val found = FontFile.read(bytes, title) ?: return null
        val names = generateSequence(1) { it + 1 }.map { if (it == 1) found.name else "${found.name} $it" }
        val name = names.first { !file(it + OWN).exists() || file(it + OWN).readBytes().contentEquals(bytes) } + OWN
        if (file(name).exists()) return name
        val partial = File(context.cacheDir, "newfont").apply { writeBytes(bytes) }
        val works = try { Typeface.Builder(partial).build() != null } catch (e: RuntimeException) { false }
        if (works) partial.copyTo(file(name))
        partial.delete()
        return name.takeIf { works }
    }

    fun remove(name: String) {
        file(name).delete()
        loaded -= name
        families -= name
        mutableOwn.value = ownNames()
    }

    suspend fun load(name: String) = withContext(Dispatchers.IO) {
        if (loaded.containsKey(name)) return@withContext
        if (name in WATCH_FONTS) {
            loaded[name] = Typeface.Builder(context.assets, "watchfonts/$name.ttf").setFontVariationSettings("'wght' ${name.substringAfter('@')}").build()
            return@withContext
        }
        val file = file(name)
        if (name.endsWith(OWN) && !file.exists()) throw IOException("The font ${fontLabel(name)} was removed. Pick another font.")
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
        val characters = URLEncoder.encode(((' '..'~') + ('\u00A1'..'\u00FF')).joinToString(""), "UTF-8")
        fun css(weight: String) = String(fetch("https://fonts.googleapis.com/css2?family=${URLEncoder.encode(family, "UTF-8")}:wght@$weight&text=$characters", 100_000))
        // Not every family has the weights in between.
        val css = when (weight) {
            "500" -> try { css(weight) } catch (e: FileNotFoundException) { css("400") }
            "600" -> try { css(weight) } catch (e: FileNotFoundException) { css("700") }
            else -> css(weight)
        }
        return Regex("""url\((https://fonts\.gstatic\.com/[^)]+)\) format\('truetype'\)""").find(css)?.groupValues?.get(1)
            ?: throw IOException("No usable font file")
    }

    private companion object {
        const val LARGEST = 40_000_000
        const val OWN_FONTS = "raw.githubusercontent.com/MrMEC/AmazWatch/${BuildConfig.GALLERY_BRANCH}/fonts"
    }
}

/** "Chakra Petch@700" as people write it. */
fun fontLabel(name: String): String {
    val family = name.substringBefore('@')
    return when (name.substringAfter('@', "")) {
        "own" -> family
        "300" -> "$family Light"
        "500" -> "$family Medium"
        "600" -> "$family Semibold"
        "700" -> "$family Bold"
        else -> family.replace('-', ' ')
    }
}
