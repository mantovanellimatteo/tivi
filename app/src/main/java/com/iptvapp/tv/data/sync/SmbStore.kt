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

/**
 * Accesso a una cartella su share SMB (NAS, Windows, Samba). Ogni operazione apre e chiude
 * la connessione: la sincronizzazione è rara e così non restano sessioni appese se la rete cade.
 */
class SmbStore(private val cfg: ShareConfig) {
    private val loc = cfg.location ?: throw IOException("Percorso della share non valido")

    /** Esegue [block] dentro la cartella dell'app (creata se manca). I percorsi sono relativi a quella cartella. */
    suspend fun <T> use(block: Folder.() -> T): T = withContext(Dispatchers.IO) {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(20, TimeUnit.SECONDS)
            .build()
        try {
            SMBClient(config).use { client ->
                client.connect(loc.host, loc.port).use { conn ->
                    val user = cfg.username.trim()
                    val domain = if ('\\' in user) user.substringBefore('\\') else ""
                    val name = user.substringAfter('\\')
                    val auth = if (user.isEmpty()) AuthenticationContext.guest()
                    else AuthenticationContext(name, cfg.password.toCharArray(), domain)
                    conn.authenticate(auth).use { session ->
                        val share = session.connectShare(loc.share) as? DiskShare ?: throw IOException("\"${loc.share}\" non è una cartella condivisa")
                        share.use { Folder(it, loc.folder.replace('/', '\\')).apply { ensure("") }.block() }
                    }
                }
            }
        } catch (e: SMBApiException) {
            throw IOException(describe(e.status), e)
        } catch (e: java.net.UnknownHostException) {
            throw IOException("NAS \"${loc.host}\" non trovato in rete", e)
        } catch (e: java.net.ConnectException) {
            throw IOException("Il NAS \"${loc.host}\" non risponde (porta ${loc.port})", e)
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("Il NAS \"${loc.host}\" non risponde", e)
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
                if (size > MAX_FILE) throw IOException("File troppo grande sulla share: $rel")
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
            NtStatus.STATUS_LOGON_FAILURE -> "Utente o password non validi"
            NtStatus.STATUS_ACCESS_DENIED -> "Accesso negato: l'utente non ha i permessi sulla cartella"
            NtStatus.STATUS_BAD_NETWORK_NAME -> "Cartella condivisa non trovata sul NAS"
            NtStatus.STATUS_ACCOUNT_DISABLED -> "Account non abilitato sul NAS"
            NtStatus.STATUS_DISK_FULL -> "Spazio esaurito sulla share"
            else -> "Errore della share (${status ?: "sconosciuto"})"
        }
    }
}
