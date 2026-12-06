package com.iptvapp.tv.data.user

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

object PlayKind {
    const val MOVIE = 1
    const val EPISODE = 3
}

/** Punto di visione di un film o di un episodio. Allo Step 7 verrà sincronizzato sulla share. */
@Entity(tableName = "progress")
data class ProgressEntity(
    @PrimaryKey val itemId: String,
    val kind: Int,
    val title: String,
    val subtitle: String?,
    val image: String?,
    /** Per gli episodi: id della serie. */
    val parentId: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val finished: Boolean,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

@Entity(tableName = "channel_history")
data class HistoryEntity(
    @PrimaryKey val channelId: String,
    val name: String,
    val number: Int,
    val logo: String?,
    val watchedAt: Long,
)

@Dao
interface UserDao {
    @Upsert suspend fun upsertProgress(p: ProgressEntity)
    @Query("SELECT * FROM progress WHERE itemId = :id") suspend fun progress(id: String): ProgressEntity?
    @Query("SELECT * FROM progress WHERE itemId IN (:ids)") suspend fun progressFor(ids: List<String>): List<ProgressEntity>
    @Query("SELECT * FROM progress WHERE parentId = :seriesId ORDER BY updatedAt DESC") suspend fun progressForSeries(seriesId: String): List<ProgressEntity>
    @Query("SELECT * FROM progress WHERE finished = 0 AND positionMs > 0 ORDER BY updatedAt DESC LIMIT :limit")
    fun continueWatching(limit: Int): Flow<List<ProgressEntity>>

    @Upsert suspend fun upsertHistory(h: HistoryEntity)
    @Query("SELECT * FROM channel_history ORDER BY watchedAt DESC LIMIT :limit") suspend fun history(limit: Int): List<HistoryEntity>
}

/**
 * Dati personali, separati dalla cache dei contenuti: la cache si può buttare e riscaricare,
 * questi no (niente migrazioni distruttive).
 */
@Database(entities = [ProgressEntity::class, HistoryEntity::class], version = 1, exportSchema = false)
abstract class UserDatabase : RoomDatabase() {
    abstract fun user(): UserDao

    companion object {
        fun create(context: Context): UserDatabase =
            Room.databaseBuilder(context, UserDatabase::class.java, "user.db").build()
    }
}
