package com.iptvapp.tv.data.epg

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

/** Un programma della guida, per canale XMLTV ([epgId]). Orari in ms epoch UTC. */
@Entity(tableName = "programmes", primaryKeys = ["epgId", "start"], indices = [Index("epgId", "stop")])
data class ProgrammeEntity(
    val epgId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val subtitle: String?,
    val description: String?,
    val category: String?,
    /** Es. "S1 E3", se la guida lo indica. */
    val episode: String?,
    val icon: String?,
)

/** Collega un canale della playlist al suo canale nella guida (per tvg-id o per nome). */
@Entity(tableName = "channel_map", indices = [Index("epgId")])
data class ChannelMapEntity(
    @PrimaryKey val channelId: String,
    val epgId: String,
)

@Entity(tableName = "epg_state")
data class EpgStateEntity(
    @PrimaryKey val sourceId: String,
    val url: String,
    val lastRefresh: Long,
    val ok: Boolean,
    val message: String,
    val programmes: Int,
    /** Canali della playlist abbinati a un canale della guida, sul totale. */
    val matched: Int,
    val total: Int,
)

/**
 * Programmi di un canale senza sovrapposizioni. Le guide hanno spesso doppioni sfalsati
 * (soprattutto nel passato): chi inizia dopo accorcia chi lo precede; chi resta vuoto sparisce.
 */
fun List<ChannelProgramme>.withoutOverlaps(): List<ChannelProgramme> =
    resolveOverlaps({ it.start }, { it.stop }) { p, stop -> p.copy(stop = stop) }

/** La regola di [withoutOverlaps] per qualunque elemento con inizio e fine (anche durante l'importazione). */
fun <T> List<T>.resolveOverlaps(start: (T) -> Long, stop: (T) -> Long, withStop: (T, Long) -> T): List<T> {
    val sorted = sortedBy(start)
    val out = ArrayList<T>(sorted.size)
    for (p in sorted) {
        while (out.isNotEmpty() && stop(out.last()) > start(p)) {
            val last = out.removeAt(out.size - 1)
            if (start(p) - start(last) >= 60_000L) { out += withStop(last, start(p)); break }
        }
        out += p
    }
    return out
}

/** Inizio e fine di un programma salvato, per ripulire la guida senza leggere tutto il resto. */
data class Span(val start: Long, val stop: Long)

/** Programma con il canale della playlist a cui appartiene. */
data class ChannelProgramme(
    val channelId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val subtitle: String?,
    val description: String?,
    val category: String?,
    val episode: String?,
) {
    fun progress(now: Long): Float = if (stop > start) ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f) else 0f
}

/** Risultato della ricerca nella guida: con [epgId] si riconoscono i doppioni (stesso canale in HD e FHD). */
data class ProgrammeHit(
    val channelId: String,
    val epgId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val subtitle: String?,
    val description: String?,
    val category: String?,
    val episode: String?,
) {
    fun toProgramme() = ChannelProgramme(channelId, start, stop, title, subtitle, description, category, episode)
}

@Dao
interface EpgDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertProgrammes(items: List<ProgrammeEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMap(items: List<ChannelMapEntity>)
    @Upsert suspend fun upsertState(s: EpgStateEntity)
    @Query("DELETE FROM programmes") suspend fun clearProgrammes()
    @Query("DELETE FROM channel_map") suspend fun clearMap()
    @Query("SELECT start, stop FROM programmes WHERE epgId = :epgId ORDER BY start") suspend fun spans(epgId: String): List<Span>
    @Query("DELETE FROM programmes WHERE epgId = :epgId AND start IN (:starts)") suspend fun deleteAt(epgId: String, starts: List<Long>)
    @Query("UPDATE programmes SET stop = :stop WHERE epgId = :epgId AND start = :start") suspend fun setStop(epgId: String, start: Long, stop: Long)

    @Query("SELECT * FROM epg_state WHERE sourceId = :sourceId") suspend fun state(sourceId: String): EpgStateEntity?
    @Query("SELECT * FROM epg_state WHERE sourceId = :sourceId") fun observeState(sourceId: String): Flow<EpgStateEntity?>

    @Query(
        """SELECT m.channelId, p.start, p.stop, p.title, p.subtitle, p.description, p.category, p.episode
           FROM channel_map m JOIN programmes p ON p.epgId = m.epgId
           WHERE m.channelId = :channelId AND p.stop > :now ORDER BY p.start LIMIT :limit"""
    )
    suspend fun upcoming(channelId: String, now: Long, limit: Int = 2): List<ChannelProgramme>

    /** Programma in onda adesso per un gruppo di canali (righe, pannelli). */
    @Query(
        """SELECT m.channelId, p.start, p.stop, p.title, p.subtitle, p.description, p.category, p.episode
           FROM channel_map m JOIN programmes p ON p.epgId = m.epgId
           WHERE m.channelId IN (:channelIds) AND p.start <= :now AND p.stop > :now"""
    )
    suspend fun current(channelIds: List<String>, now: Long): List<ChannelProgramme>

    /** Programmi che si sovrappongono all'intervallo [from, to), per la griglia. */
    @Query(
        """SELECT m.channelId, p.start, p.stop, p.title, p.subtitle, p.description, p.category, p.episode
           FROM channel_map m JOIN programmes p ON p.epgId = m.epgId
           WHERE m.channelId IN (:channelIds) AND p.stop > :from AND p.start < :to ORDER BY p.start"""
    )
    suspend fun range(channelIds: List<String>, from: Long, to: Long): List<ChannelProgramme>

    @Query("SELECT channelId FROM channel_map") suspend fun mappedChannelIds(): List<String>

    /** Programmi in onda o futuri il cui titolo contiene [q] (per la ricerca). */
    @Query(
        """SELECT m.channelId, p.epgId, p.start, p.stop, p.title, p.subtitle, p.description, p.category, p.episode
           FROM programmes p JOIN channel_map m ON m.epgId = p.epgId
           WHERE p.title LIKE '%' || :q || '%' AND p.stop > :now AND p.start < :until ORDER BY p.start LIMIT :limit"""
    )
    suspend fun searchTitles(q: String, now: Long, until: Long, limit: Int): List<ProgrammeHit>

    /** Programma in onda su un canale a un certo istante. */
    @Query(
        """SELECT m.channelId, p.start, p.stop, p.title, p.subtitle, p.description, p.category, p.episode
           FROM channel_map m JOIN programmes p ON p.epgId = m.epgId
           WHERE m.channelId = :channelId AND p.start <= :t AND p.stop > :t LIMIT 1"""
    )
    suspend fun at(channelId: String, t: Long): ChannelProgramme?
    @Query("SELECT MIN(start) FROM programmes") suspend fun firstStart(): Long?
    @Query("SELECT MAX(stop) FROM programmes") suspend fun lastStop(): Long?
}

/** Cache della guida della sorgente attiva: si può sempre riscaricare. */
@Database(entities = [ProgrammeEntity::class, ChannelMapEntity::class, EpgStateEntity::class], version = 1, exportSchema = false)
abstract class EpgDatabase : RoomDatabase() {
    abstract fun epg(): EpgDao

    companion object {
        fun create(context: Context): EpgDatabase =
            Room.databaseBuilder(context, EpgDatabase::class.java, "epg.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
