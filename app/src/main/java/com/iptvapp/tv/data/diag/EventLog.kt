package com.iptvapp.tv.data.diag

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Gli ultimi eventi dell'app (sincronizzazioni, errori del player, aggiornamenti), per la diagnostica. Si usa al posto di
 * [Log], a cui passa tutto. Resta solo su questa TV, fuori dai backup, e indirizzi e credenziali non ci finiscono.
 */
object EventLog {
    data class Event(val at: Long, val error: Boolean, val tag: String, val text: String, /** Volte di fila. */ val times: Int = 1)

    private const val MAX = 300
    private const val MAX_TEXT = 300
    private val events = ArrayDeque<Event>()
    private val redact = Redact()
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eventi").apply { isDaemon = true } }
    private var file: File? = null
    private var pending = false

    fun i(tag: String, text: String) { Log.i(tag, text); add(false, tag, text) }
    fun w(tag: String, text: String, e: Throwable? = null) {
        if (e != null) Log.w(tag, text, e) else Log.w(tag, text)
        add(true, tag, if (e != null) "$text (${e.javaClass.simpleName})" else text)
    }

    fun all(): List<Event> = synchronized(events) { events.toList() }

    /** Rilegge gli eventi dell'avvio precedente e annota le chiusure improvvise. */
    fun start(context: Context) {
        val f = File(context.noBackupFilesDir, "eventi.tsv")
        io.execute {
            val old = runCatching { if (f.exists()) f.readLines().mapNotNull(::parse) else emptyList() }.getOrDefault(emptyList())
            synchronized(events) { old.takeLast(MAX - events.size).asReversed().forEach { events.addFirst(it) } }
            file = f
            save()
        }
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val own = generateSequence(e) { it.cause }.take(5).flatMap { it.stackTrace.asSequence() }.filter { it.className.startsWith("com.iptvapp") }.take(3)
                    .joinToString(" < ") { "${it.className.substringAfterLast('.')}:${it.methodName}:${it.lineNumber}" }
                add(true, "TiVi", "Chiusura improvvisa: ${e.javaClass.simpleName} ${e.message.orEmpty()} [$own]")
                save()
            }
            before?.uncaughtException(t, e)
        }
    }

    private fun add(error: Boolean, tag: String, text: String) {
        val clean = redact(text.replace(Regex("\\s+"), " ")).take(MAX_TEXT)
        val now = System.currentTimeMillis()
        synchronized(events) {
            val last = events.lastOrNull()
            if (last != null && last.tag == tag && last.text == clean) { events.removeLast(); events.addLast(last.copy(at = now, times = last.times + 1)) }
            else events.addLast(Event(now, error, tag, clean))
            while (events.size > MAX) events.removeFirst()
            if (file == null || pending) return
            pending = true
        }
        // Una scrittura sola per più eventi vicini.
        io.schedule({ synchronized(events) { pending = false }; save() }, 3, TimeUnit.SECONDS)
    }

    @Synchronized private fun save() {
        val f = file ?: return
        val text = all().joinToString("\n") { "${it.at}\t${if (it.error) 1 else 0}\t${it.times}\t${it.tag}\t${it.text}" }
        runCatching { File(f.path + ".tmp").let { tmp -> tmp.writeText(text); if (!tmp.renameTo(f)) f.writeText(text) } }
    }

    private fun parse(line: String): Event? {
        val p = line.split('\t', limit = 5)
        if (p.size < 5) return null
        return Event(p[0].toLongOrNull() ?: return null, p[1] == "1", p[3], p[4], p[2].toIntOrNull() ?: 1)
    }
}
