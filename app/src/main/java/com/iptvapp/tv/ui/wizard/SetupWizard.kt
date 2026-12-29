package com.iptvapp.tv.ui.wizard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.android.awaitFrame
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.app
import com.iptvapp.tv.ui.components.PillButton
import com.iptvapp.tv.ui.components.rememberAppSettings
import com.iptvapp.tv.ui.settings.AppearancePanel
import com.iptvapp.tv.ui.settings.DRIVE_AVAILABLE
import com.iptvapp.tv.ui.settings.DrivePanel
import com.iptvapp.tv.ui.settings.SharingChoice
import com.iptvapp.tv.ui.settings.LanguageChoice
import com.iptvapp.tv.ui.settings.MetaPanel
import com.iptvapp.tv.ui.settings.SharePanel
import com.iptvapp.tv.ui.settings.StartupPanel
import com.iptvapp.tv.ui.settings.TvNamePanel
import com.iptvapp.tv.ui.settings.WeatherSection
import com.iptvapp.tv.ui.sources.SourceEditScreen
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.ui.theme.Spacing
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang

private class Step(val title: String, val text: String)

private val DRIVE_TEXT get() = tr("Non hai un NAS? Le TV collegate allo stesso account Google condividono impostazioni, playlist, preferiti e il punto in cui hai lasciato film ed episodi. Se un'altra TV con TiVì usa già Drive, collega lo stesso account e il resto arriva da solo. Con Drive non si può registrare: se hai una share di rete scegli quella. Puoi anche saltare e decidere più avanti dalle Impostazioni.")

private const val NAME = 0
private const val SHARING = 1
private const val SOURCE = 2
private const val META = 3
private const val LOOK = 4

private val STEPS by perLang { listOf(
    Step(
        tr("Come si chiama questa TV?"),
        tr("Se in casa hai più TV con TiVì, il nome serve a riconoscerle: scegli la stanza oppure scrivi quello che vuoi. Dai a ogni TV un nome diverso. Si cambia quando vuoi da Impostazioni › Condivisione."),
    ),
    Step(
        if (DRIVE_AVAILABLE) tr("Allinea le tue TV (facoltativo)") else tr("Share di rete (facoltativa)"),
        tr("La share è una cartella condivisa sul NAS o su un computer di casa, ad esempio smb://nas/video/TiVi. TiVì ci salva impostazioni, playlist, preferiti e il punto in cui hai lasciato film ed episodi: così tutte le TV di casa restano allineate e riprendi da dove eri rimasto anche cambiando stanza. Lì finiranno anche le registrazioni. Se in casa c'è già una TV con TiVì, scrivi la stessa cartella e il resto arriva da solo. ") +
            (if (DRIVE_AVAILABLE) tr("Non hai un NAS? Scegli Google Drive, oppure salta.") else tr("Non hai un NAS? Salta: si collega quando vuoi dalle Impostazioni.")),
    ),
    Step(
        tr("La tua playlist"),
        tr("È l'elenco di canali, film e serie del tuo abbonamento: un link M3U oppure indirizzo, utente e password di un server Xtream. Dopo il salvataggio TiVì la scarica mentre prosegui. Puoi scriverla anche dal telefono inquadrando il QR."),
    ),
    Step(
        tr("Copertine e trame (facoltativo)"),
        tr("Con una chiave gratuita di TMDB film e serie mostrano trama in italiano, cast, voti, sfondi e trailer; senza, restano i dati del tuo provider. Si crea in un paio di minuti su themoviedb.org › Impostazioni › API."),
    ),
    Step(
        tr("Tema e meteo"),
        tr("Scegli i colori dell'interfaccia (il video resta sempre su fondo nero) e la città per il meteo che compare nel salvaschermo."),
    ),
    Step(
        tr("Avvio e spegnimento"),
        tr("Come accendere la TV: all'apertura TiVì riparte dall'ultimo canale visto. Nei menu, dopo un po' senza usare il telecomando, parte il salvaschermo. Il permesso di spegnimento serve al timer per mettere la TV in standby."),
    ),
) }

/** Procedura guidata del primo avvio: un passo per volta, con i pallini dell'avanzamento in alto. */
@Composable
fun SetupWizard(onFinish: () -> Unit) {
    val app = LocalContext.current.app
    val s = rememberAppSettings()
    val share by app.shareConfig.config.collectAsState(initial = null)
    val drive by app.driveConfig.config.collectAsState(initial = null)
    /** Share e Drive sono alternativi: si mostra il pannello di uno solo. */
    var driveTab by rememberSaveable { mutableStateOf(false) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf<String?>(null) }
    val nextFocus = remember { FocusRequester() }
    val hasSource = s.activeSource != null
    val shareOn = share?.enabled == true || drive?.active == true
    val onDrive = drive?.active == true && share?.enabled != true

    BackHandler(enabled = step > 0) { step--; hint = null }
    fun next() { hint = null; if (step < STEPS.lastIndex) step++ else onFinish() }

    // Ad ogni passo il fuoco parte dal pulsante principale (la playlist mette da sé il fuoco sul primo campo).
    LaunchedEffect(step) { if (step != SOURCE) { awaitFrame(); runCatching { nextFocus.requestFocus() } } }

    val st = STEPS[step]
    Column(Modifier.fillMaxSize().padding(horizontal = Spacing.ScreenH, vertical = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dots(STEPS.size, step)
            Spacer(Modifier.width(16.dp))
            Text(tr("Passo {0} di {1}", step + 1, STEPS.size), style = MaterialTheme.typography.labelLarge, color = AppColors.TextTertiary)
        }
        Spacer(Modifier.height(10.dp))
        Text(st.title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(4.dp))
        Text(if (step == SHARING && driveTab) DRIVE_TEXT else st.text, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, modifier = Modifier.widthIn(max = 860.dp))
        Spacer(Modifier.height(14.dp))
        if (step == SHARING && DRIVE_AVAILABLE) {
            SharingChoice(driveTab) { driveTab = it }
            Spacer(Modifier.height(12.dp))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(step) {
                when (step) {
                    NAME -> Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        TvNamePanel()
                        Text(tr("Lingua"), style = MaterialTheme.typography.titleMedium)
                        LanguageChoice()
                    }
                    SHARING -> if (driveTab) DrivePanel(showOthers = false) else SharePanel(showHeader = false)
                    SOURCE -> SourceEditScreen(s.activeSource?.id, onDone = ::next, embedded = true)
                    META -> MetaPanel(showHeader = false)
                    LOOK -> Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { AppearancePanel(showHeader = false) }
                        Spacer(Modifier.width(36.dp))
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text(tr("Meteo"), style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(8.dp))
                            WeatherSection(showTry = false)
                        }
                    }
                    else -> StartupPanel(wizard = true)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step > 0) PillButton(tr("Indietro"), Icons.AutoMirrored.Rounded.ArrowBack, onClick = { step--; hint = null })
            Spacer(Modifier.weight(1f))
            hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AppColors.Live) }
            if (step == SHARING && shareOn && hasSource) PillButton(tr("Rivedi i passaggi"), Icons.AutoMirrored.Rounded.ArrowForward, onClick = ::next)
            // Un solo pulsante principale che cambia scritta: il fuoco resta lì.
            val (label, icon) = when {
                step == SHARING && shareOn && hasSource -> (if (onDrive) tr("Fine: è arrivato tutto da Drive") else tr("Fine: è arrivato tutto dalla share")) to Icons.Rounded.Check
                step == SHARING -> (if (shareOn) tr("Avanti") else tr("Salta")) to Icons.AutoMirrored.Rounded.ArrowForward
                step == META && s.tmdbKey.isBlank() -> tr("Salta") to Icons.AutoMirrored.Rounded.ArrowForward
                step == STEPS.lastIndex -> tr("Inizia a guardare") to Icons.Rounded.PlayArrow
                else -> tr("Avanti") to Icons.AutoMirrored.Rounded.ArrowForward
            }
            PillButton(label, icon, focusRequester = nextFocus, onClick = {
                when {
                    step == SHARING && shareOn && hasSource -> onFinish()
                    step == SOURCE && !hasSource -> hint = tr("Salva la playlist per continuare")
                    else -> next()
                }
            })
        }
    }
}

/** Pallini dei passi: quello corrente è allungato e nel colore brillante del tema, quelli fatti più tenui. */
@Composable
private fun Dots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) 28.dp else 10.dp, label = "dot")
            Box(
                Modifier.size(w, 10.dp).background(
                    when {
                        i == current -> AppColors.Bright
                        i < current -> AppColors.Primary.copy(alpha = 0.6f)
                        else -> AppColors.tint(0.22f)
                    },
                    AppShapes.Pill,
                ),
            )
        }
    }
}
