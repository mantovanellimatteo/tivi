package com.iptvapp.tv

import com.iptvapp.tv.data.update.WhatsNew
import com.iptvapp.tv.i18n.Lang
import com.iptvapp.tv.i18n.tr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LangTest {
    private val files = File("src/main/assets/i18n").listFiles()!!.filter { it.extension == "json" }
    private fun map(f: File) = Json.parseToJsonElement(f.readText()).jsonObject.mapValues { it.value.jsonPrimitive.content }
    private fun use(code: String) = Lang.use(code) { File("src/main/assets/i18n/$it.json").readText() }

    @After fun back() = use(Lang.IT)

    /** Ogni testo scritto come tr("…") c'è in tutte le lingue, con gli stessi segnaposto. */
    @Test fun everyTextIsTranslated() {
        val literal = Regex("(?<![A-Za-z])tr\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
        val texts = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f -> literal.findAll(f.readText()).map { it.groupValues[1] } }
            .map { it.replace("\\n", "\n").replace("\\\"", "\"").replace("\\$", "$").replace("\\\\", "\\") }.toSet()
        assertTrue(texts.size > 700)
        val holes = Regex("\\{\\d\\}")
        for (f in files) {
            val m = map(f)
            assertEquals(f.name, emptyList<String>(), texts.filter { it !in m })
            for ((k, v) in m) assertEquals(k, holes.findAll(k).map { it.value }.sorted().toList(), holes.findAll(v).map { it.value }.sorted().toList())
        }
    }

    @Test fun updatesStayInItalian() {
        assertEquals(Lang.IT, Lang.firstChoice(updated = true))
        assertEquals(Lang.AUTO, Lang.firstChoice(updated = false))
        assertEquals(Lang.IT, Lang.resolve(Lang.IT, "en"))
        assertEquals(Lang.IT, Lang.resolve(Lang.AUTO, "it"))
        assertEquals(Lang.EN, Lang.resolve(Lang.AUTO, "en"))
        assertEquals(Lang.EN, Lang.resolve(Lang.AUTO, "de"))
    }

    @Test fun italianIsTheKey() {
        assertEquals("Passo 2 di 6", tr("Passo {0} di {1}", 2, 6))
        use(Lang.EN)
        assertEquals("Step 2 of 6", tr("Passo {0} di {1}", 2, 6))
        assertEquals("Una frase nuova", tr("Una frase nuova"))
    }

    /** Un valore che contiene {1} non deve essere scambiato per un segnaposto. */
    @Test fun valuesAreNotReplacedTwice() = assertEquals("Passo {1} di 6", tr("Passo {0} di {1}", "{1}", 6))

    @Test fun releaseNotesInBothLanguages() {
        val md = "- **NOVITÀ**: uno\n\n**Installazione**: APK\n\n## 🇬🇧 English\n\n- **NEW**: one\n\n**Installation**: APK"
        assertEquals("•  NOVITÀ: uno", WhatsNew.plainNotes(md, english = false))
        assertEquals("•  NEW: one", WhatsNew.plainNotes(md, english = true))
        // Le note vecchie sono solo in italiano: meglio quelle che niente.
        assertEquals("•  NOVITÀ: uno", WhatsNew.plainNotes("- **NOVITÀ**: uno\n\n**Installazione**: APK", english = true))
    }
}
