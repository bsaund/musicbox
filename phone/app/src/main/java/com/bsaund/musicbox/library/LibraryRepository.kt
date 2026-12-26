package com.bsaund.musicbox.library

import com.bsaund.musicbox.MusicApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** The binder tree, rebuilt from Dropbox's file list and kept on the phone so browsing works offline. */
class LibraryRepository(private val app: MusicApp) {
    private val file = File(app.filesDir, "library.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val _library = MutableStateFlow(load())
    val library: StateFlow<Library?> = _library
    val refreshing = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    suspend fun refresh(): Library = withContext(Dispatchers.IO) {
        refreshing.value = true
        try {
            val files = app.dropbox.listMusic()
            val barcodes = app.dropbox.readText(".barcode_config")?.let(BarcodeConfig::parse).orEmpty()
            val lib = LibraryBuilder.build(files, barcodes)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(Library.serializer(), lib))
            tmp.renameTo(file)
            _library.value = lib
            error.value = null
            lib
        } catch (e: Exception) {
            error.value = e.message ?: e.javaClass.simpleName
            throw e
        } finally {
            refreshing.value = false
        }
    }

    private fun load(): Library? = runCatching { json.decodeFromString(Library.serializer(), file.readText()) }.getOrNull()
}
