package com.iptvapp.tv.data.sync

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Collegamento alla share di rete. Resta SOLO su questa TV (non viene sincronizzato):
 * serve proprio per raggiungere la share, e ogni installazione può usarne una diversa.
 */
@Serializable
data class ShareConfig(
    /** Percorso come lo scrive l'utente: smb://nas/share/cartella, \\nas\share\cartella o nas/share/cartella. */
    val path: String = "",
    /** Utente, eventualmente "DOMINIO\utente". Vuoto = ospite. */
    val username: String = "",
    val password: String = "",
    val enabled: Boolean = false,
    /** Identità di questa TV sulla share (file di sincronizzazione separati per TV). */
    val deviceId: String = UUID.randomUUID().toString(),
    val deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
) {
    val location: ShareLocation? get() = ShareLocation.parse(path)
    val active: Boolean get() = enabled && location != null
}

/** Percorso scomposto: host[:porta], nome della share e cartella al suo interno. */
data class ShareLocation(val host: String, val port: Int, val share: String, val folder: String) {
    override fun toString() = "smb://$host${if (port != 445) ":$port" else ""}/$share${if (folder.isNotEmpty()) "/$folder" else ""}"

    companion object {
        fun parse(raw: String): ShareLocation? {
            val t = raw.trim().replace('\\', '/').removePrefix("smb:").trimStart('/').trimEnd('/')
            val parts = t.split('/').filter { it.isNotBlank() }
            if (parts.size < 2) return null
            val hostPort = parts[0]
            val host = hostPort.substringBefore(':')
            val port = hostPort.substringAfter(':', "445").toIntOrNull() ?: return null
            if (host.isBlank()) return null
            return ShareLocation(host, port, parts[1], parts.drop(2).joinToString("/"))
        }
    }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private object ShareSerializer : Serializer<ShareConfig> {
    override val defaultValue = ShareConfig()
    override suspend fun readFrom(input: InputStream): ShareConfig =
        runCatching { json.decodeFromString(ShareConfig.serializer(), input.readBytes().decodeToString()) }.getOrDefault(ShareConfig())
    override suspend fun writeTo(t: ShareConfig, output: OutputStream) {
        output.write(json.encodeToString(ShareConfig.serializer(), t).encodeToByteArray())
    }
}

class ShareConfigRepository(context: Context) {
    private val store: DataStore<ShareConfig> = DataStoreFactory.create(
        serializer = ShareSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { ShareConfig() },
        produceFile = { File(context.filesDir, "share.json") },
    )
    val config: Flow<ShareConfig> = store.data
    suspend fun current(): ShareConfig = store.data.first()
    suspend fun update(transform: (ShareConfig) -> ShareConfig) { store.updateData(transform) }
}
