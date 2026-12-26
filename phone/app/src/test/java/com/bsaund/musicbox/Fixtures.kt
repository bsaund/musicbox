package com.bsaund.musicbox

import com.bsaund.musicbox.library.BarcodeConfig
import com.bsaund.musicbox.library.Library
import com.bsaund.musicbox.library.LibraryBuilder
import com.bsaund.musicbox.library.RemoteFile

/** Real paths from ~/Dropbox/Music (a few albums, names and sizes only). */
object Fixtures {
    private fun resource(name: String) =
        Fixtures::class.java.classLoader!!.getResourceAsStream(name)!!.bufferedReader().readText()

    val files: List<RemoteFile> by lazy {
        resource("music_paths.tsv").lines().filter { it.isNotBlank() }.map {
            val (path, size) = it.split('\t')
            RemoteFile(path, size.toLong(), contentHash = "h-" + path.hashCode())
        }
    }
    val barcodes: Map<Int, String> by lazy { BarcodeConfig.parse(resource("barcode_config.json")) }
    val library: Library by lazy { LibraryBuilder.build(files, barcodes) }
}
