package com.bsaund.musicbox.sync

import android.content.Context
import android.os.StatFs
import com.bsaund.musicbox.library.Album
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/** Brad's keep-on-phone choices, saved in preferences. */
class KeepStore(context: Context) {
    private val prefs = context.getSharedPreferences("keep", Context.MODE_PRIVATE)
    private val _keep = MutableStateFlow(
        prefs.getString("keep", null)?.let { runCatching { Json.decodeFromString(KeepSet.serializer(), it) }.getOrNull() } ?: KeepSet(),
    )
    val keep: StateFlow<KeepSet> = _keep

    @Synchronized
    fun update(change: (KeepSet) -> KeepSet) {
        val next = change(_keep.value)
        prefs.edit().putString("keep", Json.encodeToString(KeepSet.serializer(), next)).apply()
        _keep.value = next
    }
}

enum class OnPhone { ALL, SOME, NONE }

/**
 * The music files the app has copied to the phone, under filesDir/music/<path relative to /Music>,
 * plus a manifest of their Dropbox size and content hash. Only the app writes here.
 */
class LocalStore(context: Context) {
    private val filesDir = context.filesDir
    val root = File(filesDir, "music")
    private val manifestFile = File(filesDir, "manifest.json")
    private val serializer = MapSerializer(String.serializer(), LocalEntry.serializer())
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<Map<String, LocalEntry>> = _entries

    fun fileFor(path: String): File {
        require(path.split('/').none { it == ".." || it.isEmpty() }) { "bad path $path" }
        return File(root, path)
    }

    fun has(path: String): Boolean = _entries.value.containsKey(path)

    fun onPhone(album: Album): OnPhone {
        val n = album.tracks.count { has(it.path) }
        return when (n) {
            0 -> OnPhone.NONE
            album.tracks.size -> OnPhone.ALL
            else -> OnPhone.SOME
        }
    }

    @Synchronized
    fun put(path: String, entry: LocalEntry, flush: Boolean) {
        _entries.value = _entries.value + (path to entry)
        if (flush) flush()
    }

    @Synchronized
    fun remove(paths: Collection<String>) {
        if (paths.isEmpty()) return
        for (p in paths) {
            runCatching { fileFor(p).delete() }
        }
        _entries.value = _entries.value - paths.toSet()
        flush()
    }

    @Synchronized
    fun flush() {
        val tmp = File(filesDir, "manifest.json.tmp")
        tmp.writeText(Json.encodeToString(serializer, _entries.value))
        tmp.renameTo(manifestFile)
    }

    fun bytesOnPhone(): Long = _entries.value.values.sumOf { it.size }
    fun freeBytes(): Long = StatFs(filesDir.path).availableBytes

    private fun load(): Map<String, LocalEntry> =
        runCatching { Json.decodeFromString(serializer, manifestFile.readText()) }.getOrDefault(emptyMap())
            // Trust only files that are really there.
            .filter { (path, e) -> runCatching { fileFor(path).length() == e.size }.getOrDefault(false) }
}
