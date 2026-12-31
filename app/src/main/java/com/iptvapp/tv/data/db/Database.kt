package com.iptvapp.tv.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

object ContentKind {
    const val LIVE = 0
    const val MOVIE = 1
    const val SERIES = 2
}

@Entity(tableName = "channels", indices = [Index("sourceId", "groupName", "sort"), Index("tvgId"), Index("sourceId", "hash")])
data class ChannelEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val name: String,
    val number: Int,
    val groupName: String,
    val logo: String?,
    val tvgId: String?,
    val url: String,
    /** Giorni di catchup disponibili (0 = nessuno). */
    val catchupDays: Int,
    val catchupType: String?,
    val catchupSource: String?,
    /** Id del canale lato server Xtream, per costruire gli URL di timeshift. */
    val remoteId: String?,
    val sort: Int,
    /** Impronta del contenuto: a ogni aggiornamento si riscrivono solo le righe cambiate. */
    val hash: Long = 0,
)

/** Film (kind=MOVIE) e serie (kind=SERIES). */
@Entity(tableName = "vod", indices = [Index("sourceId", "kind", "groupName", "sort"), Index("sourceId", "kind", "added"), Index("sourceId", "hash")])
data class VodEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val kind: Int,
    val remoteId: String,
    val name: String,
    val groupName: String,
    val poster: String?,
    /** URL diretto per i film; null per le serie (si usano gli episodi). */
    val url: String?,
    val year: Int?,
    val rating: Float?,
    val plot: String?,
    val added: Long,
    val sort: Int,
    /** Id TMDB indicato dal provider, se c'è: evita di cercare il titolo. */
    val tmdbId: Int? = null,
    /** Impronta del contenuto: a ogni aggiornamento si riscrivono solo le righe cambiate. */
    val hash: Long = 0,
)

@Entity(tableName = "episodes", indices = [Index("seriesId", "season", "episode"), Index("hash")])
data class EpisodeEntity(
    @PrimaryKey val id: String,
    val seriesId: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String,
    val poster: String?,
    val plot: String?,
    val durationSec: Int?,
    /** Impronta del contenuto (solo episodi delle playlist M3U). */
    val hash: Long = 0,
)

@Entity(tableName = "groups", primaryKeys = ["sourceId", "kind", "name"])
data class GroupEntity(
    val sourceId: String,
    val kind: Int,
    val name: String,
    val sort: Int,
    val count: Int,
)

@Entity(tableName = "source_state")
data class SourceStateEntity(
    @PrimaryKey val sourceId: String,
    val lastRefresh: Long,
    val ok: Boolean,
    val message: String,
    val channels: Int,
    val movies: Int,
    val series: Int,
    /** Guida TV trovata nella playlist o fornita dal server. */
    val detectedEpgUrl: String?,
    /** Fuso orario del server Xtream (es. "Europe/Rome"): gli URL di catchup usano l'ora locale del server. */
    val serverTimezone: String? = null,
)

@Dao
interface ContentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertChannels(items: List<ChannelEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertVod(items: List<VodEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertEpisodes(items: List<EpisodeEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertGroups(items: List<GroupEntity>)
    @Upsert suspend fun upsertState(state: SourceStateEntity)

    @Query("DELETE FROM channels WHERE sourceId = :sourceId") suspend fun deleteChannels(sourceId: String)
    @Query("DELETE FROM episodes WHERE seriesId IN (SELECT id FROM vod WHERE sourceId = :sourceId)") suspend fun deleteEpisodes(sourceId: String)
    @Query("DELETE FROM vod WHERE sourceId = :sourceId") suspend fun deleteVod(sourceId: String)
    @Query("DELETE FROM episodes WHERE seriesId IN (:seriesIds)") suspend fun deleteEpisodesOf(seriesIds: List<String>)
    @Query("DELETE FROM groups WHERE sourceId = :sourceId") suspend fun deleteGroups(sourceId: String)
    @Query("DELETE FROM source_state WHERE sourceId = :sourceId") suspend fun deleteState(sourceId: String)

    @Query("SELECT * FROM source_state") fun observeStates(): Flow<List<SourceStateEntity>>
    @Query("SELECT * FROM source_state WHERE sourceId = :sourceId") suspend fun state(sourceId: String): SourceStateEntity?

    @Query("SELECT * FROM groups WHERE sourceId = :sourceId AND kind = :kind ORDER BY sort")
    fun observeGroups(sourceId: String, kind: Int): Flow<List<GroupEntity>>
    @Query("SELECT * FROM groups WHERE sourceId = :sourceId AND kind = :kind ORDER BY sort")
    suspend fun groups(sourceId: String, kind: Int): List<GroupEntity>

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND groupName = :group ORDER BY sort")
    suspend fun channelsInGroup(sourceId: String, group: String): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId ORDER BY sort")
    suspend fun allChannels(sourceId: String): List<ChannelEntity>

    /** I contenuti salvati vengono dai dati Xtream e non da una playlist M3U. */
    @Query("SELECT EXISTS(SELECT 1 FROM channels WHERE sourceId = :sourceId AND remoteId IS NOT NULL)")
    suspend fun fromXtream(sourceId: String): Boolean

    /** Ci sono canali con i codici di una volta (vedi LegacyIds). */
    @Query("SELECT EXISTS(SELECT 1 FROM channels WHERE sourceId = :sourceId AND id LIKE :sourceId || ':L:m%')")
    suspend fun oldCodes(sourceId: String): Boolean

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId ORDER BY sort LIMIT :limit")
    suspend fun firstChannels(sourceId: String, limit: Int): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND catchupDays > 0 ORDER BY sort")
    suspend fun catchupChannels(sourceId: String): List<ChannelEntity>

    @Query("SELECT * FROM vod WHERE sourceId = :sourceId AND kind = :kind AND groupName = :group ORDER BY sort LIMIT :limit")
    suspend fun vodInGroup(sourceId: String, kind: Int, group: String, limit: Int): List<VodEntity>

    @Query("SELECT * FROM vod WHERE sourceId = :sourceId AND kind = :kind ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentVod(sourceId: String, kind: Int, limit: Int): List<VodEntity>

    @Query("SELECT * FROM vod WHERE sourceId = :sourceId AND kind = :kind AND groupName IN (:groups) ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentVodIn(sourceId: String, kind: Int, groups: List<String>, limit: Int): List<VodEntity>

    @Query("SELECT * FROM vod WHERE sourceId = :sourceId AND kind = :kind AND groupName NOT IN (:groups) ORDER BY added DESC, sort LIMIT :limit")
    suspend fun recentVodNotIn(sourceId: String, kind: Int, groups: List<String>, limit: Int): List<VodEntity>

    @Query("SELECT * FROM vod WHERE id = :id") suspend fun vod(id: String): VodEntity?
    @Query("SELECT * FROM vod WHERE id IN (:ids)") suspend fun vodByIds(ids: List<String>): List<VodEntity>

    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND name LIKE '%' || :q || '%' ORDER BY sort LIMIT :limit")
    suspend fun searchChannels(sourceId: String, q: String, limit: Int): List<ChannelEntity>

    @Query("SELECT * FROM vod WHERE sourceId = :sourceId AND kind = :kind AND name LIKE '%' || :q || '%' ORDER BY added DESC LIMIT :limit")
    suspend fun searchVod(sourceId: String, kind: Int, q: String, limit: Int): List<VodEntity>
    @Query("SELECT * FROM episodes WHERE seriesId = :seriesId ORDER BY season, episode") suspend fun episodes(seriesId: String): List<EpisodeEntity>
    @Query("SELECT * FROM episodes WHERE id = :id") suspend fun episode(id: String): EpisodeEntity?

    @Query("SELECT * FROM channels WHERE id = :id") suspend fun channel(id: String): ChannelEntity?
    @Query("SELECT * FROM channels WHERE id IN (:ids)") suspend fun channelsByIds(ids: List<String>): List<ChannelEntity>
    /** Come [channelsByIds] senza limite di numero (SQLite accetta 999 parametri per volta). */
    suspend fun channelsByAnyIds(ids: List<String>): List<ChannelEntity> = ids.chunked(900).flatMap { channelsByIds(it) }
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND catchupDays > 0 AND groupName = :group ORDER BY sort")
    suspend fun catchupChannelsInGroup(sourceId: String, group: String): List<ChannelEntity>
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND number = :number ORDER BY sort LIMIT 1")
    suspend fun channelByNumber(sourceId: String, number: Int): ChannelEntity?
}

@Database(
    entities = [ChannelEntity::class, VodEntity::class, EpisodeEntity::class, GroupEntity::class, SourceStateEntity::class],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun content(): ContentDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "content.db")
                .fallbackToDestructiveMigration(dropAllTables = true) // è solo una cache: si riscarica
                .build()
    }
}
