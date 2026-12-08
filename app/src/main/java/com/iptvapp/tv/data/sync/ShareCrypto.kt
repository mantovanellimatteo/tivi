package com.iptvapp.tv.data.sync

import java.util.Base64
import kotlinx.serialization.Serializable
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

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
        val loc = cfg.location ?: error("Percorso della share non valido")
        return listOf("tivi-sync-v1", loc.host.lowercase(), loc.port, loc.share.lowercase(), loc.folder.trim('/').lowercase(), cfg.username.trim().lowercase(), cfg.password)
            .joinToString("\n")
    }

    @Synchronized
    private fun key(cfg: ShareConfig, salt: ByteArray): SecretKey {
        val m = material(cfg)
        val id = m.hashCode().toString() + ":" + b64(salt)
        return keys.getOrPut(id) {
            val spec = PBEKeySpec(m.toCharArray(), salt, ITERATIONS, 256)
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            spec.clearPassword()
            SecretKeySpec(raw, "AES")
        }
    }

    fun seal(cfg: ShareConfig, plain: ByteArray): Sealed {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(cfg, ownSalt), GCMParameterSpec(128, iv))
        return Sealed(salt = b64(ownSalt), iv = b64(iv), data = b64(c.doFinal(plain)))
    }

    /** Decifra; fallisce se il file è stato scritto con credenziali della share diverse. */
    fun open(cfg: ShareConfig, s: Sealed): ByteArray {
        require(s.v == 1) { "Formato cifrato sconosciuto" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(cfg, unb64(s.salt)), GCMParameterSpec(128, unb64(s.iv)))
        return c.doFinal(unb64(s.data))
    }

    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
}
