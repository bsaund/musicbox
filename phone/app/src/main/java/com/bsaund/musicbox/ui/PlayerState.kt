package com.bsaund.musicbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.delay

data class NowPlaying(
    val mediaId: String? = null,
    val title: String = "",
    val album: String = "",
    val artist: String = "",
    val artwork: android.net.Uri? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val index: Int = 0,
    val count: Int = 0,
)

/** Snapshot of the player for the UI, refreshed on player events and twice a second while playing. */
@Composable
fun rememberNowPlaying(player: Player?): NowPlaying {
    var state by remember { mutableStateOf(NowPlaying()) }
    fun read(p: Player) {
        val m: MediaItem? = p.currentMediaItem
        state = NowPlaying(
            mediaId = m?.mediaId,
            title = m?.mediaMetadata?.title?.toString().orEmpty(),
            album = m?.mediaMetadata?.albumTitle?.toString().orEmpty(),
            artist = m?.mediaMetadata?.artist?.toString().orEmpty(),
            artwork = m?.mediaMetadata?.artworkUri,
            isPlaying = p.isPlaying,
            positionMs = p.currentPosition,
            durationMs = p.duration.coerceAtLeast(0),
            index = p.currentMediaItemIndex,
            count = p.mediaItemCount,
        )
    }
    DisposableEffect(player) {
        if (player == null) {
            state = NowPlaying()
            return@DisposableEffect onDispose { }
        }
        read(player)
        val l = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) = read(p)
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player, state.isPlaying) {
        while (player != null && state.isPlaying) {
            delay(500)
            read(player)
        }
    }
    return state
}
