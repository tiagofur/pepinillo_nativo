package dev.creapolis.pepinillo.i18n

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards the es/pt string catalogs of :app and :wear (parity with iOS #1104): every
 * translatable key exists, placeholders match English, and labels that are not brand
 * names are actually translated.
 */
class LocaleResourceParityTest {

    private val appDir: File = generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
        .flatMap { sequenceOf(it, File(it, "app"), File(it, "android/app")) }
        .first { File(it, "src/main/res/values/strings.xml").exists() && File(it, "../wear").exists() }
    private val modules = listOf("app" to appDir, "wear" to File(appDir, "../wear").canonicalFile)
    private val locales = listOf("es", "pt")
    private val placeholder = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[sdfxXc]""")

    /** Keys that once shipped in English to es/pt users. */
    private val mustBeTranslated = mapOf(
        "app" to listOf("nav_dashboard", "dashboard_title", "filter_inbox"),
        "wear" to listOf("diag_timer"),
    )

    private fun strings(file: File): Map<String, String> {
        if (!file.exists()) return emptyMap()
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = mutableMapOf<String, String>()
        for (tag in listOf("string", "plurals")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as org.w3c.dom.Element
                if (el.getAttribute("translatable") == "false") continue
                out["$tag/${el.getAttribute("name")}"] = el.textContent
            }
        }
        return out
    }

    private fun catalog(module: File, qualifier: String) =
        module.resolve("src/main/res/$qualifier").listFiles { f -> f.extension == "xml" }.orEmpty()
            .fold(emptyMap<String, String>()) { acc, f -> acc + strings(f) }

    @Test
    fun `es and pt catalogs cover every key with matching placeholders`() {
        val problems = mutableListOf<String>()
        for ((name, dir) in modules) {
            val base = catalog(dir, "values")
                .filterKeys { !it.startsWith("string/com_google_android_gms") && it != "string/app_name" }
            for (locale in locales) {
                val translated = catalog(dir, "values-$locale")
                for ((key, english) in base) {
                    val value = translated[key]
                    if (value == null) { problems += "$name/$locale missing $key"; continue }
                    val a = placeholder.findAll(english.replace("%%", "")).map { it.value }.sorted().toList()
                    val b = placeholder.findAll(value.replace("%%", "")).map { it.value }.sorted().toList()
                    // A plural joins its items' text, and es/pt add a «many» item: compare the set there.
                    val differ = if (key.startsWith("plurals/")) a.toSet() != b.toSet() else a != b
                    if (differ) problems += "$name/$locale placeholders differ in $key: $a vs $b"
                }
                for (key in mustBeTranslated[name].orEmpty()) {
                    if (translated["string/$key"] == base["string/$key"]) problems += "$name/$locale $key still English"
                }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** Widget picker previews used hard-coded Spanish («Hoy») and English («Start Focus»). */
    @Test
    fun `layouts carry no hard-coded words`() {
        val word = Regex("""android:text="([^"@?][^"]*)"""")
        val offenders = modules.flatMap { (name, dir) ->
            dir.resolve("src/main/res").walkTopDown()
                .filter { it.isFile && it.extension == "xml" && it.parentFile.name.startsWith("layout") }
                .flatMap { file ->
                    word.findAll(file.readText()).map { it.groupValues[1] }
                        .filter { text -> text.replace(Regex("""\\u[0-9A-Fa-f]{4}"""), "").any { it.isLetter() } }
                        .map { "$name/${file.name}: $it" }
                }
        }
        assertTrue(offenders.joinToString("\n"), offenders.isEmpty())
    }

    /** The Spanish catalog uses «tú»; a few screens shipped Rioplatense «vos» forms («Sincronizá», «intentá»). */
    @Test
    fun `spanish catalog does not mix vos forms into tu`() {
        val vos = Regex("""\b(Sincronizá|Sumate|Desbloqueá|[Ii]ngresá|[Rr]evisá|[Ii]ntentá|[Ii]niciá|[Ee]legí|[Tt]ocá|[Pp]odés|[Tt]enés|[Qq]uerés|[Pp]robá|[Cc]reá|[Uu]sá)\b""")
        val hits = modules.flatMap { (name, dir) ->
            catalog(dir, "values-es").filterValues { vos.containsMatchIn(it) }.map { "$name: ${it.key} = ${it.value}" }
        }
        assertTrue(hits.joinToString("\n"), hits.isEmpty())
    }

    /**
     * «1 days», «in 1 sessions»: a number in front of a counted noun needs <plurals>,
     * not a <string> that is always plural.
     */
    @Test
    fun `counted sessions and days use plurals`() {
        // Never shown with 1: milestones start at 7 days / 10 sessions, records at MIN_CELEBRATED_STREAK,
        // the score appears after FOCUS_SCORE_MIN_DAYS.
        val neverOne = setOf("string/celebration_streak_title", "string/celebration_sessions_title", "string/cd_streak_record", "string/dashboard_focus_score_pending")
        val counted = Regex("""%(\d+\$)?d (sessions|days|sesiones|días|sessões|dias)\b""")
        val hits = modules.flatMap { (name, dir) ->
            listOf("values", "values-es", "values-pt").flatMap { q ->
                catalog(dir, q).filter { it.key.startsWith("string/") && it.key !in neverOne && counted.containsMatchIn(it.value) }.map { "$name/$q: ${it.key} = ${it.value}" }
            }
        }
        assertTrue(hits.joinToString("\n"), hits.isEmpty())
    }
}
