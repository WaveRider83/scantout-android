package com.ric.scantoutv5

import java.text.Normalizer
import java.util.Locale

/**
 * Pliage de texte partagé : accents retirés (NFD + marques combinantes), casse et espaces.
 * Kotlin pur, testable JVM — remplace les copies dispersées de `Normalizer.normalize`.
 */
object Texte {

    /** Minuscules, sans accents, espaces compactés et bornés : « Été  2026 » → « ete 2026 ». */
    fun fold(s: String): String =
        foldCasse(s).lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    /** Majuscules, sans accents : « Été » → « ETE ». */
    fun foldMaj(s: String): String = foldCasse(s).uppercase(Locale.ROOT)

    /** Sans accents, casse et espaces conservés : « Été » → « Ete ». */
    fun foldCasse(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
