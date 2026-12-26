package com.bsaund.musicbox.playback

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The queue saved across app restarts and reboots, so play resumes where it stopped. */
@Serializable
data class QueueState(val mediaIds: List<String>, val index: Int, val positionMs: Long) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): QueueState? = try {
            text?.let { Json.decodeFromString(serializer(), it) }?.takeIf { it.mediaIds.isNotEmpty() }
                ?.let { it.copy(index = it.index.coerceIn(0, it.mediaIds.size - 1), positionMs = maxOf(0, it.positionMs)) }
        } catch (e: Exception) {
            null
        }
    }
}
