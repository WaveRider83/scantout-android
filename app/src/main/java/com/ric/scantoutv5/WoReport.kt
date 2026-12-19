package com.ric.scantoutv5

import java.time.LocalDate

/**
 * Extraction du n° de Work Order et de la date d'intervention d'un rapport d'intervention
 * (PDF reçu par mail après l intervention).
 *
 * Le rapport porte en en-tête « N° du Work Order :WOFR-00012345 » (identifiant qui sert de
 * référence externe à la note de frais), le nom du fichier contient aussi le n° et la date
 * (`WOFR-00012345_123456_..._2026-12-18.pdf`).
 *
 * Texte OCR bruité toléré : « N° » peut sortir en « No », les espaces autour du tiret varient.
 */
data class WoExtrait(val wo: String? = null, val date: LocalDate? = null, val rapport: String? = null)

object WoReport {
    // Bornes sans \b : dans un nom de fichier le n° est suivi d'un « _ » (caractère de mot),
    // un \b échouerait après les chiffres.
    private val reWoLabel = Regex("""N\s*[°ºo]\s*du\s+Work\s*Order\s*:?\s*(WO\s?[A-Z]{2}\s*[-–—]\s*\d{6,})""", RegexOption.IGNORE_CASE)
    private val reWo = Regex("""(?<![A-Z0-9])WO\s?[A-Z]{2}\s*[-–—]\s*\d{6,}(?!\d)""")
    private val reRapport = Regex("""(?:N\s*[°ºo]|Num[ée]ro)\s*du\s+rapport\s*:?\s*(\d{3,})""", RegexOption.IGNORE_CASE)
    private val reDateFr = Regex("""\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4})\b""")
    private val reDateIso = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")

    /** Forme canonique stockée et affichée : `WOFR-00012345` (sans espaces, tiret ASCII). */
    fun normaliserWo(brut: String): String = brut
        .replace(Regex("\\s+"), "")
        .replace('–', '-')
        .replace('—', '-')
        .uppercase()

    fun extraire(texte: String, nomFichier: String? = null): WoExtrait {
        val t = texte.replace('\u00A0', ' ').replace('\u202F', ' ')
        val wo = reWoLabel.find(t)?.groupValues?.get(1)?.let(::normaliserWo)
            ?: reWo.find(t)?.value?.let(::normaliserWo)
            ?: nomFichier?.let { reWo.find(it.uppercase())?.value?.let(::normaliserWo) }
        // La date du rapport est celle de l'intervention : convention de l éditeur dans le nom du
        // fichier ; sinon première date jj/mm/aaaa du texte (1re ligne du tableau d'interventions).
        val date = nomFichier?.let { f ->
            reDateIso.find(f)?.let { m ->
                runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
            }
        } ?: reDateFr.find(t)?.let { m ->
            runCatching { LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull()
        }
        val rapport = reRapport.find(t)?.groupValues?.get(1)
        return WoExtrait(wo, date, rapport)
    }

    /** Vrai si la chaîne ressemble à un n° de WO (saisie manuelle dans le formulaire d'import). */
    fun estWoValide(saisie: String): Boolean = reWo.containsMatchIn(saisie.trim().uppercase())
}
