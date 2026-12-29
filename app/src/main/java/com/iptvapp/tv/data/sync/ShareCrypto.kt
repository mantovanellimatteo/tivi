package com.iptvapp.tv.data.sync

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import kotlinx.serialization.Serializable
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import com.iptvapp.tv.i18n.tr

/** Dati cifrati come stanno nel file sulla share (tutto in Base64). */
@Serializable
data class Sealed(val v: Int = 1, val salt: String, val iv: String, val data: String)

/**
 * Cifratura dei file sincronizzati sulla share (AES-256-GCM). La chiave si ricava dalle credenziali
 * della share stessa (percorso, utente, password): le TV collegate le conoscono già, chi apre
 * la cartella dal NAS senza di esse vede solo dati illeggibili.
 */
object ShareCrypto {
    private const val ITERATIONS = 120_000
    private val random = SecureRandom()
    private val keys = HashMap<String, SecretKey>()
    /** Sale di questa TV: uno per avvio, così la chiave si ricava una volta sola. */
    private val ownSalt: ByteArray by lazy { ByteArray(16).also { random.nextBytes(it) } }

    private fun material(cfg: ShareConfig): String {
        val loc = cfg.location ?: error(tr("Percorso della share non valido"))
        return listOf("tivi-sync-v1", loc.host.lowercase(), loc.port, loc.share.lowercase(), loc.folder.trim('/').lowercase(), cfg.username.trim().lowercase(), cfg.password)
            .joinToString("\n")
    }

    @Synchronized
    private fun key(cfg: ShareConfig, salt: ByteArray): SecretKey {
        val m = material(cfg)
        val id = m.hashCode().toString() + ":" + b64(salt)
        return keys.getOrPut(id) {
            val raw = runCatching {
                val spec = PBEKeySpec(m.toCharArray(), salt, ITERATIONS, 256)
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.also { spec.clearPassword() }
            }.getOrElse { pbkdf2Sha256(m.toByteArray(Charsets.UTF_8), salt, ITERATIONS) } // Android 7.1: non c'è nel sistema
            SecretKeySpec(raw, "AES")
        }
    }

    /**
     * PBKDF2-HMAC-SHA256 per una chiave da 32 byte (un solo blocco), come da RFC 8018. Serve fino ad
     * Android 7.1, dove il sistema non lo offre; dà gli stessi byte, quindi le TV si leggono a vicenda.
     */
    internal fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1)) // indice del blocco
        var u = mac.doFinal()
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }

    fun seal(cfg: ShareConfig, plain: ByteArray): Sealed = seal(key(cfg, ownSalt), plain, b64(ownSalt))

    /** Con una chiave già pronta (Google Drive): il sale non serve. */
    fun seal(key: SecretKey, plain: ByteArray, salt: String = ""): Sealed {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        return Sealed(salt = salt, iv = b64(iv), data = b64(c.doFinal(plain)))
    }

    /** Decifra; fallisce se il file è stato scritto con credenziali della share diverse. */
    fun open(cfg: ShareConfig, s: Sealed): ByteArray = open(key(cfg, unb64(s.salt)), s)

    fun open(key: SecretKey, s: Sealed): ByteArray {
        require(s.v == 1) { tr("Formato cifrato sconosciuto") }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(s.iv)))
        return c.doFinal(unb64(s.data))
    }

    /**
     * Cifratura a blocchi per i file grandi (playlist, guida): si scrive e si legge in streaming,
     * senza tenere il file in memoria. Formato: "TVS1", sale (16), prefisso del nonce (8), poi blocchi
     * [ultimo? 1 byte][lunghezza 4 byte][AES-GCM]. Il nonce di ogni blocco è prefisso + numero del blocco,
     * e il flag "ultimo" è autenticato: blocchi scambiati, tolti o un file troncato non si decifrano.
     */
    fun sealStream(cfg: ShareConfig, out: java.io.OutputStream): java.io.OutputStream {
        val salt = ownSalt
        val key = key(cfg, salt)
        val prefix = ByteArray(8).also { random.nextBytes(it) }
        out.write(STREAM_MAGIC); out.write(salt); out.write(prefix)
        return object : java.io.OutputStream() {
            private val buf = ByteArray(STREAM_CHUNK)
            private var n = 0
            private var counter = 0
            private var closed = false
            override fun write(b: Int) { if (n == buf.size) flushChunk(false); buf[n++] = b.toByte() }
            override fun write(b: ByteArray, off: Int, len: Int) {
                var o = off; var l = len
                while (l > 0) {
                    if (n == buf.size) flushChunk(false)
                    val k = minOf(l, buf.size - n)
                    System.arraycopy(b, o, buf, n, k); n += k; o += k; l -= k
                }
            }
            private fun flushChunk(last: Boolean) {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter++)))
                val flag = if (last) 1 else 0
                c.updateAAD(byteArrayOf(flag.toByte()))
                val enc = c.doFinal(buf, 0, n)
                out.write(flag)
                out.write(intBytes(enc.size))
                out.write(enc)
                n = 0
            }
            override fun close() {
                if (closed) return
                closed = true
                flushChunk(true)
                out.close()
            }
        }
    }

    /** Legge un file scritto da [sealStream]; fallisce se è rovinato, troncato o di un'altra share. */
    fun openStream(cfg: ShareConfig, input: java.io.InputStream): java.io.InputStream {
        val din = java.io.DataInputStream(input)
        val magic = ByteArray(4).also { din.readFully(it) }
        if (!magic.contentEquals(STREAM_MAGIC)) throw java.io.IOException(tr("Formato cifrato sconosciuto"))
        val salt = ByteArray(16).also { din.readFully(it) }
        val prefix = ByteArray(8).also { din.readFully(it) }
        val key = key(cfg, salt)
        return object : java.io.InputStream() {
            private var chunk = ByteArray(0)
            private var pos = 0
            private var counter = 0
            private var done = false
            private fun next(): Boolean {
                while (pos >= chunk.size) {
                    if (done) return false
                    val flag = din.read()
                    if (flag < 0) throw java.io.IOException(tr("File cifrato troncato"))
                    val len = din.readInt()
                    if (len < 16 || len > STREAM_CHUNK + 16) throw java.io.IOException(tr("Blocco cifrato non valido"))
                    val enc = ByteArray(len).also { din.readFully(it) }
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(prefix, counter++)))
                    c.updateAAD(byteArrayOf(flag.toByte()))
                    chunk = c.doFinal(enc); pos = 0
                    if (flag == 1) done = true
                }
                return true
            }
            override fun read(): Int = if (next()) chunk[pos++].toInt() and 0xff else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (!next()) return -1
                val k = minOf(len, chunk.size - pos)
                System.arraycopy(chunk, pos, b, off, k); pos += k
                return k
            }
            override fun close() = din.close()
        }
    }

    private val STREAM_MAGIC = "TVS1".toByteArray(Charsets.US_ASCII)
    private const val STREAM_CHUNK = 256 * 1024
    private fun intBytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun nonce(prefix: ByteArray, counter: Int) = prefix + intBytes(counter)

    // Base64 di okio (già presente con OkHttp): stesso formato di java.util.Base64, che però c'è solo da Android 8.
    private fun b64(b: ByteArray): String = b.toByteString().base64()
    private fun unb64(s: String): ByteArray = s.decodeBase64()?.toByteArray() ?: throw IllegalArgumentException(tr("Base64 non valido"))
}
