package com.ric.scantoutv5.receipt

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Nommage d'une capture de note de frais : `AAAA-MM-JJ_LIEU`.
 *
 * Règles actées (série NDF, déc. 2026) :
 * - date **avec zéros** (`2026-11-04`, jamais `2026-11-4`) ;
 * - date = la plus fiable trouvée par l'OCR, formats acceptés `JJ/MM/AA`, `JJ.MM.AAAA`,
 *   `JJ-MM-AAAA`, `AAAA-MM-JJ` (et les mêmes avec `.` ou `/`) — la première date **valide**
 *   du texte gagne, dans l'ordre de lecture ; à défaut on retombe sur la date de la capture ;
 * - lieu = bande d'en-tête + table des lieux ([ReceiptParser.lieuEntete], même scoring que
 *   `ndf_parser`), sinon premier token de l'en-tête (les libellés génériques « TICKET »,
 *   « RECU »… sont ignorés pour ne pas donner le même nom à tous les tickets) ;
 * - le nom est **toujours proposé, jamais imposé** : aucune écriture ici, l'UI pré-remplit un
 *   champ éditable, l'utilisateur valide.
 *
 * Kotlin pur (aucun import Android) : verrouillé par les tests JVM du package.
 */
object NdfName {

    /** Bande d'en-tête examinée (même fenêtre que [ReceiptParser]). */
    const val LIGNES_ENTETE = 14

    /** Longueur maximale du segment lieu (noms de fichiers courts, lisibles au partage). */
    private const val LIEU_MAX = 32

    /**
     * `AAAA-MM-JJ` en tête (`2026-11-04`) — testé AVANT [RE_ANNEE_APRES] : sans ça une date
     * ISO pourrait être relue `26-11-04` (aucun `\b` entre les chiffres, donc en pratique non,
     * mais l'ordre rend la règle explicite).
     */
    private val RE_ANNEE_AVANT = Regex("\\b(\\d{4})[./\\-](\\d{1,2})[./\\-](\\d{1,2})\\b")

    /** `JJ/MM/AA`, `JJ.MM.AAAA`, `JJ-MM-AAAA` (ordre français : jour d'abord). */
    private val RE_ANNEE_APRES = Regex("\\b(\\d{1,2})[./\\-](\\d{1,2})[./\\-](\\d{2,4})\\b")

    /** Mot d'en-tête : lettres/chiffres, apostrophes et tirets internes (`Q-PARK`). */
    private val RE_TOKEN = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'\\-]{1,}")

    /** `AAAA-MM-JJ_LIEU` (+ suffixe de collision `_2`), extension ignorée. */
    private val RE_NOM = Regex("^(\\d{4})-(\\d{2})-(\\d{2})_([A-Za-z0-9]+(?:-[A-Za-z0-9]+)*)(?:_\\d+)?$")

    /** En-têtes génériques : un ticket les porte tous, ils ne nomment pas un lieu. */
    private val MOTS_GENERIQUES = setOf(
        "TICKET", "TICKETS", "RECU", "FACTURE", "NOTE", "DATE", "HEURE", "TEL", "TELEPHONE",
        "SIRET", "SIREN", "TVA", "TOTAL", "MERCI", "CAISSE", "CLIENT", "MONTANT", "ESPECES",
        "CARTE", "BON", "COMMANDE", "DUPLICATA",
    )

    // ------------------------------------------------------------------ date

    /** Première date **valide** du texte, multi-formats ; `null` si aucune. */
    fun parseDate(texte: String?): LocalDate? {
        if (texte.isNullOrBlank()) return null
        for (ligne in texte.lines()) {
            if (ligne.isBlank()) continue
            val candidats = mutableListOf<Pair<Int, LocalDate>>()
            for (m in RE_ANNEE_AVANT.findAll(ligne)) {
                val d = dateValide(
                    annee = m.groupValues[1].toInt(),
                    mois = m.groupValues[2].toInt(),
                    jour = m.groupValues[3].toInt(),
                )
                if (d != null) candidats += m.range.first to d
            }
            for (m in RE_ANNEE_APRES.findAll(ligne)) {
                val anneeBrute = m.groupValues[3]
                val annee = (if (anneeBrute.length == 2) "20$anneeBrute" else anneeBrute).toInt()
                val d = dateValide(
                    annee = annee,
                    mois = m.groupValues[2].toInt(),
                    jour = m.groupValues[1].toInt(),
                )
                if (d != null) candidats += m.range.first to d
            }
            candidats.minByOrNull { it.first }?.let { return it.second }
        }
        return null
    }

    // ---------------------------------------------------------------- proposition

    /**
     * Nom proposé pour une capture NDF : `2026-11-04_VILLE`.
     *
     * @param texteOcr texte OCR de la capture (peut être `null` : rien à lire).
     * @param dateDefaut date de repli quand l'OCR n'en porte pas (date EXIF/mtime de la capture).
     * @param ville ville de la fiche NDF ([TicketFiche.ville]) : prioritaire quand elle est
     *   lisible, sinon repli sur le lieu de l'en-tête ([lieuPropose]).
     * @return `null` si la date **ou** le lieu manquent — un nom tronqué serait pire qu'aucune
     *   proposition (l'UI laisse alors le nom courant, éditable).
     */
    fun proposer(texteOcr: String?, dateDefaut: LocalDate? = null, ville: String? = null): String? {
        val date = parseDate(texteOcr) ?: dateDefaut ?: return null
        val segment = ville?.takeIf { it.isNotBlank() }?.let { slug(it) }?.takeIf { it.isNotEmpty() }
            ?: lieuPropose(texteOcr)
            ?: return null
        return "${date}_$segment"
    }

    /** Lieu de la bande d'en-tête (table des lieux, sinon premier token), en slug. */
    fun lieuPropose(texteOcr: String?): String? {
        val texte = texteOcr?.takeIf { it.isNotBlank() } ?: return null
        ReceiptParser.lieuEntete(texte)?.let { return slug(it) }
        return premierTokenEntete(texte)?.let { slug(it) }
    }

    /** Majuscules sans accents, tout caractère non alphanumérique → `-`. */
    fun slug(brut: String): String =
        Normalizer.normalize(brut, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9]+"), "-")
            .trim('-')
            .take(LIEU_MAX)
            .trim('-')

    // ---------------------------------------------------------------- contrôle

    /**
     * Vrai si [nomFichier] respecte `AAAA-MM-JJ_LIEU` : date zérotée et **réellement valide**,
     * lieu en majuscules/minuscules alphanumériques séparées par `-`, suffixe de collision `_2`
     * toléré. Lecture seule : ne renomme jamais rien.
     */
    fun estNomNdf(nomFichier: String): Boolean {
        val base = nomFichier.substringBeforeLast('.', nomFichier).trim()
        val m = RE_NOM.matchEntire(base) ?: return false
        return dateValide(
            annee = m.groupValues[1].toInt(),
            mois = m.groupValues[2].toInt(),
            jour = m.groupValues[3].toInt(),
        ) != null
    }

    /** Fichiers du groupe qui ne respectent pas le format (contrôle post-hoc, lecture seule). */
    fun horsFormat(noms: Collection<String>): List<String> = noms.filterNot { estNomNdf(it) }.sorted()

    // ------------------------------------------------------------------ interne

    /** Année bornée 2000–2100 : un « 1234-56-78 » de bruit OCR n'est pas une date de ticket. */
    private fun dateValide(annee: Int, mois: Int, jour: Int): LocalDate? =
        runCatching { LocalDate.of(annee, mois, jour) }.getOrNull()?.takeIf { it.year in 2000..2100 }

    /** Premier token porteur de sens de l'en-tête (les lignes vides sont sautées). */
    private fun premierTokenEntete(texte: String): String? {
        val lignes = texte.split("\n").map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }.take(LIGNES_ENTETE)
        for (ligne in lignes) {
            for (m in RE_TOKEN.findAll(ligne)) {
                val token = m.value.trim('-', '\'')
                if (token.length < 3) continue
                if (token.none { it.isLetter() }) continue
                if (ReceiptParser.normaliser(token) in MOTS_GENERIQUES) continue
                return token
            }
        }
        return null
    }
}
