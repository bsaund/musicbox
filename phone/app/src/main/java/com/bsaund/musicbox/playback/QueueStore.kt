package com.bsaund.musicbox.playback

import android.content.Context
import androidx.media3.common.Player

class QueueStore(context: Context) {
    private val prefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun load(): QueueState? = QueueState.decode(prefs.getString("queue", null))

    fun save(player: Player) {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val state = QueueState(ids, player.currentMediaItemIndex, player.currentPosition)
        prefs.edit().putString("queue", state.encode()).apply()
    }
}
