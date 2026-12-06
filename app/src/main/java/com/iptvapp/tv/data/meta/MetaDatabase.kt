package com.iptvapp.tv.data.meta

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.serialization.Serializable

@Serializable
data class CastMember(val name: String, val role: String? = null, val photo: String? = null)

@Serializable
data class EpisodeMeta(val episode: Int, val title: String? = null, val overview: String? = null, val still: String? = null, val runtimeMin: Int? = null)

/**
 * Scheda arricchita di un film o di una serie (chiave = id del contenuto nella playlist).
 * È una cache separata dalla playlist: sopravvive agli aggiornamenti e si rinnova da sola.
 */
@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val fetchedAt: Long,
    /** TMDB è stato interrogato con una chiave valida (altrimenti ci sono solo i dati del provider). */
    val tmdbTried: Boolean = false,
    val tmdbId: Int? = null,
    val title: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val year: Int? = null,
    val runtimeMin: Int? = null,
    val genres: String? = null,
    /** Divieto (es. "VM14", "T"). */
    val certification: String? = null,
    val tmdbRating: Float? = null,
    val tmdbVotes: Int? = null,
    val imdbId: String? = null,
    val imdbRating: String? = null,
    val rtRating: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    /** Id del video YouTube del trailer e sua lingua ("it", "en"…). */
    val trailerKey: String? = null,
    val trailerLang: String? = null,
    /** Regia (film) o ideatori (serie). */
    val director: String? = null,
    val castJson: String? = null,
    val seasons: Int? = null,
)

@Entity(tableName = "season_meta", primaryKeys = ["key", "season"])
data class SeasonMetaEntity(val key: String, val season: Int, val fetchedAt: Long, val json: String)

@Dao
interface MetaDao {
    @Query("SELECT * FROM meta WHERE `key` = :key") suspend fun get(key: String): MetaEntity?
    @Query("SELECT * FROM meta WHERE `key` IN (:keys)") suspend fun getAll(keys: List<String>): List<MetaEntity>
    @Upsert suspend fun upsert(m: MetaEntity)
    @Query("SELECT * FROM season_meta WHERE `key` = :key AND season = :season") suspend fun season(key: String, season: Int): SeasonMetaEntity?
    @Upsert suspend fun upsertSeason(s: SeasonMetaEntity)
    @Query("DELETE FROM meta") suspend fun clear()
    @Query("DELETE FROM season_meta") suspend fun clearSeasons()
    @Query("SELECT COUNT(*) FROM meta WHERE tmdbId IS NOT NULL") suspend fun countFound(): Int
}

@Database(entities = [MetaEntity::class, SeasonMetaEntity::class], version = 1, exportSchema = false)
abstract class MetaDatabase : RoomDatabase() {
    abstract fun meta(): MetaDao

    companion object {
        fun create(context: Context): MetaDatabase =
            Room.databaseBuilder(context, MetaDatabase::class.java, "meta.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
