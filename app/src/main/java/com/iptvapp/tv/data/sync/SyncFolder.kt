package com.iptvapp.tv.data.sync

/** Cartella dove le TV si scambiano i file: sulla share (sync/) o su Google Drive. Chiamate bloccanti. */
interface SyncFolder {
    fun list(): List<String>
    fun read(name: String): ByteArray?
    fun write(name: String, bytes: ByteArray)
    fun delete(name: String)
    /** Ultima modifica del file (millisecondi), 0 se non c'è. */
    fun modified(name: String): Long
    fun seal(plain: ByteArray): Sealed
    fun open(s: Sealed): ByteArray
}

/** La cartella sync/ sulla share. */
class SmbSyncFolder(private val cfg: ShareConfig, private val f: SmbStore.Folder) : SyncFolder {
    init { f.ensure("sync") }
    override fun list() = f.list("sync")
    override fun read(name: String) = f.read("sync/$name")
    override fun write(name: String, bytes: ByteArray) = f.write("sync/$name", bytes)
    override fun delete(name: String) = f.delete("sync/$name")
    override fun modified(name: String) = f.modified("sync/$name")
    override fun seal(plain: ByteArray) = ShareCrypto.seal(cfg, plain)
    override fun open(s: Sealed) = ShareCrypto.open(cfg, s)
}
