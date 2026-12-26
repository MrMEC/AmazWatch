package dev.faceforge.app

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import dev.faceforge.core.ZpkPackager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream

private const val LIMIT = 40_000_000

/** A face the user downloaded: the zip as it came, or the folder it was extracted to. */
class FaceFiles(private val resolver: ContentResolver) {
    class Opened(val name: String, val packages: ZpkPackager.Packages) {
        val sha256 = MessageDigest.getInstance("SHA-256").digest(packages.deviceZip).joinToString("") { "%02x".format(it) }
    }

    suspend fun file(uri: Uri): Opened = withContext(Dispatchers.IO) {
        val packages = ZpkPackager.open(read(uri, LIMIT))
        Opened(faceName(packages) ?: fileName(uri) ?: "Watch face", packages)
    }

    suspend fun folder(tree: Uri): Opened = withContext(Dispatchers.IO) {
        val top = DocumentsContract.getTreeDocumentId(tree)
        val root = faceFolder(tree, top, 0) ?: throw IOException("No watch face in this folder. Choose the folder that contains app.json.")
        val files = linkedMapOf<String, ByteArray>()
        collect(tree, root, "", files)
        val packages = ZpkPackager.open(ZpkPackager.zip(files))
        Opened(faceName(packages) ?: "Watch face", packages)
    }

    private class Entry(val id: String, val name: String, val isFolder: Boolean)

    private fun list(tree: Uri, folder: String): List<Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folder)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val found = mutableListOf<Entry>()
        resolver.query(children, columns, null, null, null)?.use {
            while (it.moveToNext()) found += Entry(it.getString(0), it.getString(1), it.getString(2) == Document.MIME_TYPE_DIR)
        }
        return found
    }

    /** Unzipping often adds a folder around the files, so it looks a little deeper too. */
    private fun faceFolder(tree: Uri, folder: String, depth: Int): String? {
        val entries = list(tree, folder)
        if (entries.any { !it.isFolder && it.name == "app.json" }) return folder
        if (depth == 2) return null
        return entries.filter { it.isFolder }.take(20).firstNotNullOfOrNull { faceFolder(tree, it.id, depth + 1) }
    }

    private fun collect(tree: Uri, folder: String, path: String, into: MutableMap<String, ByteArray>) {
        for (entry in list(tree, folder)) {
            if (entry.isFolder) {
                collect(tree, entry.id, "$path${entry.name}/", into)
            } else {
                into[path + entry.name] = read(DocumentsContract.buildDocumentUriUsingTree(tree, entry.id), LIMIT)
                if (into.size > 5_000 || into.values.sumOf { it.size.toLong() } > LIMIT) throw IOException("This folder is too large for a watch face.")
            }
        }
    }

    private fun read(uri: Uri, limit: Int): ByteArray {
        val bytes = resolver.openInputStream(uri)?.use { it.readNBytes(limit + 1) } ?: throw IOException("Could not read the file.")
        if (bytes.size > limit) throw IOException("This file is too large for a watch face.")
        return bytes
    }

    private fun fileName(uri: Uri): String? = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0)?.substringBeforeLast('.') else null
    }

    private fun faceName(packages: ZpkPackager.Packages): String? = runCatching {
        ZipInputStream(packages.deviceZip.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "app.json" }
            JSONObject(String(zip.readBytes())).getJSONObject("app").getString("appName").trim().ifEmpty { null }
        }
    }.getOrNull()
}
