package com.ric.scantoutv5.receipt

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Nommage d'une capture de note de frais : `AAAA-MM-JJ_LIEU`.
 *
 * Règles actées (série NDF, déc. 2026) :
 * - date **avec zéros** (`2026-11-04`, jamais `2026-11-4`) ;
 * - date = la plus fiable trouvée par l'OCR, lue par le moteur de [ReceiptParser.dateTicket] :
 *   formats `JJ/MM/AA`, `JJ.MM.AAAA`, `JJ-MM-AAAA`, `AAAA-MM-JJ` (et `.` ou `/`), confusion OCR
 *   des chiffres corrigée (`O6-11-26` → `06-11-26`, `20Z6` → `2026`), lignes « expiration /
 *   validité » et heures en forme de date (`A 14-04-14`) ignorées, dates futures ou hors
 *   fenêtre rejetées, priorité aux lignes de contexte (`DATE`, `LE`, `ENTREE`, …) ; à défaut
 *   la date de la capture sert de repli ;
 * - lieu = bande d'en-tête + table des lieux ([ReceiptParser.lieuEntete], même scoring que
 *   `ndf_parser`), sinon premier token de l'en-tête (les libellés génériques « TICKET »,
 *   « RECU »… et le bruit OCR sont ignorés pour ne pas donner le même nom à tous les tickets) ;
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

     /**
      * Mots bruités lus par l'OCR (fragments de mise en page, sigles, libellés de total) : jamais
      * un nom de fichier. `SAT` = fragment OCR du ticket McDonald's du S25 (« SAT 158 »).
      */
     private val MOTS_BRUIT = MOTS_GENERIQUES + setOf(
         "SAT", "HT", "TTC", "EUR", "AVOIR", "RENDU", "PAYE", "PRIX", "QTE", "ARTICLE",
         "ADRESSE", "WEB", "WWW", "SARL", "SAS", "SASU", "RCS", "NAF", "APE", "PAGE",
         "NUM", "NUMERO", "EDITION", "IMPRESSION", "VALIDITE", "EXPIRATION", "CARTE",
     )

     // ------------------------------------------------------------------ date

     /**
      * Date du ticket, lue par le **même** moteur que [ReceiptParser] ([ReceiptParser.dateTicket]) :
      * normalisation OCR des chiffres, rejet des dates futures / d'expiration / heures en forme de
      * date, priorité aux lignes de contexte. `null` si aucune date plausible.
      */
     fun parseDate(texte: String?, aujourdhui: LocalDate = LocalDate.now()): LocalDate? =
         ReceiptParser.dateTicket(texte, aujourdhui)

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
    fun proposer(
        texteOcr: String?,
        dateDefaut: LocalDate? = null,
        ville: String? = null,
        aujourdhui: LocalDate = LocalDate.now(),
    ): String? {
        val date = parseDate(texteOcr, aujourdhui) ?: dateDefaut ?: return null
        val segment = ville?.takeIf { it.isNotBlank() }?.let { slug(it) }?.takeIf { it.isNotEmpty() }
            ?: lieuPropose(texteOcr)
            ?: return null
        return "${date}_$segment"
    }

    /**
     * Nom automatique proposé par le bouton « Nom auto » de la fenêtre de renommage.
     *
     * Même moteur que [proposer] (format NDF `AAAA-MM-JJ_LIEU`, date OCR fiable sinon date photo),
     * avec un choix de segment plus tolérant et **sans bruit OCR** :
     * 1. ville de la fiche ([TicketFiche.ville]) ou ville lue par [ReceiptParser] (`13600 LA CIOTAT`) ;
     * 2. lieu de l'en-tête ([ReceiptParser.lieuEntete] : `CHU`, `ESSO`, `MCDONALD`) ou de la fiche ;
     * 3. premier token d'en-tête significatif (merchant, ≥ 4 caractères, hors bruit) ;
     * 4. type du ticket (`PARKING`, `CARBURANT`, `REPAS`…) quand rien d'autre n'est lisible.
     *
     * Les fragments bruités (`SAT`, `TVA`, `TOTAL`, `CARTE`, nombres) ne nomment jamais la capture.
     * `null` si la date (OCR ou photo) ou tout segment lisible manque.
     */
    fun nomAuto(
        texteOcr: String?,
        dateDefaut: LocalDate? = null,
        ville: String? = null,
        fiche: TicketFiche? = null,
        aujourdhui: LocalDate = LocalDate.now(),
    ): String? {
        val texte = texteOcr?.takeIf { it.isNotBlank() }
        val date = parseDate(texte, aujourdhui) ?: dateDefaut ?: return null
        val record = texte?.let { ReceiptParser.parse(it) }
        val candidats = listOfNotNull(
            ville,
            fiche?.ville,
            record?.ville,
            ReceiptParser.lieuEntete(texte.orEmpty()),
            fiche?.lieu,
            tokenEnteteSignificatif(texte),
        )
        val segment = candidats.firstNotNullOfOrNull { brut ->
            slug(brut).takeIf { it.isNotEmpty() && !estBruit(it) }
        } ?: run {
            val type = listOfNotNull(record?.type, fiche?.type)
                .firstOrNull { ReceiptParser.normaliser(it) != "A CLASSER" }
            type?.let { slug(it) }?.takeIf { it.isNotEmpty() && !estBruit(it) }
        }
        return segment?.let { "${date}_$it" }
    }

    /**
     * Nom corrigé quand [nomActuel] est **déjà au format NDF** mais daté d'une mauvaise lecture
     * OCR (ex. `2028-03-31_LA-CIOTAT` → `2026-12-08_LA-CIOTAT`) : `null` si le nom hors format,
     * ou si la proposition est identique au nom courant hors suffixe de collision `_2` (idempotent).
     */
    fun propositionCorrigee(
        nomActuel: String,
        texteOcr: String?,
        dateDefaut: LocalDate? = null,
        ville: String? = null,
        aujourdhui: LocalDate = LocalDate.now(),
    ): String? {
        if (!estNomNdf(nomActuel)) return null
        val base = proposer(texteOcr, dateDefaut, ville, aujourdhui) ?: return null
        return base.takeIf { !memeNom(it, nomActuel) }
    }

    /** Vrai si deux noms désignent la même base (extension et suffixe `_2`/`_3` ignorés). */
    fun memeNom(a: String, b: String): Boolean = sansSuffixe(a) == sansSuffixe(b)

    /** Base du nom sans extension ni suffixe de collision `_n`. */
    fun sansSuffixe(nom: String): String =
        nom.substringBeforeLast('.', nom).trim().replace(Regex("_\\d+$"), "")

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

    /** Un segment est du bruit s'il est un libellé générique, un sigle, ou sans lettre. */
    private fun estBruit(segment: String): Boolean {
        if (segment.none { it.isLetter() }) return true
        val parties = segment.split('-')
        return parties.all { it in MOTS_BRUIT || it.none { c -> c.isLetter() } }
    }

    /** Premier token porteur de sens de l'en-tête (les lignes vides sont sautées). */
    private fun premierTokenEntete(texte: String): String? = tokenEntete(texte, longueurMin = 3)

    /** Token d'en-tête de merchant pour [nomAuto] : ≥ 4 caractères, ni nombre, ni bruit OCR. */
    private fun tokenEnteteSignificatif(texte: String?): String? =
        texte?.takeIf { it.isNotBlank() }?.let { tokenEntete(it, longueurMin = 4) }

    private fun tokenEntete(texte: String, longueurMin: Int): String? {
        val lignes = texte.split("\n").map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }.take(LIGNES_ENTETE)
        for (ligne in lignes) {
            for (m in RE_TOKEN.findAll(ligne)) {
                val token = m.value.trim('-', '\'')
                if (token.length < longueurMin) continue
                if (token.count { it.isLetter() } < 2) continue
                if (ReceiptParser.normaliser(token) in MOTS_BRUIT) continue
                return token
            }
        }
        return null
    }
}
