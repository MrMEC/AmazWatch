package dev.faceforge.core

/** What a TrueType or OpenType file says about itself. [variable] files hold every weight. */
data class FontFile(val name: String, val variable: Boolean) {
    companion object {
        /** Null when this isn't a font. Without a usable name in it, the font is called [fallback]. */
        fun read(bytes: ByteArray, fallback: String): FontFile? = try {
            parse(bytes, fallback)
        } catch (e: IndexOutOfBoundsException) {
            null
        }

        private fun parse(bytes: ByteArray, fallback: String): FontFile? {
            fun short(at: Int) = (bytes[at].toInt() and 255 shl 8) or (bytes[at + 1].toInt() and 255)
            fun int(at: Int) = (short(at) shl 16) or short(at + 2)
            fun tag(at: Int) = String(bytes, at, 4, Charsets.ISO_8859_1)
            val start = if (tag(0) == "ttcf") int(12) else 0 // the first of a collection
            if (tag(start) !in listOf("\u0000\u0001\u0000\u0000", "OTTO", "true")) return null
            val tables = (0 until short(start + 4)).associate { tag(start + 12 + it * 16) to int(start + 12 + it * 16 + 8) }
            if ("cmap" !in tables) return null
            val variable = "fvar" in tables
            val names = tables["name"]?.let { at ->
                val texts = at + short(at + 4)
                (0 until short(at + 2)).mapNotNull { i ->
                    val entry = at + 6 + i * 12
                    val platform = short(entry)
                    // English on Windows, or the plain letters of old Mac names.
                    if (!(platform == 3 && short(entry + 4) == 0x409 || platform == 1 && short(entry + 4) == 0)) return@mapNotNull null
                    val from = texts + short(entry + 10)
                    if (from + short(entry + 8) > bytes.size) return@mapNotNull null
                    Triple(short(entry + 6), platform, String(bytes, from, short(entry + 8), if (platform == 3) Charsets.UTF_16BE else Charsets.ISO_8859_1))
                }
            }.orEmpty().sortedByDescending { it.second }
            fun name(id: Int) = names.firstOrNull { it.first == id && clean(it.third).isNotEmpty() }?.third
            // The family of a variable font, and otherwise the full name, which has the weight in it.
            val name = (if (variable) name(16) ?: name(1) else name(4) ?: name(1)) ?: fallback
            return FontFile(clean(name.removeSuffix(" Regular")).ifEmpty { "Font" }, variable)
        }

        /** Safe as a file name, and without the sign that comes before a weight. Names often have dashes for spaces. */
        private fun clean(name: String) =
            name.map { if (it.isLetterOrDigit() || it in "_.") it else ' ' }.joinToString("").replace(Regex(" +"), " ").trim(' ', '.').take(40).trim()
    }
}
