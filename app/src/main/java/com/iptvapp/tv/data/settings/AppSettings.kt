package com.iptvapp.tv.data.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class SourceKind { M3U, XTREAM }

@Serializable
data class Source(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: SourceKind,
    /** M3U: URL completo della playlist. Xtream: URL del server (es. http://host:8080). */
    val url: String,
    val username: String = "",
    val password: String = "",
    /** Guida TV XMLTV. Vuoto = usa quella indicata dalla playlist / dal server. */
    val epgUrl: String = "",
    val userAgent: String = "",
)

/**
 * Tutte le impostazioni condivisibili. Ogni modifica registra in [stamps] quando è avvenuta
 * per campo: allo Step 7 servirà a unire le modifiche fatte da TV diverse sulla share.
 */
@Serializable
data class AppSettings(
    val sources: List<Source> = emptyList(),
    val activeSourceId: String? = null,
    /** Aggiornamento automatico di playlist e guida, in ore. 0 = disattivato. */
    val refreshHours: Int = 12,
    /** Gruppi nascosti, come "tipo:nome" (tipo = ContentKind: 0 live, 1 film, 2 serie). */
    val hiddenGroups: Set<String> = emptySet(),
    /** Id dei canali nascosti. */
    val hiddenChannels: Set<String> = emptySet(),
    /** Chiave TMDB (copertine, trame, cast, trailer) e OMDb (voti IMDb/Rotten Tomatoes), facoltative. */
    val tmdbKey: String = "",
    val omdbKey: String = "",
    val stamps: Map<String, Long> = emptyMap(),
) {
    val activeSource: Source? get() = sources.firstOrNull { it.id == activeSourceId } ?: sources.firstOrNull()

    fun isGroupHidden(kind: Int, name: String) = groupKey(kind, name) in hiddenGroups
    fun isChannelHidden(id: String) = id in hiddenChannels

    companion object {
        fun groupKey(kind: Int, name: String) = "$kind:$name"
    }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

private object SettingsSerializer : Serializer<AppSettings> {
    override val defaultValue = AppSettings()
    override suspend fun readFrom(input: InputStream): AppSettings = try {
        json.decodeFromString(AppSettings.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("Impostazioni illeggibili", e)
    }
    override suspend fun writeTo(t: AppSettings, output: OutputStream) {
        output.write(json.encodeToString(AppSettings.serializer(), t).encodeToByteArray())
    }
}

class SettingsRepository(context: Context) {
    private val store: DataStore<AppSettings> = DataStoreFactory.create(
        serializer = SettingsSerializer,
        corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { AppSettings() },
        produceFile = { File(context.filesDir, "settings.json") },
    )

    val settings: Flow<AppSettings> = store.data

    suspend fun current(): AppSettings = store.data.first()

    /** Modifica uno o più campi registrando l'ora di modifica per ciascuno. */
    suspend fun update(vararg fields: String, transform: (AppSettings) -> AppSettings) {
        store.updateData { old ->
            val now = System.currentTimeMillis()
            transform(old).let { it.copy(stamps = it.stamps + fields.associateWith { now }) }
        }
    }

    suspend fun upsertSource(source: Source, makeActive: Boolean) = update("sources", "activeSourceId") { s ->
        val list = if (s.sources.any { it.id == source.id }) s.sources.map { if (it.id == source.id) source else it } else s.sources + source
        s.copy(sources = list, activeSourceId = if (makeActive || s.activeSourceId == null) source.id else s.activeSourceId)
    }

    suspend fun setGroupHidden(kind: Int, name: String, hidden: Boolean) = update("hiddenGroups") { s ->
        val k = AppSettings.groupKey(kind, name)
        s.copy(hiddenGroups = if (hidden) s.hiddenGroups + k else s.hiddenGroups - k)
    }

    suspend fun setChannelHidden(id: String, hidden: Boolean) = update("hiddenChannels") { s ->
        s.copy(hiddenChannels = if (hidden) s.hiddenChannels + id else s.hiddenChannels - id)
    }

    suspend fun removeSource(id: String) = update("sources", "activeSourceId") { s ->
        val list = s.sources.filterNot { it.id == id }
        s.copy(sources = list, activeSourceId = if (s.activeSourceId == id) list.firstOrNull()?.id else s.activeSourceId)
    }
}
