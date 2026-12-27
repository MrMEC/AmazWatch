package dev.faceforge.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Package formats, outermost first:
 *
 *     Face.zab                 what the Zeus CLI writes
 *       manifest.json          lists the .zpk files and the devices they fit
 *       <md5>.zpk              what Zepp Developer Mode downloads
 *         device.zip           what is actually sent to the watch (Gadgetbridge installs this)
 *         app-side.zip         phone-side code; a face has none, only app.json
 */
class ZpkPackager(private val generator: WatchfaceProjectGenerator, private val spec: DeviceSpec) {

    class Packages(val deviceZip: ByteArray, val zpk: ByteArray, val zab: ByteArray? = null)

    fun build(layout: WatchfaceLayout, assets: FaceAssets, appId: Int, timestampSeconds: Long): Packages {
        val files = generator.deviceFiles(layout, assets, appId, timestampSeconds)
        val deviceZip = zip(files)
        val appSide = zip(mapOf("app.json" to files.getValue("app.json")))
        val zpk = zip(linkedMapOf("device.zip" to deviceZip, "app-side.zip" to appSide))
        val md5 = MessageDigest.getInstance("MD5").digest(zpk).joinToString("") { "%02x".format(it) }
        val manifest = """
            {"configVersion":"v2","zpks":[{"name":"$md5.zpk","version":{"code":1,"name":"1.0.0"},"appType":"watchface",
            "platforms":[${spec.deviceSources.joinToString(",") { "{\"deviceSource\":$it}" }}],"md5":"$md5"}],
            "bundleInfo":{"zpm":"3.5.0","timeStamp":$timestampSeconds}}
        """.trimIndent().replace("\n", "")
        val zab = zip(linkedMapOf("$md5.zpk" to zpk, "manifest.json" to manifest.toByteArray()))
        return Packages(deviceZip, zpk, zab)
    }

    companion object {
        fun zip(files: Map<String, ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for ((name, bytes) in files) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
            return out.toByteArray()
        }

        /**
         * The same face under another id and name. The watch tells faces apart by their id, so it keeps both.
         * Both are in app.json, which is in every part of the package; the name is there once for each language too.
         */
        fun copyOf(packages: Packages, appId: Int, name: String): Packages {
            val id = Regex(""""appId"(\s*:\s*)"?\d+"?""")
            val title = Regex(""""appName"(\s*:\s*)"(?:[^"\\]|\\.)*"""")
            var changed = false
            fun relabel(file: ByteArray): ByteArray {
                val files = linkedMapOf<String, ByteArray>()
                ZipInputStream(file.inputStream()).use { input ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val bytes = input.readBytes()
                        files[entry.name] = when {
                            entry.name == "app.json" -> {
                                val about = String(bytes)
                                if (id in about) changed = true
                                about.replace(id) { "\"appId\"${it.groupValues[1]}$appId" }
                                    .replace(title) { "\"appName\"${it.groupValues[1]}${WatchfaceProjectGenerator.quote(name)}" }.toByteArray()
                            }
                            entry.name.endsWith(".zip") -> relabel(bytes)
                            else -> bytes
                        }
                    }
                }
                return zip(files)
            }
            val copy = open(relabel(packages.zpk))
            if (!changed) throw IOException("This face can't be duplicated.")
            return copy
        }

        /** The picture a face shows in the watch's own list of faces. */
        fun picture(packages: Packages): RgbaImage? = runCatching {
            val images = HashMap<String, ByteArray>()
            var about = ""
            ZipInputStream(packages.deviceZip.inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (entry.name == "app.json") about = String(input.readBytes())
                    else if (entry.name.startsWith("assets/") && entry.name.endsWith(".png")) images[entry.name] = input.readBytes()
                }
            }
            val icon = Regex("\"icon\"\\s*:\\s*\"([^\"]+)\"").find(about)?.groupValues?.get(1) ?: return null
            // Some packages keep the pictures for each watch in a folder of its own.
            images["assets/$icon"]?.let(TgaDecoder::decode) ?: images.entries.firstOrNull { it.key.endsWith("/$icon") }?.let { TgaDecoder.decode(it.value) }
        }.getOrNull()

        /**
         * Sorts out a face file from elsewhere. Makers share the whole .zpk, only the device part, or a zip
         * around either of them.
         */
        fun open(file: ByteArray, depth: Int = 0): Packages {
            val inner = mutableListOf<ByteArray>()
            try {
                ZipInputStream(file.inputStream()).use { input ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        if (entry.name == "device.zip") return Packages(input.readBytes(), file)
                        if (entry.name == "app.json") {
                            val appSide = zip(mapOf("app.json" to input.readBytes()))
                            return Packages(file, zip(linkedMapOf("device.zip" to file, "app-side.zip" to appSide)))
                        }
                        if (entry.name.endsWith(".zpk") || entry.name.endsWith(".zip")) inner += input.readBytes()
                    }
                }
            } catch (e: ZipException) {
                throw IOException("This file is damaged.", e)
            }
            if (depth < 2) for (candidate in inner) runCatching { return open(candidate, depth + 1) }
            throw IOException("This file is not a watch face for this watch.")
        }
    }
}
