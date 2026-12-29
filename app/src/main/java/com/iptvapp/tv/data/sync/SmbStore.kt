package com.iptvapp.tv.data.sync

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.fileinformation.FileDirectoryInformation
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import com.iptvapp.tv.i18n.tr

/**
 * Accesso a una cartella su share SMB (NAS, Windows, Samba). Ogni operazione apre e chiude
 * la connessione: la sincronizzazione è rara e così non restano sessioni appese se la rete cade.
 */
class SmbStore(private val cfg: ShareConfig) {
    private val loc = cfg.location ?: throw IOException(tr("Percorso della share non valido"))

    /** Esegue [block] dentro la cartella dell'app (creata se manca). I percorsi sono relativi a quella cartella. */
    suspend fun <T> use(block: Folder.() -> T): T = withContext(Dispatchers.IO) { blocking(block) }

    /** Come [use], ma bloccante: per chi lavora già su un proprio thread (registrazioni, lettura dei video). */
    fun <T> blocking(block: Folder.() -> T): T = try {
        open().use { it.folder.block() }
    } catch (e: SMBApiException) {
        throw IOException(describe(e.status), e)
    } catch (e: java.net.UnknownHostException) {
        throw IOException(tr("NAS \"{0}\" non trovato in rete", loc.host), e)
    } catch (e: java.net.ConnectException) {
        throw IOException(tr("Il NAS \"{0}\" non risponde (porta {1})", loc.host, loc.port), e)
    } catch (e: java.net.SocketTimeoutException) {
        throw IOException(tr("Il NAS \"{0}\" non risponde", loc.host), e)
    }

    /** Connessione aperta sulla cartella dell'app: va chiusa da chi la apre. */
    class Opened(private val closeables: List<AutoCloseable>, val folder: Folder) : java.io.Closeable {
        override fun close() { closeables.asReversed().forEach { runCatching { it.close() } } }
    }

    fun open(): Opened {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
        val opened = mutableListOf<AutoCloseable>()
        try {
            val client = SMBClient(config).also { opened += it }
            val conn = client.connect(loc.host, loc.port).also { opened += it }
            val user = cfg.username.trim()
            val domain = if ('\\' in user) user.substringBefore('\\') else ""
            val name = user.substringAfter('\\')
            val auth = if (user.isEmpty()) AuthenticationContext.guest()
            else AuthenticationContext(name, cfg.password.toCharArray(), domain)
            val session = conn.authenticate(auth).also { opened += it }
            val share = session.connectShare(loc.share) as? DiskShare ?: throw IOException(tr("\"{0}\" non è una cartella condivisa", loc.share))
            opened += share
            return Opened(opened, Folder(share, loc.folder.replace('/', '\\')).apply { ensure("") })
        } catch (e: Throwable) {
            opened.asReversed().forEach { runCatching { it.close() } }
            throw e
        }
    }

    class Folder(private val share: DiskShare, private val base: String) {
        /** Alcuni server rispondono "file inesistente" invece di "percorso non trovato": per noi è "non c'è". */
        private inline fun exists(check: () -> Boolean): Boolean = try { check() } catch (e: SMBApiException) {
            if (e.status in MISSING) false else throw e
        }
        private fun folderExists(p: String) = exists { share.folderExists(p) }
        private fun fileExists(p: String) = exists { share.fileExists(p) }

        private fun full(rel: String) = listOf(base, rel.replace('/', '\\')).filter { it.isNotEmpty() }.joinToString("\\")

        /** Crea la cartella (e quelle intermedie) se non esistono. */
        fun ensure(rel: String) {
            var acc = ""
            full(rel).split('\\').filter { it.isNotEmpty() }.forEach { seg ->
                acc = if (acc.isEmpty()) seg else "$acc\\$seg"
                if (!folderExists(acc)) share.mkdir(acc)
            }
        }

        fun list(rel: String): List<String> =
            if (!folderExists(full(rel))) emptyList()
            // Formato d'elenco più semplice: compatibile anche con server SMB essenziali.
            else share.list(full(rel), FileDirectoryInformation::class.java).map { it.fileName }.filter { it != "." && it != ".." }

        fun read(rel: String): ByteArray? {
            val p = full(rel)
            if (!fileExists(p)) return null
            // Si legge esattamente la dimensione del file: non si dipende da come il server segnala la fine.
            return share.openFile(p, setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { f ->
                val size = f.fileInformation.standardInformation.endOfFile
                if (size > MAX_FILE) throw IOException(tr("File troppo grande sulla share: {0}", rel))
                val buf = ByteArray(size.toInt())
                var off = 0
                while (off < buf.size) {
                    val n = f.read(buf, off.toLong(), off, buf.size - off)
                    if (n <= 0) break
                    off += n
                }
                if (off == buf.size) buf else buf.copyOf(off)
            }
        }

        fun delete(rel: String) {
            val p = full(rel)
            if (fileExists(p)) share.rm(p)
        }

        /** File aperto per aggiungere in coda (creato se manca): per le registrazioni, che crescono per ore. */
        fun appendStream(rel: String): java.io.OutputStream {
            val f = share.openFile(full(rel), setOf(AccessMask.GENERIC_WRITE, AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN_IF, null)
            val out = f.getOutputStream(true)
            return object : java.io.FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
                override fun close() { try { out.close() } finally { f.close() } }
            }
        }

        fun size(rel: String): Long = if (!fileExists(full(rel))) -1 else
            share.getFileInformation(full(rel)).standardInformation.endOfFile

        /** Ultima modifica del file (millisecondi), 0 se non c'è. */
        fun modified(rel: String): Long = if (!fileExists(full(rel))) 0 else
            share.getFileInformation(full(rel)).basicInformation.lastWriteTime.toEpochMillis()

        /** File aperto in lettura (per riprodurre una registrazione). */
        fun openRead(rel: String): com.hierynomus.smbj.share.File =
            share.openFile(full(rel), setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)

        /** Lettura in streaming di un file grande; null se non c'è. Chiudendo lo stream si chiude il file. */
        fun readStream(rel: String): java.io.InputStream? {
            val p = full(rel)
            if (!fileExists(p)) return null
            val f = share.openFile(p, setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
            val input = f.inputStream
            return object : java.io.FilterInputStream(java.io.BufferedInputStream(input, 1 shl 20)) {
                override fun close() { try { super.close() } finally { f.close() } }
            }
        }

        /** Scrittura atomica in streaming (file grandi): temporaneo, poi rinomina. */
        fun writeStream(rel: String, block: (java.io.OutputStream) -> Unit) {
            val p = full(rel)
            val tmp = "$p.tmp"
            share.openFile(tmp, setOf(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { f ->
                java.io.BufferedOutputStream(f.outputStream, 1 shl 20).let { out ->
                    // Lo stream di chi scrive viene chiuso da [block]; il file resta aperto per la rinomina.
                    block(object : java.io.FilterOutputStream(out) {
                        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
                    })
                }
                f.rename(p, true)
            }
        }

        /** Cancella una cartella con tutto quello che contiene (se c'è). */
        fun deleteDir(rel: String) {
            val p = full(rel)
            if (folderExists(p)) share.rmdir(p, true)
        }

        /** Scrittura atomica: file temporaneo e poi rinomina, così chi legge non vede mai un file a metà. */
        fun write(rel: String, bytes: ByteArray) {
            val p = full(rel)
            val tmp = "$p.tmp"
            share.openFile(tmp, setOf(AccessMask.GENERIC_WRITE, AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { f ->
                f.outputStream.use { it.write(bytes) }
                f.rename(p, true)
            }
        }
    }

    companion object {
        private const val MAX_FILE = 32L * 1024 * 1024
        private val MISSING = setOf(NtStatus.STATUS_NO_SUCH_FILE, NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND)

        fun describe(status: NtStatus?): String = when (status) {
            NtStatus.STATUS_LOGON_FAILURE -> tr("Utente o password non validi")
            NtStatus.STATUS_ACCESS_DENIED -> tr("Accesso negato: l'utente non ha i permessi sulla cartella")
            NtStatus.STATUS_BAD_NETWORK_NAME -> tr("Cartella condivisa non trovata sul NAS")
            NtStatus.STATUS_ACCOUNT_DISABLED -> tr("Account non abilitato sul NAS")
            NtStatus.STATUS_DISK_FULL -> tr("Spazio esaurito sulla share")
            else -> tr("Errore della share ({0})", status ?: tr("sconosciuto"))
        }
    }
}
