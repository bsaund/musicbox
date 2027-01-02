package com.bsaund.musicbox.box

/**
 * Mopidy file URIs for library paths, matching how the box's barcode player builds them
 * (Python's urllib.parse.quote: letters, digits, "_.-~" and "/" stay; the rest is %XX of UTF-8).
 * [root] is the box's music folder URI, e.g. "file:///home/pi/Dropbox/Music".
 */
object BoxUris {
    private const val SAFE = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~/"

    fun quote(s: String): String = buildString {
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF)
            if (c < 128 && SAFE.indexOf(c.toChar()) >= 0) append(c.toChar()) else append("%%%02X".format(c))
        }
    }

    fun unquote(s: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '%' && i + 2 < s.length) {
                val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) { out.write(hex); i += 3; continue }
            }
            out.write(ch.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString("UTF-8")
    }

    /** Root folder path from a root URI: "file:///home/pi/Dropbox/Music" -> "/home/pi/Dropbox/Music". */
    private fun rootPath(root: String) = unquote(root.removePrefix("file://")).trimEnd('/')

    fun trackUri(root: String, path: String): String = "file://" + quote(rootPath(root) + "/" + path)

    /** Library-relative path for a box track URI, or null if it's outside the music folder (e.g. radio). */
    fun relativePath(root: String, uri: String): String? {
        if (!uri.startsWith("file://")) return null
        val full = unquote(uri.removePrefix("file://"))
        val prefix = rootPath(root) + "/"
        return if (full.startsWith(prefix)) full.substring(prefix.length) else null
    }
}
