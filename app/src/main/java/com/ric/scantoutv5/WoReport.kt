package com.ric.scantoutv5

import java.time.LocalDate

/**
 * Extraction du n° de Work Order et de la date d'intervention d'un rapport d'intervention
 * (PDF reçu par mail après l intervention).
 *
 * Le rapport porte en en-tête « N° du Work Order :WOFR-00012345 » (ou `WOFR_00012345`,
 * `WOFR 00012345` — casse indifférente), identifiant qui sert de référence externe à la note
 * de frais ; le nom du fichier contient aussi le n° et la date
 * (`WOFR-00012345_123456_..._2026-12-18.pdf`).
 *
 * Le motif de référence est **paramétrable** ([MOTIF_DEFAUT] par défaut, préférence
 * `wo_ref_pattern` dans [Settings]) : il doit accepter les trois formes ci-dessus tout en
 * refusant un mot qui contient `WO..` ou un suffixe alphanumérique collé (`WOFR00012345x`).
 *
 * Texte OCR bruité toléré : « N° » peut sortir en « No », les espaces autour du tiret varient.
 */
data class WoExtrait(
    val wo: String? = null,
    val date: LocalDate? = null,
    val rapport: String? = null,
    /** N° de série matériel du rapport (identifie la machine, pas le matricule). */
    val sn: String? = null,
)

object WoReport {
    /**
     * Motif par défaut (regex Kotlin, utilisée en IGNORE_CASE).
     *
     * - bornes par lookaround : `_` reste un caractère de mot dans un nom de fichier, un `\b`
     *   échouerait après les chiffres ; `(?![A-Z0-9])` refuse `WOFR00012345x` tout en
     *   acceptant `WOFR-00012345_123456` ;
     * - séparateur `-`, `_`, tiret long ou absent (espace) ; `_` est conservé à la
     *   normalisation.
     */
    const val MOTIF_DEFAUT = """(?<![A-Z0-9])WO\s?[A-Z]{2}\s*[-_–—]?\s*\d{6,}(?![A-Z0-9])"""

    // Libellé « N° du Work Order : » (OCR bruité : « No », espaces) — seulement pour le motif
    // par défaut : un motif personnalisé est appliqué tel quel au texte et au nom de fichier.
    private val reWoLabel = Regex(
        """N\s*[°ºo]\s*du\s+Work\s*Order\s*:?\s*(WO\s?[A-Z]{2}\s*[-_–—]?\s*\d{6,})(?![A-Z0-9])""",
        RegexOption.IGNORE_CASE,
    )
    private val reRapport = Regex("""(?:N\s*[°ºo]|Num[ée]ro)\s*du\s+rapport\s*:?\s*(\d{3,})""", RegexOption.IGNORE_CASE)
    private val reDateFr = Regex("""\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4})\b""")
    private val reDateIso = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")
    private val rePrefixeColle = Regex("""^([A-Z]{2,6})(\d.*)$""")

    // Ligne « Numéro de série : <SN> » (OCR toléré : accents perdus, casse, espaces).
    private val reSnLabel = Regex(
        """(?:Num[ée]ro|N\s*[°ºo])\s+de\s+s[ée]rie\s*:?\s*([A-Za-z0-9][A-Za-z0-9\-]{4,})""",
        RegexOption.IGNORE_CASE,
    )
    // Le matricule (ex. « CLI-000415 ») n'est JAMAIS un n° de série : retiré du repli par forme.
    private val reMatricule = Regex("""Matricule\s*:?\s*([^\s,;]+)""", RegexOption.IGNORE_CASE)

    /** Forme comparable d'un SN : majuscules, sans espaces. Vide si rien. */
    fun normaliserSn(sn: String?): String =
        sn.orEmpty().trim().uppercase().replace(Regex("""\s+"""), "")

    /** Vrai si les deux valeurs désignent le même SN (casse et espaces ignorés). */
    fun memeSn(a: String?, b: String?): Boolean {
        val na = normaliserSn(a)
        val nb = normaliserSn(b)
        return na.isNotEmpty() && na == nb
    }

    /** Motif réellement appliqué : le motif fourni (trim) s'il est non vide, sinon [MOTIF_DEFAUT]. */
    fun motifEffectif(motif: String?): String =
        motif?.trim()?.takeIf { it.isNotEmpty() } ?: MOTIF_DEFAUT

    /** Vrai si [motif] est vide (= défaut) ou compile comme regex Kotlin. Jamais d'exception. */
    fun motifValide(motif: String?): Boolean {
        val m = motif?.trim()
        if (m.isNullOrEmpty()) return true
        return runCatching { Regex(m, RegexOption.IGNORE_CASE) }.isSuccess
    }

    private fun regexMotif(motif: String?): Regex? =
        runCatching { Regex(motifEffectif(motif), RegexOption.IGNORE_CASE) }.getOrNull()

    /**
     * Forme canonique stockée et affichée : sans espaces, tirets longs/courts → `-`, majuscules.
     * Le séparateur `_` est **conservé** (`WOFR_00012345` reste `WOFR_00012345`). Un préfixe
     * lettré collé aux chiffres (`WOFR 00012345`, `WOFR00012345`) reçoit le tiret `-`.
     */
    fun normaliserWo(brut: String): String {
        val net = brut
            .replace(Regex("\\s+"), "")
            .replace('–', '-')
            .replace('—', '-')
            .uppercase()
        val m = rePrefixeColle.find(net) ?: return net
        return m.groupValues[1] + "-" + m.groupValues[2]
    }

    /**
     * Extrait n° WO, date, n° de rapport et SN du texte (et du nom de fichier en repli).
     *
     * [formesSn] = formes de SN connues de la base ([SnFormat.shapesOf]) : si la ligne
     * « Numéro de série » manque, la première forme reconnue du texte sert de repli — le
     * matricule est exclu de ce repli.
     */
    fun extraire(
        texte: String,
        nomFichier: String? = null,
        motifRegex: String? = null,
        formesSn: Set<String> = emptySet(),
    ): WoExtrait {
        val t = texte.replace('\u00A0', ' ').replace('\u202F', ' ')
        val regex = regexMotif(motifRegex)
        val wo: String? = if (regex == null) {
            // Motif personnalisé invalide : aucun n° extrait, aucun crash.
            null
        } else {
            val parLabel = if (motifEffectif(motifRegex) == MOTIF_DEFAUT) {
                reWoLabel.find(t)?.groupValues?.get(1)?.let(::normaliserWo)
            } else {
                null
            }
            parLabel
                ?: regex.find(t)?.value?.let(::normaliserWo)
                ?: nomFichier?.let { f -> regex.find(f)?.value?.let(::normaliserWo) }
        }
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
        val sn = snDuTexte(t, formesSn)
        return WoExtrait(wo, date, rapport, sn)
    }

    /** SN : ligne « Numéro de série » d'abord, sinon première forme connue du texte (hors matricule). */
    internal fun snDuTexte(texte: String, formesSn: Set<String> = emptySet()): String? {
        reSnLabel.find(texte)?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 5 }
            ?.let { return it.uppercase() }
        if (formesSn.isEmpty()) return null
        // Le matricule n'est pas un n° de série : sa valeur est retirée avant la recherche par forme.
        val sansMatricule = reMatricule.replace(texte, " ")
        return SnFormat.candidates(sansMatricule, formesSn).firstOrNull()?.uppercase()
    }

    /** Vrai si la chaîne ressemble à un n° de WO selon [motif] (saisie manuelle ou test). */
    fun estWoValide(saisie: String, motif: String? = null): Boolean {
        val regex = regexMotif(motif) ?: return false
        return regex.containsMatchIn(saisie.trim())
    }
}
