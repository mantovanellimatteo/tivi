package com.iptvapp.tv.ui.tutorial

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.iptvapp.tv.ui.settings.DRIVE_AVAILABLE
import com.iptvapp.tv.ui.theme.AppColors
import com.iptvapp.tv.ui.theme.AppShapes
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.perLang

/** Da alzare quando il tutorial cambia in modo importante: chi l'ha già visto lo rivede una volta. */
const val TUTORIAL_VERSION = 1

/** Da alzare a ogni gruppo di novità da raccontare: chi aggiorna l'app vede una volta le schede nuove. */
const val NEWS_VERSION = 1

/** Se il tutorial è già stato visto su questa TV (non si sincronizza: ogni TV lo propone una volta). */
object Tutorial {
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("tutorial", android.content.Context.MODE_PRIVATE)
    fun pending(c: android.content.Context) = prefs(c).getInt("seen", 0) < TUTORIAL_VERSION
    /** Il tutorial completo racconta già tutto: chi lo vede ora non ha bisogno anche delle novità. */
    fun markSeen(c: android.content.Context) = prefs(c).edit().putInt("seen", TUTORIAL_VERSION).putInt("news", NEWS_VERSION).apply()
    fun newsPending(c: android.content.Context) = prefs(c).getInt("news", 0) < NEWS_VERSION
    fun markNewsSeen(c: android.content.Context) = prefs(c).edit().putInt("news", NEWS_VERSION).apply()
    /** Aperto adesso: l'avviso di nuova versione aspetta che si chiuda. */
    var showing by androidx.compose.runtime.mutableStateOf(false)
}

/** Tasti del telecomando disegnato che una scheda mette in evidenza. */
private enum class RKey { Up, Down, Left, Right, Ok, Back, Ch }

/** Mini schermata d'esempio accanto al fumetto. */
private enum class Scene { PerTe, Catalog, Christmas, Home, Sources, Player, ChannelList, History, Favorites, Guide, Detail, Episodes, Groups, Adult, Recording, Phone, Sync, Update }

private class Page(val title: String, val text: String, val scene: Scene, val keys: Set<RKey> = emptySet(), val hold: Boolean = false)

private val pages by perLang { listOf(
    Page(tr("Ciao, sono TiVì!"), tr("In pochi passi ti mostro come si usa l'app. Con ◀ ▶ sfogli le schede, OK va avanti, Indietro chiude il tutorial."), Scene.Home, setOf(RKey.Left, RKey.Right, RKey.Ok)),
    Page(tr("Aggiungi la tua playlist"), tr("Vai in Impostazioni › Sorgenti e premi «Aggiungi sorgente»: incolla l'indirizzo M3U, oppure server, utente e password Xtream. Puoi anche scriverli dal telefono con il QR sullo schermo."), Scene.Sources, setOf(RKey.Ok)),
    Page(tr("Cambiare canale"), tr("Durante la diretta ▲ ▼ (o CH+ e CH−) passano al canale successivo o precedente. Se conosci il numero, digitalo con i tasti numerici."), Scene.Player, setOf(RKey.Up, RKey.Down, RKey.Ch)),
    Page(tr("La lista dei canali"), tr("In diretta premi ◀: si apre la lista dei canali. Premi ancora ◀ per scegliere il gruppo, ▲ ▼ per scorrere e OK per guardare."), Scene.ChannelList, setOf(RKey.Left, RKey.Ok)),
    Page(tr("I canali recenti"), tr("In diretta premi ▶: vedi gli ultimi canali guardati, per tornarci al volo. Li trovi anche in Live TV, nella riga «Canali recenti»."), Scene.History, setOf(RKey.Right)),
    Page(tr("I canali preferiti"), tr("Nella lista dei canali tieni premuto OK su un canale: diventa preferito ★ e lo ritrovi nel gruppo «Preferiti», sempre in cima. In diretta: OK due volte e «Aggiungi ai preferiti»."), Scene.Favorites, setOf(RKey.Ok), hold = true),
    Page(tr("Guida TV e catchup"), tr("In Guida TV scorri canali e orari. I programmi con ↺ si possono rivedere anche se sono già passati: aprili con OK. Mentre li guardi, ◀ ▶ saltano indietro e avanti."), Scene.Guide, setOf(RKey.Ok, RKey.Left, RKey.Right)),
    Page(tr("Film e serie da guardare"), tr("Nella scheda di un film o di una serie premi «Da guardare», oppure tieni premuto OK sulla copertina. Li ritrovi nella riga «Da guardare» di Per te, Film e Serie TV."), Scene.Detail, setOf(RKey.Ok), hold = true),
    Page(tr("Stagioni ed episodi"), tr("Mentre guardi una serie premi ▼ due volte: compaiono stagioni ed episodi, per saltare a quello che vuoi. Dove eri rimasto lo trovi in «Continua a guardare»."), Scene.Episodes, setOf(RKey.Down)),
    Page(tr("Nascondere e ordinare i gruppi"), tr("In Impostazioni › Canali e gruppi scegli Canali live, Film o Serie TV. Su ogni gruppo l'occhio lo nasconde e ⇅ lo sposta. Apri un gruppo per fare lo stesso con i suoi canali."), Scene.Groups, setOf(RKey.Ok)),
    Page(tr("Contenuti per adulti"), tr("Sono già nascosti all'inizio: i gruppi con XXX, Adult, 18+ e simili non compaiono. Puoi cambiarlo in Impostazioni › Canali e gruppi › «Nascondi i contenuti per adulti»."), Scene.Adult, setOf(RKey.Ok)),
    Page(tr("Registrare"), tr("In diretta premi OK due volte e scegli «Registra». Dalla Guida TV tieni premuto OK su un programma: puoi registrarlo, anche più avanti, o registrare tutti gli episodi. Vanno sulla share di rete e le trovi nella sezione Registrazioni.") + (if (DRIVE_AVAILABLE) tr(" Con Google Drive non si può registrare.") else ""), Scene.Recording, setOf(RKey.Ok), hold = true),
    Page(tr("Scrivi dal telefono"), tr("Dove vedi un QR, inquadralo col telefono: si apre una pagina per scrivere indirizzi e password comodamente."), Scene.Phone),
    Page(tr("Tutte le TV allineate"), if (DRIVE_AVAILABLE) tr("Impostazioni, preferiti e punti di visione passano da una TV all'altra. Hai un NAS? Scegli la share di rete: ci vanno anche le registrazioni. Non ce l'hai? Collega Google Drive. Scegli in Impostazioni › Condivisione.")
        else tr("Con una cartella condivisa sul NAS (Impostazioni › Condivisione) le TV di casa condividono impostazioni, preferiti, liste e punti di visione. Lì vanno anche le registrazioni."), Scene.Sync),
    Page(tr("Aggiornare l'app"), tr("Quando esce una nuova versione compare una freccia in alto a destra: premila e scegli «Scarica e installa». Puoi controllare anche da Impostazioni › Informazioni."), Scene.Update, setOf(RKey.Ok)),
    Page(tr("Tutto qui!"), tr("Puoi rivedere questo tutorial quando vuoi da Impostazioni › Tutorial. Buona visione!"), Scene.Home, setOf(RKey.Ok)),
) }

/** Le novità (tutorial breve, accanto a quello completo). */
private val newsPages by perLang { listOf(
    Page(tr("Per te è tutto tuo"), tr("In cima trovi «Continua a guardare»: film ed episodi iniziati, e il prossimo episodio delle serie che segui. Sotto, un titolo scelto in base a ciò che guardi, la tua lista, i tuoi canali con cosa va in onda, i nuovi episodi e «Perché hai guardato…»."), Scene.PerTe, setOf(RKey.Down)),
    Page(tr("Film e Serie TV"), tr("Sono la vetrina: in alto un titolo in evidenza, poi gli ultimi arrivati. Subito sotto ritrovi i film o le serie che hai iniziato, poi «Da guardare» e tutte le categorie."), Scene.Catalog, setOf(RKey.Up, RKey.Down)),
    Page(tr("Buone feste!"), tr("C'è un tema di Natale: verde, rosso e oro, con una leggera nevicata sulle schermate principali. Lo attivi in Impostazioni › Aspetto › Natale."), Scene.Christmas, setOf(RKey.Ok)),
) }

/** Quale tutorial mostrare. */
enum class TutorialKind { Full, News }

/**
 * Tutorial a schede: TiVì spiega con un fumetto, accanto una mini schermata e il telecomando con i tasti
 * da usare. ◀ ▶ sfogliano, OK va avanti, Indietro chiude. Pulsanti toccabili per telefoni e tablet.
 */
@Composable
fun TutorialScreen(onDone: () -> Unit, kind: TutorialKind = TutorialKind.Full) {
    val pages = if (kind == TutorialKind.News) newsPages else pages
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = pages[index]
    val last = index == pages.lastIndex
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BackHandler { onDone() }
    androidx.compose.runtime.DisposableEffect(Unit) { Tutorial.showing = true; onDispose { Tutorial.showing = false } }
    fun next() { if (last) onDone() else index++ }
    fun prev() { if (index > 0) index-- }

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColors.Background)
            .focusRequester(focus)
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionRight -> { next(); true }
                    Key.DirectionLeft -> { prev(); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { next(); true }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 36.dp, vertical = 30.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(tr("{0}  ·  {1} di {2}", if (kind == TutorialKind.News) tr("NOVITÀ") else "TUTORIAL", index + 1, pages.size), style = MaterialTheme.typography.labelMedium, color = AppColors.TextTertiary)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                // Fumetto e mascotte
                Column(Modifier.width(340.dp).fillMaxSize()) {
                    Bubble(page.title, page.text)
                    Spacer(Modifier.weight(1f))
                    Mascot(Modifier.padding(start = 18.dp).size(118.dp))
                }
                // Mini schermata
                // Disegnata a 300×169 e ingrandita con la densità: il testo resta nitido.
                Column(Modifier.width(MockW * MockScale), horizontalAlignment = Alignment.CenterHorizontally) {
                    val d = androidx.compose.ui.platform.LocalDensity.current
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * MockScale, d.fontScale),
                    ) { MockFrame { Mock(page.scene) } }
                }
                // Telecomando
                Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Remote(page.keys, Modifier.size(96.dp, 270.dp))
                    if (page.hold) {
                        Spacer(Modifier.height(8.dp))
                        Text(tr("tieni premuto OK"), style = MaterialTheme.typography.labelSmall, color = AppColors.Primary, textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Dots(index, pages.size)
                Spacer(Modifier.weight(1f))
                Text(tr("◀ ▶ sfoglia    OK {0}    Indietro esci", if (last) tr("fine") else tr("avanti")), style = MaterialTheme.typography.labelLarge, color = AppColors.TextSecondary)
                Spacer(Modifier.width(18.dp))
                // Toccabili (telefoni e tablet); con il telecomando bastano i tasti.
                if (index > 0) TouchPill(tr("Indietro")) { prev() }
                if (!last) TouchPill(tr("Salta")) { onDone() }
                TouchPill(if (last) tr("Fine") else tr("Avanti"), primary = true) { next() }
            }
        }
    }
}

@Composable
private fun TouchPill(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = if (primary) AppColors.OnFocusFill else AppColors.TextPrimary,
        modifier = Modifier.padding(start = 8.dp)
            .background(if (primary) AppColors.FocusFill else AppColors.tint(0.10f), AppShapes.Pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Dots(index: Int, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(Modifier.size(if (i == index) 18.dp else 7.dp, 7.dp).background(if (i == index) AppColors.Primary else AppColors.tint(0.25f), AppShapes.Pill))
        }
    }
}

// ───────────────────────── Fumetto e mascotte ─────────────────────────

@Composable
private fun Bubble(title: String, text: String) {
    val surface = AppColors.Surface
    val edge = AppColors.tint(0.18f)
    Column {
        Column(
            Modifier.fillMaxWidth()
                .background(surface, RoundedCornerShape(26.dp))
                .border(2.dp, edge, RoundedCornerShape(26.dp))
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = AppColors.Primary)
            Spacer(Modifier.height(10.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = AppColors.TextPrimary)
        }
        // Coda del fumetto, verso la mascotte.
        Canvas(Modifier.padding(start = 70.dp).size(34.dp, 26.dp).offset(y = (-2).dp)) {
            val p = Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width * 0.15f, size.height); close() }
            drawPath(p, surface)
            drawLine(edge, Offset(0f, 0f), Offset(size.width * 0.15f, size.height), 2.dp.toPx())
            drawLine(edge, Offset(size.width, 0f), Offset(size.width * 0.15f, size.height), 2.dp.toPx())
        }
    }
}

/** TiVì: un televisorino con le antenne. Ondeggia appena. */
@Composable
private fun Mascot(modifier: Modifier) {
    val body = AppColors.Primary
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "bob",
    )
    Canvas(modifier.graphicsLayer { translationY = (bob - 0.5f) * 8.dp.toPx() }) {
        val w = size.width
        val h = size.height
        val antenna = Color(0xFF9AA4B2)
        drawLine(antenna, Offset(w * 0.5f, h * 0.2f), Offset(w * 0.3f, h * 0.03f), 3.dp.toPx(), StrokeCap.Round)
        drawLine(antenna, Offset(w * 0.5f, h * 0.2f), Offset(w * 0.72f, h * 0.05f), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(body, w * 0.035f, Offset(w * 0.3f, h * 0.03f))
        drawCircle(body, w * 0.035f, Offset(w * 0.72f, h * 0.05f))
        // Piedini
        drawRoundRect(Color(0xFF59616E), Offset(w * 0.25f, h * 0.84f), Size(w * 0.14f, h * 0.1f), CornerRadius(w * 0.04f))
        drawRoundRect(Color(0xFF59616E), Offset(w * 0.61f, h * 0.84f), Size(w * 0.14f, h * 0.1f), CornerRadius(w * 0.04f))
        // Corpo e schermo
        drawRoundRect(body, Offset(w * 0.06f, h * 0.2f), Size(w * 0.88f, h * 0.66f), CornerRadius(w * 0.14f))
        drawRoundRect(Color(0xFF1A2130), Offset(w * 0.14f, h * 0.28f), Size(w * 0.72f, h * 0.5f), CornerRadius(w * 0.09f))
        // Occhi e sorriso
        for (x in listOf(0.38f, 0.62f)) {
            drawCircle(Color.White, w * 0.07f, Offset(w * x, h * 0.47f))
            drawCircle(Color(0xFF1A2130), w * 0.032f, Offset(w * x + w * 0.012f, h * 0.48f))
        }
        drawArc(Color.White, 20f, 140f, false, Offset(w * 0.4f, h * 0.5f), Size(w * 0.2f, h * 0.16f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(Color(0x66FF8A80), w * 0.04f, Offset(w * 0.25f, h * 0.6f))
        drawCircle(Color(0x66FF8A80), w * 0.04f, Offset(w * 0.75f, h * 0.6f))
    }
}

// ───────────────────────── Telecomando ─────────────────────────

@Composable
private fun Remote(keys: Set<RKey>, modifier: Modifier) {
    val hi = AppColors.Primary
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.25f, 0.85f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    val bodyColor = Color(0xFF262B33)
    val key = Color(0xFF3A414C)
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRoundRect(bodyColor, Offset.Zero, size, CornerRadius(w * 0.42f))
            drawRoundRect(Color(0x33FFFFFF), Offset.Zero, size, CornerRadius(w * 0.42f), style = Stroke(1.5.dp.toPx()))
            drawCircle(Color(0xFFE57373), w * 0.05f, Offset(w * 0.5f, h * 0.06f))
            // Croce direzionale
            val c = Offset(w * 0.5f, h * 0.27f)
            val r = w * 0.38f
            drawCircle(key, r, c)
            fun arrow(k: RKey, dx: Float, dy: Float) {
                val tip = Offset(c.x + dx * r * 0.82f, c.y + dy * r * 0.82f)
                val base = Offset(c.x + dx * r * 0.55f, c.y + dy * r * 0.55f)
                val side = Offset(-dy * r * 0.17f, dx * r * 0.17f)
                val p = Path().apply { moveTo(tip.x, tip.y); lineTo(base.x + side.x, base.y + side.y); lineTo(base.x - side.x, base.y - side.y); close() }
                if (k in keys) drawCircle(hi.copy(alpha = pulse), r * 0.3f, Offset(c.x + dx * r * 0.68f, c.y + dy * r * 0.68f))
                drawPath(p, if (k in keys) Color.White else Color(0xFFB9C0CA))
            }
            arrow(RKey.Up, 0f, -1f); arrow(RKey.Down, 0f, 1f); arrow(RKey.Left, -1f, 0f); arrow(RKey.Right, 1f, 0f)
            if (RKey.Ok in keys) drawCircle(hi.copy(alpha = pulse), r * 0.52f, c)
            drawCircle(if (RKey.Ok in keys) hi else Color(0xFF4A525F), r * 0.4f, c)
            // Indietro e Home
            val back = Offset(w * 0.3f, h * 0.52f)
            if (RKey.Back in keys) drawCircle(hi.copy(alpha = pulse), w * 0.17f, back)
            drawCircle(if (RKey.Back in keys) hi else key, w * 0.12f, back)
            drawCircle(key, w * 0.12f, Offset(w * 0.7f, h * 0.52f))
            // CH + / −
            val ch = Offset(w * 0.5f, h * 0.76f)
            if (RKey.Ch in keys) drawRoundRect(hi.copy(alpha = pulse), Offset(ch.x - w * 0.2f, ch.y - h * 0.13f), Size(w * 0.4f, h * 0.26f), CornerRadius(w * 0.2f))
            drawRoundRect(if (RKey.Ch in keys) hi else key, Offset(ch.x - w * 0.14f, ch.y - h * 0.11f), Size(w * 0.28f, h * 0.22f), CornerRadius(w * 0.14f))
        }
        val label = Color(0xFFDDE2E8)
        Text("OK", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (RKey.Ok in keys) Color.White else label,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = 0.27f * 270.dp - 7.dp))
        Text("←", fontSize = 12.sp, color = label, modifier = Modifier.align(Alignment.TopStart).offset(x = 0.3f * 96.dp - 6.dp, y = 0.52f * 270.dp - 9.dp))
        Text("⌂", fontSize = 12.sp, color = label, modifier = Modifier.align(Alignment.TopStart).offset(x = 0.7f * 96.dp - 5.dp, y = 0.52f * 270.dp - 9.dp))
        Text("+", fontSize = 12.sp, color = label, modifier = Modifier.align(Alignment.TopCenter).offset(y = 0.69f * 270.dp - 6.dp))
        Text("CH", fontSize = 7.sp, color = label, modifier = Modifier.align(Alignment.TopCenter).offset(y = 0.76f * 270.dp - 5.dp))
        Text("−", fontSize = 12.sp, color = label, modifier = Modifier.align(Alignment.TopCenter).offset(y = 0.81f * 270.dp - 6.dp))
    }
}

// ───────────────────────── Mini schermate ─────────────────────────

private val MockW = 300.dp
private val MockH = 169.dp
private const val MockScale = 1.35f
private val Ink = Color(0xFFE8ECF1)
private val Dim = Color(0x66E8ECF1)
private val Block = Color(0x1FE8ECF1)

@Composable
private fun MockFrame(content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.size(MockW, MockH)
            .background(Color(0xFF0E1116), RoundedCornerShape(12.dp))
            .border(3.dp, Color(0xFF2E343D), RoundedCornerShape(12.dp))
            .padding(3.dp),
        content = content,
    )
}

@Composable
private fun Tiny(text: String, color: Color = Ink, size: Int = 7, bold: Boolean = false, modifier: Modifier = Modifier) {
    Text(text, fontSize = size.sp, lineHeight = (size + 2).sp, color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, modifier = modifier)
}

@Composable
private fun Hi(): Color = AppColors.Primary

/** Riga di card finte; [mark] = indice evidenziato. */
@Composable
private fun CardRow(title: String, n: Int, mark: Int? = null, w: Dp = 34.dp, h: Dp = 48.dp, markLabel: String? = null) {
    Column {
        Tiny(title, bold = true)
        Spacer(Modifier.height(3.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(n) { i ->
                Box(Modifier.size(w, h).background(if (i == mark) Hi() else Block, RoundedCornerShape(4.dp))
                    .then(if (i == mark) Modifier.border(1.5.dp, Color.White, RoundedCornerShape(4.dp)) else Modifier)) {
                    if (i == mark && markLabel != null) Tiny(markLabel, Color.White, 8, true, Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

/** Banner finto: etichetta, titolo, due pulsanti e una locandina a destra. */
@Composable
private fun MiniHero(label: String, h: Dp, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(h).background(Block, RoundedCornerShape(5.dp)).padding(5.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Tiny(label, Hi(), 6, true)
            Box(Modifier.size(70.dp, 6.dp).background(Ink, AppShapes.Pill))
            Spacer(Modifier.height(3.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { MiniButton(tr("▶ Riproduci"), on = true); MiniButton(tr("Dettagli")) }
        }
        Box(Modifier.size(h * 0.55f, h - 10.dp).background(Dim, RoundedCornerShape(3.dp)))
    }
}

/** Fiocchi che scendono piano sulla mini schermata di Natale. */
@Composable
private fun Snow() {
    val t by rememberInfiniteTransition(label = "snow").animateFloat(0f, 1f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "snow")
    Canvas(Modifier.fillMaxSize()) {
        for (i in 0 until 26) {
            val x = ((i * 37) % 100) / 100f * size.width
            val y = (((i * 53) % 100) / 100f + t) % 1f * size.height
            drawCircle(Color.White.copy(alpha = 0.55f), (1 + i % 3) * 0.8.dp.toPx(), Offset(x + kotlin.math.sin((t * 6.28f) + i) * 4.dp.toPx(), y))
        }
    }
}

@Composable
private fun TopBar(selected: String?, arrow: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Tiny("TiVì", Hi(), 8, true)
        for (t in listOf(tr("Per te"), "Live TV", tr("Guida TV"), tr("Film"), tr("Serie TV"))) {
            Tiny(t, if (t == selected) Color.White else Dim, bold = t == selected,
                modifier = if (t == selected) Modifier.background(Hi(), AppShapes.Pill).padding(horizontal = 4.dp, vertical = 1.dp) else Modifier)
        }
        Spacer(Modifier.weight(1f))
        if (arrow) Box(Modifier.size(14.dp).background(Hi(), AppShapes.Pill), contentAlignment = Alignment.Center) { Tiny("↓", Color.White, 8, true) }
        Tiny("⚙", Dim, 9)
    }
}

/** Sfondo "video" della diretta, con il banner del canale in basso. */
@Composable
private fun BoxScope.Video(banner: Boolean = true) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF27476E), Color(0xFF6B3F6E), Color(0xFFB2674A))), RoundedCornerShape(9.dp)))
    if (banner) Row(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xAA000000)).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Tiny("5", Dim, 9, true); Tiny("Canale 5", bold = true, size = 8); Tiny(tr("Telegiornale  ·  20:00 – 20:40"), Dim)
    }
}

@Composable
private fun SidePanel(title: String, lines: List<String>, mark: Int, modifier: Modifier, star: Int? = null) {
    Column(modifier.background(Color(0xE6101418)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Tiny(title, bold = true, size = 8)
        lines.forEachIndexed { i, l ->
            Row(Modifier.fillMaxWidth().background(if (i == mark) Hi() else Color.Transparent, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                Tiny(l, if (i == mark) Color.White else Ink, modifier = Modifier.weight(1f))
                if (i == star) Tiny("★", Color(0xFFF5C518), 8)
            }
        }
    }
}

@Composable
private fun SettingsMock(category: String, panel: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(92.dp).fillMaxSize().background(Color(0xFF161A21)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Tiny(tr("Impostazioni"), bold = true, size = 8)
            Spacer(Modifier.height(2.dp))
            for (c in listOf(tr("Sorgenti"), tr("Guida TV"), tr("Canali e gruppi"), tr("Copertine e trame"), tr("Riproduzione"), tr("Condivisione"), tr("Informazioni"), tr("Tutorial"))) {
                Tiny(c, if (c == category) Color.White else Dim, bold = c == category,
                    modifier = Modifier.fillMaxWidth().background(if (c == category) Hi() else Color.Transparent, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp))
            }
        }
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { panel() }
    }
}

@Composable
private fun MiniButton(text: String, on: Boolean = false) {
    Tiny(text, if (on) Color.White else Ink, bold = on, modifier = Modifier.background(if (on) Hi() else Block, AppShapes.Pill).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
private fun Mock(scene: Scene) {
    when (scene) {
        Scene.PerTe -> Column {
            TopBar(tr("Per te"))
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CardRow(tr("Continua a guardare"), 5, mark = 0, w = 44.dp, h = 22.dp, markLabel = "▶")
                MiniHero(tr("SCELTO PER TE"), 42.dp)
                CardRow(tr("I tuoi canali"), 6, w = 36.dp, h = 20.dp)
            }
        }
        Scene.Catalog -> Column {
            TopBar(tr("Film"))
            MiniHero(tr("IN EVIDENZA"), 58.dp, Modifier.padding(horizontal = 8.dp))
            Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CardRow(tr("Aggiunti di recente"), 7, w = 30.dp, h = 22.dp)
                CardRow(tr("Continua a guardare"), 4, mark = 0, w = 44.dp, h = 22.dp)
            }
        }
        Scene.Christmas -> Box(Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF5A0F16), Color(0xFF05130C), Color(0xFF0F4A2A)), Offset.Zero, Offset(900f, 500f)), RoundedCornerShape(9.dp),
        )) {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Tiny("TiVì", Color(0xFFE6C36A), 8, true)
                    Tiny(tr("Per te"), Color(0xFF1C1505), bold = true, modifier = Modifier.background(Color(0xFFF4E2A8), AppShapes.Pill).padding(horizontal = 4.dp, vertical = 1.dp))
                    for (t in listOf("Live TV", tr("Film"), tr("Serie TV"))) Tiny(t, Dim)
                }
                Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tiny(tr("Buone feste da TiVì"), Color(0xFFE6C36A), 11, true)
                    CardRow(tr("Continua a guardare"), 4, mark = 0, w = 50.dp, h = 28.dp)
                }
            }
            Snow()
        }
        Scene.Home -> Column {
            TopBar(tr("Per te"))
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CardRow(tr("Continua a guardare"), 4, mark = 0, w = 58.dp, h = 33.dp)
                CardRow(tr("Da guardare"), 6, w = 34.dp, h = 48.dp)
            }
        }
        Scene.Sources -> SettingsMock(tr("Sorgenti")) {
            Tiny(tr("Sorgenti"), bold = true, size = 9)
            MiniButton(tr("+ Aggiungi sorgente"), on = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QrDots(Modifier.size(34.dp))
                Column { Tiny(tr("Più comodo dal telefono"), bold = true); Tiny(tr("Inquadra il QR"), Dim) }
            }
        }
        Scene.Player -> Box(Modifier.fillMaxSize()) {
            Video()
            Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Tiny("▲", Color.White, 12, true); Tiny("6  Italia 1", Color.White, 8, true); Spacer(Modifier.height(18.dp)); Tiny("4  Rete 4", Color.White, 8, true); Tiny("▼", Color.White, 12, true)
            }
        }
        Scene.ChannelList -> Box(Modifier.fillMaxSize()) {
            Video(banner = false)
            Row(Modifier.fillMaxSize()) {
                SidePanel(tr("Gruppi"), listOf(tr("★ Preferiti"), tr("Italia"), tr("Sport"), tr("Cinema"), tr("Bambini")), 1, Modifier.width(78.dp).fillMaxSize())
                SidePanel(tr("Italia"), listOf("1  Rai 1", "2  Rai 2", "3  Rai 3", "4  Rete 4", "5  Canale 5"), 4, Modifier.width(110.dp).fillMaxSize())
            }
        }
        Scene.History -> Box(Modifier.fillMaxSize()) {
            Video(banner = false)
            SidePanel(tr("Visti di recente"), listOf("5  Canale 5   21:10", "1  Rai 1   20:30", "7  La7   19:45", "8  TV8   18:02"), 1, Modifier.align(Alignment.CenterEnd).width(130.dp).fillMaxSize())
        }
        Scene.Favorites -> Box(Modifier.fillMaxSize()) {
            Video(banner = false)
            Row(Modifier.fillMaxSize()) {
                SidePanel(tr("Gruppi"), listOf(tr("★ Preferiti"), tr("Italia"), tr("Sport"), tr("Cinema")), 0, Modifier.width(78.dp).fillMaxSize())
                SidePanel(tr("Italia"), listOf("1  Rai 1", "2  Rai 2", "5  Canale 5", "7  La7"), 2, Modifier.width(110.dp).fillMaxSize(), star = 2)
            }
        }
        Scene.Guide -> Column {
            TopBar(tr("Guida TV"))
            Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row { Spacer(Modifier.width(44.dp)); for (t in listOf("20:00", "20:30", "21:00", "21:30")) Tiny(t, Dim, modifier = Modifier.width(56.dp)) }
                val rows = listOf("Rai 1" to listOf(1f, 2f, 1f), "Rai 2" to listOf(2f, 2f), "Rai 3" to listOf(1f, 1f, 2f), "Rete 4" to listOf(3f, 1f), "Canale 5" to listOf(2f, 1f, 1f))
                rows.forEachIndexed { r, (name, blocks) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Tiny(name, modifier = Modifier.width(42.dp))
                        blocks.forEachIndexed { b, span ->
                            val on = r == 1 && b == 0
                            Box(Modifier.size(28.dp * span - 2.dp, 15.dp).background(if (on) Hi() else Block, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp)) {
                                if (b == 0) Tiny(tr("↺ Programma"), if (on) Color.White else Dim, modifier = Modifier.align(Alignment.CenterStart))
                            }
                        }
                    }
                }
            }
        }
        Scene.Detail -> Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xFF0E1116), Color(0xFF3B2F4A))), RoundedCornerShape(9.dp)))
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Tiny(tr("Il film della serata"), bold = true, size = 11)
                Tiny(tr("★ 7,8   2024  ·  2 h  ·  Avventura"), Dim)
                Tiny(tr("Una storia da non perdere, con un cast stellare…"), Dim)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { MiniButton(tr("▶ Riproduci")); MiniButton(tr("🔖 Da guardare"), on = true); MiniButton("Trailer") }
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).size(52.dp, 76.dp).background(Color(0x33FFFFFF), RoundedCornerShape(5.dp)))
        }
        Scene.Episodes -> Box(Modifier.fillMaxSize()) {
            Video(banner = false)
            Row(Modifier.fillMaxSize().background(Color(0xCC0B0E12)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SidePanel(tr("Stagioni"), listOf(tr("Stagione 1"), tr("Stagione 2"), tr("Stagione 3")), -1, Modifier.width(80.dp))
                SidePanel(tr("Stagione 1"), listOf(tr("1  Il pilota  ✓"), tr("2  Il ritorno  ✓"), tr("3  La scelta"), tr("4  Il segreto")), 2, Modifier.width(140.dp))
            }
        }
        Scene.Groups -> SettingsMock(tr("Canali e gruppi")) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { MiniButton(tr("● Canali live"), on = true); MiniButton(tr("Film")); MiniButton(tr("Serie TV")) }
            for ((g, on) in listOf(tr("Italia") to false, tr("Sport") to true, tr("Cinema") to false, tr("Bambini") to false)) {
                Row(Modifier.width(170.dp).background(if (on) Hi() else Block, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                    Tiny(g, Color.White, modifier = Modifier.weight(1f)); Tiny("👁   ⇅", Color.White)
                }
            }
        }
        Scene.Adult -> SettingsMock(tr("Canali e gruppi")) {
            Row(Modifier.width(180.dp).background(Hi(), RoundedCornerShape(4.dp)).padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Tiny(tr("Nascondi i contenuti per adulti"), Color.White, bold = true, modifier = Modifier.weight(1f))
                Box(Modifier.size(20.dp, 11.dp).background(Color.White, AppShapes.Pill)) { Box(Modifier.align(Alignment.CenterEnd).padding(1.5.dp).size(8.dp).background(Hi(), AppShapes.Pill)) }
            }
            for (g in listOf("XXX Adult", tr("18+ Notte"))) Row(Modifier.width(180.dp).background(Block, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                Tiny(g, Dim, modifier = Modifier.weight(1f)); Tiny(tr("escluso"), Dim)
            }
        }
        Scene.Recording -> Box(Modifier.fillMaxSize()) {
            Video()
            Column(Modifier.align(Alignment.Center).width(150.dp).background(Color(0xF0161A21), RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Tiny(tr("Telegiornale"), bold = true, size = 8)
                MiniButton(tr("● Registra"), on = true); MiniButton(tr("● Registra tutti gli episodi")); MiniButton(tr("Annulla"))
            }
            Tiny("● REC", Color.White, 8, true, Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color(0xFFFF5449), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp))
        }
        Scene.Phone -> Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(150.dp, 100.dp).background(Color(0xFF161A21), RoundedCornerShape(6.dp)).padding(8.dp)) {
                Column { Tiny(tr("Più comodo dal telefono"), bold = true); Spacer(Modifier.height(4.dp)); QrDots(Modifier.size(52.dp)) }
            }
            Box(Modifier.size(62.dp, 120.dp).background(Color(0xFF2A2F38), RoundedCornerShape(10.dp)).padding(5.dp)) {
                Column(Modifier.fillMaxSize().background(Color(0xFFF2F4F7), RoundedCornerShape(6.dp)).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tiny("TiVì", Color(0xFF1A2130), 7, true)
                    repeat(3) { Box(Modifier.fillMaxWidth().height(9.dp).border(1.dp, Color(0xFF9AA4B2), RoundedCornerShape(2.dp))) }
                    Box(Modifier.fillMaxWidth().height(10.dp).background(Hi(), RoundedCornerShape(3.dp)))
                }
            }
        }
        Scene.Sync -> SettingsMock(tr("Condivisione")) {
            for ((name, text) in listOf(tr("Share di rete") to tr("Impostazioni, preferiti e registrazioni")) + if (DRIVE_AVAILABLE) listOf("Google Drive" to tr("Senza NAS, niente registrazioni")) else emptyList()) {
                Column(Modifier.width(180.dp).background(if (name == tr("Share di rete")) Hi() else Block, RoundedCornerShape(4.dp)).padding(6.dp)) {
                    Tiny(name, if (name == tr("Share di rete")) Color.White else Ink, bold = true, size = 8)
                    Tiny(text, if (name == tr("Share di rete")) Color.White else Dim)
                }
            }
            Tiny(tr("Salotto  ⇄  Camera  ⇄  Cucina"), bold = true)
        }
        Scene.Update -> Column {
            TopBar(tr("Per te"), arrow = true)
            Box(Modifier.align(Alignment.End).padding(end = 6.dp).width(150.dp).background(Color(0xF0161A21), RoundedCornerShape(8.dp)).padding(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Tiny(tr("Nuova versione di TiVì"), bold = true, size = 8)
                    Tiny(tr("È disponibile la versione nuova."), Dim)
                    MiniButton(tr("Scarica e installa"), on = true); MiniButton(tr("Più tardi"))
                }
            }
        }
    }
}

/** QR finto, solo decorativo. */
@Composable
private fun QrDots(modifier: Modifier) {
    Canvas(modifier.background(Color.White, RoundedCornerShape(3.dp)).padding(3.dp)) {
        val n = 9
        val cell = size.width / n
        val pattern = longArrayOf(0x1FB4F, 0x10A41, 0x1754D, 0x0A2E9, 0x1D5B3, 0x14A65, 0x1F9D7, 0x0B52A, 0x1E6F1)
        for (y in 0 until n) for (x in 0 until n) {
            val corner = (x < 3 && y < 3) || (x > 5 && y < 3) || (x < 3 && y > 5)
            val on = if (corner) (x % 6 != 1 || y % 6 != 1) else (pattern[y] shr x) and 1L == 1L
            if (on) drawRect(Color(0xFF111111), Offset(x * cell, y * cell), Size(cell, cell))
        }
    }
}
