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
    /** Heure de début d'intervention (`HH:mm`), lue sur la ligne « Début … » du PDF. */
    val heure: String? = null,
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
    // Date + heure (intervention) : « 18/12/2026 11:40 » (libellé « Début » ou tableau
    // Description/Début/Fin). Séparateur horaire `:` ou `h`.
    private val reDateHeure = Regex(
        """\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4})[\s,]+(\d{1,2})\s*[:hH]\s*(\d{2})\b""",
    )
    private val reDebutHeure = Regex(
        """D[ée]but\s*:?\s*(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{4})[\s,]+(\d{1,2})\s*[:hH]\s*(\d{2})""",
        RegexOption.IGNORE_CASE,
    )
    private val rePrefixeColle = Regex("""^([A-Z]{2,6})(\d.*)$""")

    // Libellé « Numéro de série » comparé SANS accents (l'OCR rend parfois « sếrie » — e
    // circonflexe + accent — « Numero », casse et espaces variables) ; la recherche se fait
    // sur le texte sans accents, la valeur (chiffres/lettres) n'étant pas affectée.
    private val reSnLabel = Regex("""(?:Numero|N\s*[°ºo])\s+de\s+serie\s*:?""", RegexOption.IGNORE_CASE)
    // Référence WO (WOFR-00012345…) : jamais un n° de série.
    private val reWoRef = Regex("""WO\s?[A-Z]{2}\s*[-_–—]?\s*\d{6,}""", RegexOption.IGNORE_CASE)
    // Diacritiques combinants retirés par [sansAccent].
    private val reDiacritiques = Regex("""\p{M}+""")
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
        val heure = heureDuTexte(t, date)
        return WoExtrait(wo, date, rapport, sn, heure)
    }

    /**
     * Heure de début d'intervention (`HH:mm`, 24 h) : libellé « Début » d'abord, sinon première
     * date+heure du texte (préférence pour celle qui porte la date du rapport), sinon null.
     * Heures/minutes hors bornes ignorées (jamais de valeur inventée).
     */
    internal fun heureDuTexte(texte: String, date: LocalDate? = null): String? {
        fun hm(m: MatchResult): String? {
            val h = m.groupValues[4].toIntOrNull() ?: return null
            val mn = m.groupValues[5].toIntOrNull() ?: return null
            if (h !in 0..23 || mn !in 0..59) return null
            return "%02d:%02d".format(h, mn)
        }
        fun dateDe(m: MatchResult): LocalDate? = runCatching {
            LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }.getOrNull()
        reDebutHeure.find(texte)?.let { m -> hm(m)?.let { return it } }
        val toutes = reDateHeure.findAll(texte).toList()
        val memeDate = if (date != null) toutes.firstOrNull { dateDe(it) == date } else null
        ((memeDate ?: toutes.firstOrNull())?.let { hm(it) })?.let { return it }
        return null
    }

    /** Texte sans diacritiques (NFD + marques retirées) : « sếrie » → « serie ». */
    private fun sansAccent(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(reDiacritiques, "")

    /**
     * SN : libellé « Numéro de série » d'abord — valeur sur la même ligne, sinon sur une des
     * lignes suivantes (l'OCR d'une page à deux colonnes intercale la colonne voisine entre
     * le libellé et sa valeur, ex. « Email du Client : ») — puis repli par forme connue de la
     * base. Un jeton n'est retenu que s'il a la tête d'un SN : ≥ 8 caractères alphanumériques
     * (ou tiret), au moins une lettre ET un chiffre, jamais une référence WO.
     */
    internal fun snDuTexte(texte: String, formesSn: Set<String> = emptySet()): String? {
        val t = sansAccent(texte.replace('\u00A0', ' ').replace('\u202F', ' '))
        val m = reSnLabel.find(t)
        if (m != null) {
            val suite = t.substring(m.range.last + 1)
            val finLigne = suite.indexOf('\n').let { if (it < 0) suite.length else it }
            jetonSn(suite.substring(0, finLigne))?.let { return it }
            // Lignes suivantes : on saute les lignes vides et les lignes-libellés (« … : »).
            for (l in suite.substring(finLigne).split('\n').take(6)) {
                val s = l.trim()
                if (s.isEmpty() || s.endsWith(":")) continue
                jetonSn(s)?.let { return it }
            }
        }
        if (formesSn.isEmpty()) return null
        // Le matricule n'est pas un n° de série : sa valeur est retirée avant la recherche par forme.
        val sansMatricule = reMatricule.replace(t, " ")
        return SnFormat.candidates(sansMatricule, formesSn).firstOrNull()?.uppercase()
    }

    /** Premier jeton de [ligne] qui a la tête d'un n° de série, sinon null. */
    private fun jetonSn(ligne: String): String? {
        for (mot in ligne.split(Regex("""\s+"""))) {
            val w = mot.trim(',', ';', '.', '(', ')', ':', '\u2026')
            if (w.length < 8) continue
            if (!w.all { it.isLetterOrDigit() || it == '-' }) continue
            if (w.none { it.isDigit() } || w.none { it.isLetter() }) continue
            if (reWoRef.containsMatchIn(w)) continue
            return w.uppercase()
        }
        return null
    }

    /** Vrai si la chaîne ressemble à un n° de WO selon [motif] (saisie manuelle ou test). */
    fun estWoValide(saisie: String, motif: String? = null): Boolean {
        val regex = regexMotif(motif) ?: return false
        return regex.containsMatchIn(saisie.trim())
    }
}
