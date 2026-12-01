package dev.creapolis.pepinillo.feature.paywall

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Commercial-claims guard for the Android paywall — the mirror of
 * ios/Tests/PaywallFeatureTests/PaywallCommercialClaimsTests.swift (S5,
 * issue #1070).
 *
 * The PRD (docs/prd-v2.md) approves exactly three Everywhere claims
 * (backend cloud sync, account recovery, Pepinillo+ included) and forbids
 * promising undelivered value in production copy: no "cloud ai", "server
 * ai", "ai credit", "cross-platform", and no platform names that do not
 * exist on Android ("mac", "web", "windows", "vps").
 *
 * The test reads the real string resources for every locale and the
 * production paywall source, so copy drift fails CI in all three languages.
 */
class PaywallCommercialClaimsTest {

    private val moduleDir: File = sequence {
        var dir: File? = File(System.getProperty("user.dir")!!)
        while (dir != null) {
            yield(dir)
            dir = dir.parentFile
        }
    }.firstOrNull { File(it, "src/main/res/values/strings.xml").exists() }
        ?: error("Could not locate the :app module directory from ${System.getProperty("user.dir")}")

    private val locales = mapOf(
        "en" to File(moduleDir, "src/main/res/values/strings.xml"),
        "es" to File(moduleDir, "src/main/res/values-es/strings.xml"),
        "pt" to File(moduleDir, "src/main/res/values-pt/strings.xml"),
    )

    /** name → raw value for the strings the paywall renders. */
    private fun paywallStrings(file: File): Map<String, String> {
        val source = file.readText()
        // Tolerant to extra XML attributes and to tier_name_* keys (the
        // Pepinillo+ tier title rendered by PaywallScreen).
        val regex = Regex("""<string\b[^>]*name="((?:feature|paywall|settings_tier|tier_name)_[^"]+)"[^>]*>([^<]*)</string>""")
        return regex.findAll(source).associate { it.groupValues[1] to decodeEscapes(it.groupValues[2]) }
    }

    private fun decodeEscapes(value: String): String =
        Regex("\\\\u([0-9a-fA-F]{4})").replace(value) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }

    private fun lowercasedWords(value: String): Set<String> =
        value.lowercase().split(Regex("[^a-z0-9áéíóúüñãõâêôçàÀÃÕÂÊÔÇÁÉÍÓÚÜÑ]+")).filter { it.isNotBlank() }.toSet()

    @Test
    fun `production paywall copy excludes undelivered value in every locale`() {
        val forbiddenPhrases = listOf("cloud ai", "server ai", "ai credit", "cross platform", "cross-platform")
        val forbiddenWords = setOf("vps", "mac", "web", "windows")

        locales.forEach { (locale, file) ->
            assertTrue("Missing strings file for $locale", file.exists())
            val copy = paywallStrings(file).values.joinToString("\n")
            for (phrase in forbiddenPhrases) {
                assertFalse(
                    "$locale paywall copy must not contain the forbidden phrase \"$phrase\"",
                    copy.lowercase().contains(phrase),
                )
            }
            val words = lowercasedWords(copy)
            for (word in forbiddenWords) {
                assertFalse(
                    "$locale paywall copy must not contain the forbidden word \"$word\"",
                    word in words,
                )
            }
        }
    }

    @Test
    fun `everywhere tier lists the three PRD claims in every locale`() {
        val everywhereClaimKeys = setOf(
            "feature_cloud_sync", // pepinilloCloudSync — backend sync (LWW)
            "feature_account_recovery", // accountRecovery — recovery by account
            "feature_pro_included", // pepinilloPlusIncluded
        )
        locales.forEach { (locale, file) ->
            val strings = paywallStrings(file)
            for (key in everywhereClaimKeys) {
                assertTrue("$locale is missing the Everywhere claim $key", strings.containsKey(key))
            }
            for (key in listOf("feature_vps_backup", "feature_vps_backup_desc")) {
                assertFalse("$locale still carries the removed VPS key $key", strings.containsKey(key))
            }
        }
    }

    @Test
    fun `pepinillo plus tier lists its five features in every locale`() {
        val plusFeatureKeys = setOf(
            "feature_local_premium",
            "feature_adv_timer",
            "feature_unlimited_tasks",
            "feature_wearos",
            "feature_adv_stats",
        )
        locales.forEach { (locale, file) ->
            val strings = paywallStrings(file)
            for (key in plusFeatureKeys) {
                assertTrue("$locale is missing the Pepinillo+ feature $key", strings.containsKey(key))
            }
        }
    }

    @Test
    fun `production paywall source references no forbidden tier copy`() {
        // Mirror of the iOS production-source check: the rendered source must
        // not reference the removed VPS feature at all.
        val source = File(moduleDir, "src/main/java/dev/creapolis/pepinillo/feature/paywall/PaywallScreen.kt")
            .readText()
            .lowercase()
        assertFalse("PaywallScreen.kt must not reference the removed VPS feature", source.contains("vps"))
        for (claim in listOf("feature_cloud_sync", "feature_account_recovery", "feature_pro_included")) {
            assertTrue(
                "PaywallScreen.kt must render the Everywhere claim $claim",
                source.contains(claim),
            )
        }
    }
}
