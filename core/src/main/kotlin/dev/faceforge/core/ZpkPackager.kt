package dev.faceforge.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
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

    private fun zip(files: Map<String, ByteArray>): ByteArray {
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

    companion object {
        /** The part of a finished .zpk that goes to the watch. */
        fun deviceZipOf(zpk: ByteArray): ByteArray {
            ZipInputStream(zpk.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: throw IOException("This file is not a watch face.")
                    if (entry.name == "device.zip") return zip.readBytes()
                }
            }
        }
    }
}
