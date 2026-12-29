package com.iptvapp.tv.ui.catchup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.db.ChannelEntity
import com.iptvapp.tv.data.epg.ChannelProgramme
import com.iptvapp.tv.data.epg.withoutOverlaps
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.RemoteImage
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import kotlinx.coroutines.android.awaitFrame
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.perLang

private const val HOUR = 3600_000L
private const val DAY = 24 * HOUR

private class Slot(val start: Long, val stop: Long, val title: String, val detail: String?)

private fun dayStart(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Programmi passati di un canale, un giorno alla volta (il più recente in alto). */
@Composable
fun CatchupChannelScreen(channelId: String) {
    val app = LocalContext.current.app
    val nav = LocalCatchupNav.current
    val ch by produceState<ChannelEntity?>(null, channelId) { value = app.db.content().channel(channelId) }
    val c = ch ?: return
    val now = remember { System.currentTimeMillis() }
    val days = (0..c.catchupDays.coerceIn(1, 7)).map { dayStart(now) - it * DAY }
    var dayIndex by rememberSaveable { mutableIntStateOf(0) }
    val from = days[dayIndex]
    val slots by produceState<List<Slot>?>(null, from) {
        val progs: List<ChannelProgramme> = app.epgDb.epg().range(listOf(c.id), from, from + DAY).withoutOverlaps()
            .filter { it.start < now && it.start >= now - c.catchupDays * DAY - HOUR }
        value = if (progs.isNotEmpty()) {
            progs.sortedByDescending { it.start }.map { p ->
                Slot(p.start, p.stop, p.title, listOfNotNull(p.episode, p.subtitle?.takeIf { it != p.title }, p.description).joinToString(" · ").ifBlank { null })
            }
        } else {
            // Senza guida: fasce di un'ora.
            (0 until 24).map { from + it * HOUR }.filter { it < now && it >= now - c.catchupDays * DAY }
                .sortedDescending().map { s -> Slot(s, s + HOUR, tr("Dalle {0} alle {1}", hhmm(s), hhmm(s + HOUR)), null) }
        }
    }
    val dayFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { awaitFrame(); runCatching { dayFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(top = Spacing.ScreenV)) {
        Row(Modifier.padding(horizontal = Spacing.ScreenH), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp, 60.dp).background(AppColors.SurfaceHigh, AppShapes.Card), contentAlignment = Alignment.Center) {
                RemoteImage(c.logo, 84.dp, 50.dp, Modifier.size(84.dp, 50.dp), contentScale = ContentScale.Fit)
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.headlineMedium)
                Text(tr("Catchup · ultimi {0} giorni", c.catchupDays), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
            }
            com.iptvapp.tv.ui.components.VpnKey()
        }
        Spacer(Modifier.height(18.dp))
        LazyRow(
            Modifier.focusRestorer(dayFocus), contentPadding = PaddingValues(horizontal = Spacing.ScreenH),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(days) { i, d ->
                PillButton(
                    dayLabel(d, now), null, selected = i == dayIndex,
                    onClick = { dayIndex = i }, onFocus = { dayIndex = i }, focusRequester = if (i == 0) dayFocus else null,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        val list = slots
        when {
            list == null -> Unit
            list.isEmpty() -> Text(tr("Nessun programma disponibile in questo giorno."), color = AppColors.TextSecondary, modifier = Modifier.padding(horizontal = Spacing.ScreenH))
            else -> LazyColumn(
                Modifier.focusRestorer(listFocus), contentPadding = PaddingValues(start = Spacing.ScreenH, end = Spacing.ScreenH, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(list, key = { _, s -> s.start }) { i, s ->
                    SlotRow(s, now, if (i == 0) listFocus else null) { nav.play(c.id, s.start, s.stop) }
                }
            }
        }
    }
}

@Composable
private fun SlotRow(s: Slot, now: Long, requester: FocusRequester?, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, focusRequester = requester, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, modifier = Modifier.fillMaxWidth().height(72.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxSize().background(if (focused) AppColors.FocusFill else AppColors.tint(0.05f), AppShapes.Card).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text("${hhmm(s.start)}", style = MaterialTheme.typography.titleMedium, color = if (focused) fg else AppColors.Primary, modifier = Modifier.width(64.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.detail != null) Text(s.detail, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.stop > now) Text(tr("IN ONDA"), style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier.background(AppColors.Live, AppShapes.Small).padding(horizontal = 6.dp, vertical = 1.dp))
            else Text("${(s.stop - s.start) / 60_000} min", style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.7f))
        }
    }
}

private val timeFmt by perLang { SimpleDateFormat("HH:mm", Lang.locale) }
private val dayFmt by perLang { SimpleDateFormat("EEE d MMM", Lang.locale) }
private fun hhmm(t: Long) = timeFmt.format(Date(t))
private fun dayLabel(d: Long, now: Long) = when ((dayStart(now) - d) / DAY) {
    0L -> tr("Oggi")
    1L -> tr("Ieri")
    else -> dayFmt.format(Date(d)).replaceFirstChar { it.titlecase(Lang.locale) }
}
