package com.iptvapp.tv.i18n

import android.content.Context
import kotlinx.serialization.json.Json
import java.util.Locale
import kotlin.properties.ReadOnlyProperty

/**
 * Lingua dell'interfaccia. I testi nel codice sono in italiano e fanno da chiave: le altre lingue stanno in
 * assets/i18n/<codice>.json, e una frase che manca resta in italiano. Vale per questa TV, non si sincronizza.
 *
 * Mai [tr] su ciò che si salva o si confronta (gruppi, id, stati, file sulla share): cambierebbe con la lingua.
 */
object Lang {
    const val IT = "it"
    const val EN = "en"
    /** Segue la lingua della TV. */
    const val AUTO = "auto"
    val CHOICES = listOf(AUTO, IT, EN)

    @Volatile var code = IT
        private set
    @Volatile private var texts: Map<String, String> = emptyMap()
    val locale: Locale get() = if (code == IT) Locale.ITALIAN else Locale.ENGLISH

    private fun prefs(c: Context) = c.getSharedPreferences("lang", Context.MODE_PRIVATE)
    fun choice(c: Context): String = prefs(c).getString(KEY, null) ?: AUTO

    /** App appena installata (non aggiornata): da impostare ciò che dipende dalla lingua. Vale fino alla chiusura. */
    var firstRun = false
        private set

    /** All'avvio, prima di mostrare o pubblicare qualunque testo. True se la lingua non è più quella dell'ultima volta. */
    fun start(c: Context): Boolean {
        if (prefs(c).getString(KEY, null) == null) {
            val first = firstChoice(wasUpdated(c))
            firstRun = first == AUTO
            prefs(c).edit().putString(KEY, first).apply()
        }
        return load(c)
    }

    fun set(c: Context, choice: String): Boolean { prefs(c).edit().putString(KEY, choice).apply(); return load(c) }

    /** Fino alla 0.8 TiVì era solo in italiano: chi la aggiorna non deve ritrovarsela in un'altra lingua. */
    internal fun firstChoice(updated: Boolean) = if (updated) IT else AUTO

    /** Dell'italiano parlato altrove nel mondo basta la lingua; tutte quelle non tradotte vanno in inglese. */
    internal fun resolve(choice: String, system: String) = if (choice == AUTO) (if (system == IT) IT else EN) else if (choice == EN) EN else IT

    private fun wasUpdated(c: Context) =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).let { it.firstInstallTime != it.lastUpdateTime } }.getOrDefault(true)

    private fun load(c: Context): Boolean {
        val system = android.content.res.Resources.getSystem().configuration.let {
            @Suppress("DEPRECATION") if (it.locales.isEmpty) it.locale else it.locales[0]
        }
        use(resolve(choice(c), system.language)) { c.assets.open("i18n/$it.json").use { f -> f.readBytes().decodeToString() } }
        val before = prefs(c).getString(KEY_USED, null)
        if (before != code) prefs(c).edit().putString(KEY_USED, code).apply()
        return before != null && before != code
    }

    internal fun use(lang: String, read: (String) -> String) {
        val t = if (lang == IT) emptyMap() else runCatching { Json.decodeFromString<Map<String, String>>(read(lang)) }.getOrNull()
        texts = t.orEmpty()
        code = if (t == null) IT else lang // file illeggibile: meglio tutto in italiano che metà e metà
    }

    fun text(key: String): String = texts[key] ?: key

    private const val KEY = "choice"
    private const val KEY_USED = "used"
}

/** Nome di un gruppo da mostrare: «Altri» lo crea TiVì (e resta così nei dati), gli altri sono della playlist. */
fun groupTitle(name: String): String = if (name == "Altri") tr(name) else name

/** Il testo nella lingua scelta; {0}, {1}… sono sostituiti dai valori. */
fun tr(text: String, vararg args: Any?): String {
    val t = Lang.text(text)
    if (args.isEmpty()) return t
    return buildString(t.length + 16) {
        var i = 0
        while (i < t.length) {
            val n = if (t[i] == '{' && i + 2 < t.length && t[i + 2] == '}') t[i + 1] - '0' else -1
            if (n in args.indices) { append(args[n]); i += 3 } else append(t[i++])
        }
    }
}

/** Valore costoso o fisso che contiene testi: si ricalcola solo quando cambia la lingua. */
fun <T : Any> perLang(build: () -> T): ReadOnlyProperty<Any?, T> {
    var saved: Pair<String, T>? = null
    return ReadOnlyProperty { _, _ -> saved?.takeIf { it.first == Lang.code }?.second ?: Lang.code.let { c -> build().also { saved = c to it } } }
}
