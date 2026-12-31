package com.iptvapp.tv.data.reminder

import android.content.Context
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.epg.ChannelProgramme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** "Avvisami": un programma della guida da segnalare poco prima che inizi. */
@Serializable
data class Reminder(
    val channelId: String,
    val channelName: String,
    val title: String,
    val start: Long,
    val stop: Long,
)

/**
 * Promemoria di questa TV (non si sincronizzano: l'avviso compare sulla TV dove lo si è chiesto).
 * Compaiono mentre TiVì è aperta, anche sopra il video; quelli passati si tolgono da soli.
 */
class Reminders(context: Context) {
    private val prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Reminder>> = _items

    private fun load(): List<Reminder> = runCatching {
        json.decodeFromString<List<Reminder>>(prefs.getString(KEY, null) ?: "[]")
    }.getOrDefault(emptyList()).filter { it.stop > System.currentTimeMillis() }

    private fun save(list: List<Reminder>) {
        _items.value = list.sortedBy { it.start }
        prefs.edit().putString(KEY, json.encodeToString(_items.value)).apply()
    }

    fun has(channelId: String, start: Long) = _items.value.any { it.channelId == channelId && it.start == start }

    fun add(ch: ChannelEntity, p: ChannelProgramme) {
        if (has(ch.id, p.start)) return
        val now = System.currentTimeMillis()
        save(_items.value.filter { it.stop > now } + Reminder(ch.id, ch.name, p.title, p.start, p.stop))
    }

    fun remove(channelId: String, start: Long) = save(_items.value.filterNot { it.channelId == channelId && it.start == start })

    /** Canali che hanno cambiato codice (vecchio → nuovo). */
    fun rename(ids: Map<String, String>) {
        if (_items.value.any { it.channelId in ids }) save(_items.value.map { it.copy(channelId = ids[it.channelId] ?: it.channelId) })
    }

    private companion object { const val KEY = "items" }
}
