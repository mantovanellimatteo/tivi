package com.iptvapp.tv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.data.rec.Recordings
import com.iptvapp.tv.data.sync.SmbStore
import kotlinx.coroutines.runBlocking
import java.io.IOException
import com.iptvapp.tv.i18n.tr

/**
 * Legge le registrazioni dalla share (indirizzi tivirec:///percorso). Legge a blocchi da 1 MB:
 * il player chiede pochi KB alla volta e una richiesta SMB per ciascuno sarebbe troppo lenta.
 */
@OptIn(UnstableApi::class)
class ShareDataSource(private val app: IptvApp) : BaseDataSource(/* isNetwork = */ true) {
    private var opened: SmbStore.Opened? = null
    private var file: com.hierynomus.smbj.share.File? = null
    private var uri: Uri? = null
    private var pos = 0L
    private var remaining = 0L
    private val buf = ByteArray(1 shl 20)
    private var bufStart = 0L
    private var bufLen = 0

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val rel = dataSpec.uri.path?.trimStart('/') ?: throw IOException(tr("Registrazione non valida"))
        val cfg = runBlocking { app.shareConfig.current() }
        if (!cfg.active) throw IOException(tr("Share di rete non configurata"))
        val o = SmbStore(cfg).open().also { opened = it }
        val f = o.folder.openRead(rel).also { file = it }
        val size = f.fileInformation.standardInformation.endOfFile
        pos = dataSpec.position
        if (pos > size) throw IOException(tr("Posizione oltre la fine del file"))
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else size - pos
        bufLen = 0
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        if (pos < bufStart || pos >= bufStart + bufLen) {
            val f = file ?: throw IOException(tr("File chiuso"))
            bufStart = pos
            bufLen = f.read(buf, pos, 0, minOf(buf.size.toLong(), remaining).toInt()).coerceAtLeast(0)
            if (bufLen == 0) return C.RESULT_END_OF_INPUT
        }
        val n = minOf(length.toLong(), remaining, bufStart + bufLen - pos).toInt()
        System.arraycopy(buf, (pos - bufStart).toInt(), buffer, offset, n)
        pos += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val was = file != null
        runCatching { file?.close() }
        file = null
        opened?.close()
        opened = null
        uri = null
        if (was) transferEnded()
    }
}

/** Sceglie la sorgente dei dati in base all'indirizzo: la share per le registrazioni, la rete per il resto. */
@OptIn(UnstableApi::class)
class RoutingDataSource(private val network: DataSource, private val app: IptvApp) : DataSource {
    private var share: ShareDataSource? = null
    private val listeners = mutableListOf<TransferListener>()
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        network.addTransferListener(transferListener)
        listeners += transferListener
        share?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val ds = if (dataSpec.uri.scheme == Recordings.SCHEME) (share ?: ShareDataSource(app).also { s -> listeners.forEach { s.addTransferListener(it) }; share = s }) else network
        current = ds
        return ds.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() { current?.close(); current = null }
}

@OptIn(UnstableApi::class)
class RoutingDataSourceFactory(private val network: DataSource.Factory, private val app: IptvApp) : DataSource.Factory {
    override fun createDataSource(): DataSource = RoutingDataSource(network.createDataSource(), app)
}
