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
    /** Registrazione sulla share. */
    const val RECORDING = 5
    /** Non è una visione: segna un titolo tolto da "Continua a guardare" (vedi [ContinueRemoval]). */
    const val REMOVED = 9
}

/** Punto di visione di un film o di un episodio (sincronizzato sulla share). */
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

/**
 * Titoli tolti da "Continua a guardare". Punti di visione ed episodi visti restano: si aggiunge solo una
 * riga segnaposto con il momento della rimozione, che si sincronizza fra le TV come le altre. Il titolo
 * ricompare da solo appena lo si guarda di nuovo.
 */
object ContinueRemoval {
    /** Una card per film o per serie intera (non per episodio). */
    fun keyOf(p: ProgressEntity) = p.parentId ?: p.itemId
    private fun markerId(key: String) = "removed:$key"

    fun marker(p: ProgressEntity, now: Long = System.currentTimeMillis()) = ProgressEntity(
        itemId = markerId(keyOf(p)), kind = PlayKind.REMOVED, title = p.title, subtitle = null, image = null, parentId = null,
        // Mai prima della visione che nasconde, anche se l'orologio di un'altra TV è avanti.
        positionMs = 0, durationMs = 0, updatedAt = maxOf(now, p.updatedAt), finished = false,
    )

    /** L'ultima visione di ogni film o serie ([all] dalla più recente), senza i titoli tolti dopo averla fatta. */
    fun visible(all: List<ProgressEntity>, markers: List<ProgressEntity>): List<ProgressEntity> {
        val removedAt = markers.associate { it.itemId to it.updatedAt }
        return all.distinctBy(::keyOf).filter { it.updatedAt > (removedAt[markerId(keyOf(it))] ?: Long.MIN_VALUE) }
    }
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
    /**
     * Candidati per "Continua a guardare": iniziati e anche finiti (di una serie finita si propone
     * l'episodio successivo). Le righe azzerate (posizione 0, non finite) restano fuori.
     */
    @Query("SELECT * FROM progress WHERE (positionMs > 0 OR finished = 1) AND kind IN (:kinds) ORDER BY updatedAt DESC LIMIT :limit")
    fun continueWatching(kinds: List<Int>, limit: Int): Flow<List<ProgressEntity>>

    /** Segnaposti dei titoli tolti da "Continua a guardare" ([ContinueRemoval]). */
    @Query("SELECT * FROM progress WHERE kind = 9") fun continueRemoved(): Flow<List<ProgressEntity>>

    /**
     * Azzera la cronologia senza cancellare le righe: con la data di modifica aggiornata l'azzeramento
     * si propaga alle altre TV (una riga cancellata tornerebbe indietro con la sincronizzazione).
     */
    @Query("UPDATE progress SET positionMs = 0, finished = 0, updatedAt = :now WHERE kind IN (:kinds) AND (positionMs > 0 OR finished = 1)")
    suspend fun clearProgress(kinds: List<Int>, now: Long = System.currentTimeMillis())
    @Query("UPDATE progress SET positionMs = 0, finished = 0, updatedAt = :now WHERE itemId = :id")
    suspend fun clearProgressItem(id: String, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM progress ORDER BY updatedAt DESC LIMIT :limit") suspend fun recentProgress(limit: Int): List<ProgressEntity>
    @Query("SELECT MAX(updatedAt) FROM progress") fun lastProgressUpdate(): Flow<Long?>

    @Upsert suspend fun upsertHistory(h: HistoryEntity)
    @Query("SELECT * FROM channel_history ORDER BY watchedAt DESC LIMIT :limit") suspend fun history(limit: Int): List<HistoryEntity>
    @Query("SELECT * FROM channel_history ORDER BY watchedAt DESC LIMIT :limit") fun observeHistory(limit: Int): Flow<List<HistoryEntity>>
    @Query("DELETE FROM channel_history") suspend fun clearHistory()
    @Query("DELETE FROM channel_history WHERE channelId = :id") suspend fun removeHistory(id: String)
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
