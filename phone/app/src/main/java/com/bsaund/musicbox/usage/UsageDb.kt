package com.bsaund.musicbox.usage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One thing that happened while playing. mediaId is the track's path relative to /Music. */
@Entity(tableName = "usage_events", indices = [Index("ts")])
data class UsageEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val type: String,
    val mediaId: String,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    /** "phone" now; "box" once the app also drives the music box. */
    val source: String = "phone",
) {
    /** Same shape as the box's playback.jsonl where it overlaps (ts, event, path). */
    fun toJsonLine(): String = buildJsonObject {
        put("ts", ts)
        put("event", type)
        put("path", mediaId)
        positionMs?.let { put("position_ms", it) }
        durationMs?.let { put("duration_ms", it) }
        put("source", source)
    }.toString()
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(e: UsageEvent)

    @Query("SELECT * FROM usage_events ORDER BY ts, id")
    suspend fun all(): List<UsageEvent>

    @Query("SELECT COUNT(*) FROM usage_events")
    suspend fun count(): Int
}

@Database(entities = [UsageEvent::class], version = 1, exportSchema = false)
abstract class UsageDb : RoomDatabase() {
    abstract fun dao(): UsageDao

    companion object {
        fun open(context: Context): UsageDb =
            Room.databaseBuilder(context, UsageDb::class.java, "usage.db").build()
    }
}
