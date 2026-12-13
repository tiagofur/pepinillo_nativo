package dev.creapolis.pepinillo.presentation

import java.text.Normalizer

/**
 * Maps a spoken phrase to a focus mode for the watch's voice start.
 *
 * Only English keywords were matched, so «cronómetro» or «bloques» fell through to
 * Pomodoro for Spanish and Portuguese users. Accents are ignored so «cronômetro» and
 * «cronometro» both match. Returns null when the mode needs Pro and the user has none.
 */
object WearVoiceMode {
    private val flow = listOf("flow", "fluido", "flujo", "fluxo")
    private val blocks = listOf("block", "bloque", "bloco")
    private val chrono = listOf("chrono", "stopwatch", "crono")

    fun parse(spoken: String?, isPro: Boolean): String? {
        if (spoken == null) return null
        val text = Normalizer.normalize(spoken.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return when {
            flow.any { it in text } -> if (isPro) "Flow" else null
            blocks.any { it in text } -> if (isPro) "Blocks" else null
            chrono.any { it in text } -> "Chrono"
            else -> "Pomodoro"
        }
    }
}
