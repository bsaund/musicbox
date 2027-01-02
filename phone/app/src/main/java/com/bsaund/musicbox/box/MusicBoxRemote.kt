package com.bsaund.musicbox.box

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.bsaund.musicbox.library.Album
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json

/** What the music box is doing, as the remote screen shows it. */
data class BoxState(
    val status: Status = Status.SEARCHING,
    val address: String? = null,
    val playback: String = "stopped", // "playing", "paused" or "stopped"
    val trackName: String? = null,
    /** Library-relative path of the current track, to find its album on the phone; null for radio. */
    val trackPath: String? = null,
    val lengthMs: Long = 0,
    /** Position at [positionAt] (SystemClock.elapsedRealtime). */
    val positionMs: Long = 0,
    val positionAt: Long = 0,
    val volume: Int? = null,
    val error: String? = null,
) {
    enum class Status { SEARCHING, CONNECTED, OFFLINE }

    fun positionNow(): Long =
        if (playback == "playing") positionMs + (SystemClock.elapsedRealtime() - positionAt) else positionMs
}

/**
 * Remote control for the Pi music box (Mopidy). Finds it on the home Wi-Fi by mDNS
 * ("_mopidy-http._tcp", name "musicbox"), or uses the last address that worked. State
 * arrives as Mopidy events over its WebSocket (push, no polling). Commands use its JSON-RPC.
 *
 * Only runs while the app is on screen: [start] in onStart, [stop] in onStop.
 * "Play on the box" does what a barcode scan does: clear the queue, add the album, play.
 */
class MusicBoxRemote(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(BoxState())
    val state: StateFlow<BoxState> = _state

    private val prefs = context.getSharedPreferences("music_box", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }
    private var socket: WebSocket? = null
    private var job: Job? = null
    private var nsd: NsdManager.DiscoveryListener? = null
    @Volatile private var address: String? = prefs.getString("address", null)
    @Volatile private var rootUri: String = prefs.getString("root", DEFAULT_ROOT)!!
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        job = scope.launch(Dispatchers.IO) { connectLoop() }
    }

    fun stop() {
        running = false
        job?.cancel()
        socket?.close(1000, null)
        socket = null
        stopDiscovery()
    }

    /** Set the address by hand ("host:port"), e.g. if discovery fails. */
    fun setAddress(a: String) {
        address = a.trim().removePrefix("http://").trimEnd('/').ifEmpty { null }
        prefs.edit().putString("address", address).apply()
        if (running) { stop(); start() }
    }

    private suspend fun connectLoop() {
        var backoff = 2_000L
        while (running) {
            // mDNS may announce another port (the box says 80); Mopidy itself is on 6680.
            val candidates = listOfNotNull(address) + discover().flatMap { (host, port) -> listOf("$host:6680", "$host:$port") } +
                listOf("raspberrypi.local:6680")
            var ok = false
            for (a in candidates.distinct()) {
                if (tryConnect(a)) { ok = true; break }
            }
            if (ok) {
                backoff = 2_000L
                while (running && socket != null) delay(1_000)
            } else {
                _state.update { it.copy(status = BoxState.Status.OFFLINE, error = "Can't find the music box on this Wi-Fi") }
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    private fun tryConnect(a: String): Boolean {
        return try {
            rpc(a, "core.playback.get_state") // reachable?
            address = a
            prefs.edit().putString("address", a).apply()
            findRoot(a)
            val opened = java.util.concurrent.CountDownLatch(1)
            var failed = false
            socket = http.newWebSocket(Request.Builder().url("ws://$a/mopidy/ws").build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { opened.countDown() }
                override fun onMessage(webSocket: WebSocket, text: String) { onEvent(text) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    failed = true; opened.countDown()
                    if (socket === webSocket) socket = null
                    Log.w(TAG, "box socket failed: $t")
                }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (socket === webSocket) socket = null
                }
            })
            opened.await(5, TimeUnit.SECONDS)
            if (failed) return false
            _state.update { it.copy(status = BoxState.Status.CONNECTED, address = a, error = null) }
            refresh()
            true
        } catch (e: Exception) {
            Log.i(TAG, "box not at $a: $e")
            false
        }
    }

    private fun findRoot(a: String) {
        runCatching {
            val refs = rpc(a, "core.library.browse", buildJsonObject { put("uri", "file:root") }).jsonArray
            val music = refs.map { it.jsonObject }.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull == "Music" } ?: refs.firstOrNull()?.jsonObject
            music?.get("uri")?.jsonPrimitive?.contentOrNull?.let {
                rootUri = it
                prefs.edit().putString("root", it).apply()
            }
        }
    }

    /** Wait up to ~4 s for mDNS to find the box; returns "host:port" or null. */
    private suspend fun discover(): List<Pair<String, Int>> {
        val nm = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyList()
        val found = MutableStateFlow<List<Pair<String, Int>>?>(null)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nm.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(s: NsdServiceInfo) {
                        val hosts = if (Build.VERSION.SDK_INT >= 34) s.hostAddresses else listOfNotNull(@Suppress("DEPRECATION") s.host)
                        // IPv4 first; IPv6 needs brackets, and its "%wlan0" scope must be written %25.
                        found.value = hosts.sortedBy { if (it is java.net.Inet4Address) 0 else 1 }.mapNotNull { h ->
                            val text = h.hostAddress ?: return@mapNotNull null
                            (if (h is java.net.Inet6Address) "[" + text.replace("%", "%25") + "]" else text) to s.port
                        }
                    }
                })
            }
        }
        stopDiscovery()
        nsd = listener
        runCatching { nm.discoverServices("_mopidy-http._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
        val deadline = SystemClock.elapsedRealtime() + 4_000
        while (found.value == null && SystemClock.elapsedRealtime() < deadline) delay(200)
        stopDiscovery()
        return found.value.orEmpty()
    }

    private fun stopDiscovery() {
        val l = nsd ?: return
        nsd = null
        runCatching { (context.getSystemService(Context.NSD_SERVICE) as NsdManager).stopServiceDiscovery(l) }
    }

    private fun onEvent(text: String) {
        val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (o["event"]?.jsonPrimitive?.contentOrNull) {
            "volume_changed" -> _state.update { it.copy(volume = o["volume"]?.jsonPrimitive?.intOrNull) }
            "seeked" -> _state.update {
                it.copy(positionMs = o["time_position"]?.jsonPrimitive?.longOrNull ?: 0, positionAt = SystemClock.elapsedRealtime())
            }
            null -> {}
            else -> scope.launch(Dispatchers.IO) { refresh() }
        }
    }

    /** Read the whole state (after connecting, and after any playback event). */
    private fun refresh() {
        val a = address ?: return
        runCatching {
            val playback = rpc(a, "core.playback.get_state").jsonPrimitive.content
            val tl = rpc(a, "core.playback.get_current_track")
            val pos = rpc(a, "core.playback.get_time_position").jsonPrimitive.longOrNull ?: 0
            val vol = rpc(a, "core.mixer.get_volume").jsonPrimitive.intOrNull
            val track = tl as? JsonObject
            val uri = track?.get("uri")?.jsonPrimitive?.contentOrNull
            _state.update {
                it.copy(
                    status = BoxState.Status.CONNECTED, address = a, playback = playback,
                    trackName = track?.get("name")?.jsonPrimitive?.contentOrNull,
                    trackPath = uri?.let { u -> BoxUris.relativePath(rootUri, u) },
                    lengthMs = track?.get("length")?.jsonPrimitive?.longOrNull ?: 0,
                    positionMs = pos, positionAt = SystemClock.elapsedRealtime(), volume = vol, error = null,
                )
            }
        }.onFailure { Log.w(TAG, "box refresh failed: $it") }
    }

    // --- Commands (each runs off the main thread; errors show on the remote screen) ---

    fun playAlbum(album: Album, startIndex: Int = 0) = command {
        val uris = album.tracks.map { BoxUris.trackUri(rootUri, it.path) }
        rpc(it, "core.tracklist.clear")
        val added = rpc(it, "core.tracklist.add", buildJsonObject { put("uris", JsonArray(uris.map(::JsonPrimitive))) }).jsonArray
        if (added.isEmpty()) error("The box doesn't have this album yet (its hourly Dropbox sync may not have caught up)")
        val tlid = added.getOrNull(startIndex.coerceIn(0, added.size - 1))?.jsonObject?.get("tlid")?.jsonPrimitive?.intOrNull
        rpc(it, "core.playback.play", if (tlid != null) buildJsonObject { put("tlid", tlid) } else null)
    }

    fun togglePause() = command {
        when (rpc(it, "core.playback.get_state").jsonPrimitive.content) {
            "playing" -> rpc(it, "core.playback.pause")
            "paused" -> rpc(it, "core.playback.resume")
            else -> rpc(it, "core.playback.play")
        }
    }

    fun next() = command { rpc(it, "core.playback.next") }
    fun previous() = command { rpc(it, "core.playback.previous") }
    fun stopPlayback() = command { rpc(it, "core.playback.stop") }
    fun setVolume(v: Int) = command { rpc(it, "core.mixer.set_volume", buildJsonObject { put("volume", v.coerceIn(0, 100)) }) }

    private fun command(block: (String) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val a = address
            if (a == null || _state.value.status != BoxState.Status.CONNECTED) {
                _state.update { it.copy(error = "Not connected to the music box") }
                return@launch
            }
            runCatching { block(a) }.onFailure { e ->
                Log.w(TAG, "box command failed: $e")
                _state.update { it.copy(error = e.message ?: e.toString()) }
            }
        }
    }

    private var rpcId = 0

    private fun rpc(a: String, method: String, params: JsonObject? = null): JsonElement {
        val body = buildJsonObject {
            put("jsonrpc", "2.0"); put("id", ++rpcId); put("method", method)
            if (params != null) put("params", params)
        }.toString()
        // Bytes, not a String: OkHttp adds "; charset=utf-8" to strings, and Mopidy answers 415 to that.
        val req = Request.Builder().url("http://$a/mopidy/rpc").post(body.toByteArray().toRequestBody(JSON_TYPE)).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Music box answered ${r.code}")
            val o = json.parseToJsonElement(r.body!!.string()).jsonObject
            o["error"]?.let { e -> error(e.jsonObject["message"]?.jsonPrimitive?.contentOrNull ?: e.toString()) }
            return o["result"] ?: JsonNull
        }
    }

    companion object {
        private const val TAG = "MusicBoxRemote"
        private val JSON_TYPE = "application/json".toMediaType()
        /** The box's music folder (the barcode player's default); replaced by what Mopidy reports. */
        const val DEFAULT_ROOT = "file:///home/pi/Dropbox/Music"
    }
}
