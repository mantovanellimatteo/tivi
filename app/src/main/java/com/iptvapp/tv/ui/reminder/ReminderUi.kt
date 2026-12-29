package com.iptvapp.tv.ui.reminder

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.iptvapp.tv.IptvApp
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.reminder.Reminder
import com.iptvapp.tv.ui.components.ActionDialog
import com.iptvapp.tv.ui.components.DialogAction
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang

/** Quanto prima dell'inizio compare l'avviso. */
private const val LEAD = 60_000L

/** Voce "Avvisami" / "Togli l'avviso" per un programma che deve ancora iniziare (altrimenti null). */
fun reminderAction(app: IptvApp, ch: ChannelEntity, p: ChannelProgramme, now: Long, notify: (String) -> Unit): DialogAction? {
    if (p.start <= now) return null
    val r = app.reminders
    return if (r.has(ch.id, p.start)) DialogAction(tr("Togli l'avviso"), Icons.Rounded.NotificationsOff) {
        r.remove(ch.id, p.start); notify(tr("Avviso tolto"))
    } else DialogAction(tr("Avvisami quando inizia"), Icons.Rounded.NotificationsActive) {
        r.add(ch, p); notify(tr("Ti avviso alle {0}, con TiVì aperta", hhmm(maxOf(now, p.start - LEAD))))
    }
}

/**
 * Mostra l'avviso del prossimo promemoria un minuto prima dell'inizio, sopra qualunque schermata
 * (anche il video e il salvaschermo, che si chiude). Con l'app chiusa non compare: se la si apre
 * a programma iniziato, l'avviso arriva subito.
 */
@Composable
fun ReminderHost(onOpenChannel: (String) -> Unit) {
    val app = LocalContext.current.app
    val items by app.reminders.items.collectAsState()
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = life.isAtLeast(Lifecycle.State.STARTED)
    var due by remember { mutableStateOf<Reminder?>(null) }
    LaunchedEffect(items, started) {
        if (!started) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val next = items.filter { it.stop > now }.minByOrNull { it.start } ?: return@LaunchedEffect
        val wait = next.start - LEAD - now
        if (wait > 0) delay(wait)
        app.idle.screensaver.value = false
        due = next
    }
    val r = due ?: return
    val now = System.currentTimeMillis()
    fun done() { app.reminders.remove(r.channelId, r.start); due = null }
    ActionDialog(
        title = r.title,
        subtitle = if (r.start > now) tr("Sta per iniziare su {0} ({1})", r.channelName, hhmm(r.start)) else tr("È iniziato alle {0} su {1}", hhmm(r.start), r.channelName),
        actions = listOf(
            DialogAction(tr("Vai al canale"), Icons.Rounded.PlayArrow) { done(); onOpenChannel(r.channelId) },
            DialogAction(tr("Chiudi"), Icons.Rounded.Close) { done() },
        ),
        onDismiss = { done() },
    )
}

private val fmt by perLang { SimpleDateFormat("HH:mm", Lang.locale) }
private fun hhmm(t: Long) = fmt.format(Date(t))
