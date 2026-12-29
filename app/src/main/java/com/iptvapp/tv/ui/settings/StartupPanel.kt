package com.iptvapp.tv.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.data.power.PowerControl
import com.iptvapp.tv.data.settings.WeatherPlace
import com.iptvapp.tv.ui.components.FocusSurface
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.TvTextField
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

private val SCREENSAVER_CHOICES = listOf(0, 2, 5, 10, 15, 30)
private val TIMER_CHOICES = listOf(15, 30, 60, 90, 120)

/** Impostazioni › Avvio e spegnimento: ultimo canale all'apertura, salvaschermo, meteo e timer. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StartupPanel(wizard: Boolean = false) {
    val context = LocalContext.current
    val app = context.app
    val scope = rememberCoroutineScope()
    val s = rememberAppSettings()
    val first = remember { FocusRequester() }
    // Pulsante che resta: riceve il fuoco quando "Annulla" sparisce.
    val timerFocus = remember { FocusRequester() }

    // Il permesso si concede in una schermata di sistema: al ritorno si rilegge.
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val canSleep = remember(resumed) { PowerControl.canSleep(context) }

    val deadline by app.sleepTimer.deadline.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(deadline) { while (deadline != null) { now = System.currentTimeMillis(); delay(5_000) } }

    var permMsg by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.focusProperties { enter = { first } }.focusGroup().verticalScroll(rememberScrollState()).padding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!wizard) Text(tr("Avvio e spegnimento"), style = MaterialTheme.typography.headlineMedium)

        SwitchRow(
            tr("Apri sull'ultimo canale"), tr("All'apertura dell'app e dopo lo standby riparte la diretta, come accendendo la TV"),
            s.openLastChannel, first,
        ) { scope.launch { app.settings.setOpenLastChannel(!s.openLastChannel) } }

        if (!wizard && com.iptvapp.tv.data.home.HomeRow.supported(context)) SwitchRow(
            tr("Mostra nella Home della TV"), tr("Ultimo canale, film e serie iniziati in «Continua a guardare». Mai quelli nascosti."),
            s.homeRow, null,
        ) { scope.launch { app.settings.setHomeRow(!s.homeRow) } }

        // Salvaschermo
        Section(tr("Salvaschermo"), tr("Nei menu, dopo un po' senza usare il telecomando: orologio, meteo e le ultime aggiunte. Mai sopra un video."))
        ValueRow(tr("Parte dopo"), if (s.screensaverMinutes == 0) tr("Mai") else tr("{0} minuti", s.screensaverMinutes)) {
            val i = SCREENSAVER_CHOICES.indexOf(s.screensaverMinutes)
            scope.launch { app.settings.setScreensaverMinutes(SCREENSAVER_CHOICES[(i + 1) % SCREENSAVER_CHOICES.size]) }
        }
        if (wizard) PillButton(tr("Prova il salvaschermo"), Icons.Rounded.Slideshow, onClick = { app.idle.screensaver.value = true })
        else WeatherSection()

        // Timer di spegnimento
        Section(tr("Timer di spegnimento"), if (wizard) tr("Lo avvii quando serve da Impostazioni › Avvio e spegnimento. Perché spenga davvero la TV, consenti qui lo standby.") else tr("Un minuto prima compare un avviso per annullarlo o rimandarlo."))
        val end = deadline
        if (!wizard) {
        Text(
            if (end == null) tr("Spento")
            else tr("Spegne alle {0} (tra {1} min)", SimpleDateFormat("HH:mm", Lang.locale).format(Date(end)), ((end - now) / 60_000 + 1).coerceAtLeast(1)),
            style = MaterialTheme.typography.titleMedium, color = if (end == null) AppColors.TextSecondary else AppColors.Primary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TIMER_CHOICES.forEachIndexed { i, m ->
                PillButton(
                    // Senza icona: cinque scelte e "Annulla" stanno su una riga.
                    if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60}", if (i == 0) Icons.Rounded.Timer else null,
                    focusRequester = if (i == 0) timerFocus else null, onClick = { app.sleepTimer.start(m) },
                )
            }
            if (end != null) PillButton(tr("Annulla"), Icons.Rounded.TimerOff, onClick = { runCatching { timerFocus.requestFocus() }; app.sleepTimer.cancel() })
        }
        }
        Text(
            if (canSleep) tr("La TV va in standby allo scadere; con HDMI-CEC attivo si spegne anche il televisore.")
            else tr("Senza il permesso qui sotto, allo scadere TiVì si chiude e ferma il video; lo standby lo decide poi Google TV."),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            // Un solo pulsante che cambia scritta: il fuoco non si perde.
            PillButton(
                if (canSleep) tr("Togli il permesso di spegnimento") else tr("Consenti di spegnere la TV"),
                if (canSleep) Icons.Rounded.Close else Icons.Rounded.PowerSettingsNew,
                onClick = {
                    if (canSleep) { PowerControl.revoke(context); scope.launch { delay(300); resumed++ } }
                    else {
                        val i = PowerControl.requestIntent(context)
                        permMsg = if (i == null) tr("Questo dispositivo non offre la richiesta del permesso.") else try {
                            context.startActivity(i); null
                        } catch (e: ActivityNotFoundException) { tr("Questo dispositivo non offre la richiesta del permesso.") }
                    }
                },
            )
        }
        Text(
            if (canSleep) tr("Permesso attivo: TiVì può solo bloccare lo schermo. Per disinstallare l'app va prima tolto il permesso.")
            else tr("Android chiede di attivare TiVì come amministratore del dispositivo, solo per bloccare lo schermo."),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextTertiary,
        )
        permMsg?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Live) }
    }
}

@Composable
internal fun Section(title: String, text: String) {
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
}

/** Riga con titolo e valore a destra: OK passa al valore successivo (o sceglie la riga). */
@Composable
internal fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    FocusSurface(onClick = onClick, shape = AppShapes.Card, focusedScale = 1.02f, ringWidth = 0.dp, modifier = Modifier.fillMaxWidth().height(56.dp)) { focused ->
        val fg = if (focused) AppColors.OnFocusFill else AppColors.TextPrimary
        Row(
            Modifier.fillMaxSize().background(if (focused) AppColors.FocusFill else AppColors.tint(0.05f), AppShapes.Card).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = fg, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.titleSmall, color = if (focused) fg else AppColors.Primary)
        }
    }
}

/** Località per il meteo del salvaschermo (cerca per nome, poi si sceglie fra i risultati). */
@Composable
fun WeatherSection(firstFocus: FocusRequester? = null, showTry: Boolean = true) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val s = rememberAppSettings()
    // Pulsante che resta: riceve il fuoco quando quello premuto sparisce.
    val searchFocus = remember { FocusRequester() }
    val city = rememberTextFieldState()
    var results by remember { mutableStateOf<List<WeatherPlace>>(emptyList()) }
    var weatherMsg by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            tr("Meteo: ") + (s.weather?.name ?: tr("nessuna località")),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        TvTextField(tr("Località per il meteo"), city, placeholder = tr("Es. Bologna"), focusRequester = firstFocus)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Cerca"), Icons.Rounded.Search, focusRequester = searchFocus, onClick = {
                val q = city.text.toString().trim()
                if (q.isEmpty()) return@PillButton
                weatherMsg = tr("Cerco…")
                scope.launch {
                    runCatching { app.weather.search(q) }
                        .onSuccess { results = it; weatherMsg = if (it.isEmpty()) tr("Nessuna località trovata.") else tr("Scegli la località:") }
                        .onFailure { weatherMsg = tr("Servizio meteo non raggiungibile ({0}).", it.message) }
                }
            })
            if (s.weather != null) PillButton(tr("Togli il meteo"), Icons.Rounded.Close, onClick = {
                runCatching { searchFocus.requestFocus() }
                scope.launch { app.settings.setWeather(null) }
                results = emptyList(); weatherMsg = null
            })
            if (showTry) PillButton(tr("Prova il salvaschermo"), Icons.Rounded.Slideshow, onClick = { app.idle.screensaver.value = true })
        }
        weatherMsg?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary) }
        results.forEach { place ->
            ValueRow(place.name, "") {
                runCatching { searchFocus.requestFocus() }
                scope.launch { app.settings.setWeather(place) }
                results = emptyList()
                city.setTextAndPlaceCursorAtEnd("")
                weatherMsg = tr("Meteo impostato: {0}", place.name)
            }
        }

    }
}
