package com.iptvapp.tv.data.sync

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * Chi è questa TV per le altre: vale sia sulla share sia su Google Drive.
 * Il codice si ricava dall'identificativo che Android dà alla TV per quest'app: resta lo stesso reinstallandola,
 * così la TV non compare due volte. Il nome lo sceglie l'utente.
 * Fuori dai backup di Android: ripristinato su un'altra TV darebbe due TV con lo stesso nome.
 */
class TvIdentity(private val context: Context) {
    /** [spareId] serve solo se Android non dà un identificativo utilizzabile. */
    @Serializable
    private data class Saved(val name: String = "", val spareId: String = "")

    private object SavedSerializer : Serializer<Saved> {
        override val defaultValue = Saved()
        override suspend fun readFrom(input: InputStream) =
            runCatching { json.decodeFromString(Saved.serializer(), input.readBytes().decodeToString()) }.getOrDefault(Saved())
        override suspend fun writeTo(t: Saved, output: OutputStream) { output.write(json.encodeToString(Saved.serializer(), t).encodeToByteArray()) }
    }

    private val store: DataStore<Saved> = DataStoreFactory.create(
        serializer = SavedSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { Saved() },
        produceFile = { File(context.noBackupFilesDir, "tv.json") },
    )

    @SuppressLint("HardwareIds")
    suspend fun id(): String = idFrom(Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID))
        ?: store.updateData { if (it.spareId.isEmpty()) it.copy(spareId = UUID.randomUUID().toString()) else it }.spareId

    /** Il nome dato alla TV nelle impostazioni di Android, altrimenti marca e modello. */
    val defaultName: String
        get() = clean(Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME).orEmpty())
            .ifEmpty { clean("${Build.MANUFACTURER} ${Build.MODEL}") }

    /** Nome scelto dall'utente, altrimenti [defaultName]. */
    val name: Flow<String> = store.data.map { it.name.ifEmpty { defaultName } }
    suspend fun currentName(): String = name.first()
    suspend fun setName(name: String) { store.updateData { it.copy(name = clean(name)) } }
    /** App reinstallata: riprende il nome che la TV aveva, se nel frattempo non ne è stato scelto un altro. */
    suspend fun recoverName(name: String) { store.updateData { if (it.name.isEmpty() && clean(name) != defaultName) it.copy(name = clean(name)) else it } }

    companion object {
        const val MAX_NAME = 30
        fun clean(name: String) = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim()

        /** Codice per i nomi dei file: l'identificativo di Android non esce dalla TV così com'è. */
        fun idFrom(androidId: String?): String? {
            // Valore uguale su tante TV diverse per un vecchio difetto di Android.
            if (androidId.isNullOrBlank() || androidId == "9774d56d682e549c") return null
            return MessageDigest.getInstance("SHA-256").digest("tivi-tv-v1:$androidId".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        }
    }
}
