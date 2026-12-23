package com.ric.scantoutv5.receipt

import com.ric.scantoutv5.Texte
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.Locale

/**
 * Parseur déterministe d'un ticket de note de frais, porté du prototype validé
 * (`ndf_parser.final.py`, 3/3 tickets réels en confiance haute).
 *
 * Entrée = le texte OCR d'une capture, une ligne par ligne (ce que produit
 * `OcrEngine.recognize(...).joinToString("\n") { it.text }`). Pur Kotlin : aucun `android.*`,
 * aucun réseau, aucun modèle de vision.
 *
 * Chaque règle ci-dessous vient d'un échec réel du prototype — ne pas les « simplifier » :
 * 1. lieu en **mot entier** normalisé (sinon « AUTOROUTE » matche un ticket de station) ;
 * 2. lieu par **scoring de spécificité** (fin d'en-tête, catégorie, ligne) ;
 * 3. montant par **scoring de contexte**, jamais « le plus grand nombre » (sinon 6,50 au lieu de 8,58) ;
 * 4. date **validée** par [LocalDate.of], premières lignes parcourues dans l'ordre ;
 * 5. TVA : **pas de taux sans `%`** (sinon « TVA type 3 / 6.50 » produit le taux 3) ;
 * 6. aucun match de lieu ⇒ [Categorie.A_CLASSER], jamais une catégorie devinée.
 */
object ReceiptParser {

    // ---------------------------------------------------------------- regex

    /** Montant : 1 à 4 chiffres, séparateur décimal, délimité (pas un morceau de nombre plus long). */
    private val RE_MONTANT = Regex("(?<![\\d.,])(\\d{1,4}[.,]\\d{2})(?![\\d.,])")
    /**
     * Jeton de date, avec les **confusions OCR** courantes des chiffres : `O/o` (0), `I/l` (1),
     * `Z/z` (2), `S/s` (5), `B` (8). Le jeton doit être isolé (ni lettre ni chiffre collé) et
     * contenir au moins un vrai chiffre : un mot comme « BOITE » n'est jamais touché.
     */
    private val RE_DATE = Regex("(?<![A-Za-z0-9])([0-9OoIlZzSsB]{1,4})[./\\-]([0-9OoIlZzSsB]{1,2})[./\\-]([0-9OoIlZzSsB]{1,4})(?![A-Za-z0-9])")
    private val RE_HEURE = Regex("\\b([01]?\\d|2[0-3])[:hH]([0-5]\\d)\\b")

    /** Lignes « date d'expiration / validité » : jamais la date du ticket (ni la ligne suivante). */
    private val MOTS_EXPIRATION = listOf("EXPIR", "VALID", "VALABLE", "JUSQU'AU", "JUSQU A", "FIN DE VALIDITE")

    /** Contexte « HEURE » / « H : » : la ligne qui le porte désigne l'heure du ticket. */
    private val RE_LIGNE_HEURE = Regex("\\bHEURE\\b|\\bH\\s*:")

    /**
     * Lignes qui ne portent jamais l'heure du ticket : taux, total, paiement, téléphone, n° de
     * transaction/carte, validité de carte. `\bTEL` attrape aussi `TELEPHONE` (jamais `HOTEL` :
     * pas de frontière de mot avant `TEL`).
     */
    private val RE_LIGNE_HORS_HEURE = Regex("\\b(TVA|TOTAL|MONTANT|ESPECES|CARTE|CB|SIRET|SIREN|TEL|EXPIR|VALID)")

    /** Ponctuation de bord tolérée autour d'une heure seule : `(12:34)`, `12:34.`, `- 12:34 -`. */
    private const val PONCTUATION_HEURE = ".,;:-()[]*·/\\|"

    /** Contexte qui désigne la date du ticket quand plusieurs candidats cohabitent. */
    private val MOTS_CONTEXTE_DATE = listOf("DATE", "ENTREE", "PAIEMENT", "CDE", "DUPLICATA", "OPERATION", "ANALYSE BUDGETAIRE")
    private val RE_CONTEXTE_LE = Regex("\\bLE\\b")
    private val RE_CONTEXTE_HEURE = Regex("\\bA\\s*1\\d\\s*H")

    /** « A 14-04-14 », « A: 14-04-14 », « à 14-04-14 » : une HEURE écrite en forme de date. */
    private val RE_AVANT_HEURE = Regex("(?:^|[^A-Z0-9])(?:A|À|A\\s*:)\\s*$")

    /** Fenêtre de plausibilité : rejette un « 2014-04-14 » isolé ou une date inventée. */
    private const val ANNEES_AVANT = 5
    private const val ANNEES_APRES = 1

    /** Le `%` est obligatoire : c'est lui qui distingue « TVA 20 % » de « TVA type 3 ». */
    private val RE_TVA = Regex("\\bTVA\\b[^\\d]{0,12}(\\d{1,2}(?:[.,]\\d+)?)\\s*%[^\\d]{0,15}(\\d{1,4}[.,]\\d{2})?")
    private val RE_CB = Regex("(?:CARTE\\s*BANCAIRE|CB|VISA|SANS\\s*CONTACT|MASTERCARD)")
    private val RE_ESPECES = Regex("ESPECES?")

    private val RE_LIGNE_TAUX = Regex("(TVA|HT|HORS\\s*TAXE)")
    private val RE_PENALITE = Regex("(FPS|DEPASSEMENT|JUSQU|APRES|FORFAIT)")
    private val RE_ENTREE = Regex("(DEBUT|ENTREE)")

    /** Ligne d'adresse « 13600 LA CIOTAT » → ville. */
    private val RE_CODE_POSTAL = Regex("\\b(\\d{5})[ \\u00A0]+([A-Z\\u00C0-\\u00DD][A-Z\\u00C0-\\u00DD'\\- ]{1,34})")

    /** Mots de contexte qui désignent un total (recherche sur la ligne normalisée). */
    private val CLES_TOTAL = listOf("TOTAL", "MONTANT", "TTC", "A PAYER", "NET A PAYER", "MONTANT REEL", "DEBIT", "TOTAL TTC")

    /** Nombre de lignes d'en-tête examinées pour le lieu (au-delà, un « AUTOROUTE » est du bruit). */
    private const val LIGNES_ENTETE = 14

    // ------------------------------------------- en-tête (repli lieu inconnu, nommage NDF)

    /** Mot d'en-tête : lettres/chiffres, apostrophes et tirets internes (`Q-PARK`). */
    private val RE_TOKEN_ENTETE = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'\\-]{1,}")

    /** Longueur minimale du libellé de repli (le nommage NDF exige 4 caractères, cf. [NdfName]). */
    private const val ENTETE_LONGUEUR_MIN = 3

    /** En-têtes génériques : un ticket les porte tous, ils ne nomment pas un lieu. */
    private val MOTS_GENERIQUES = setOf(
        "TICKET", "TICKETS", "RECU", "FACTURE", "NOTE", "DATE", "HEURE", "TEL", "TELEPHONE",
        "SIRET", "SIREN", "TVA", "TOTAL", "MERCI", "CAISSE", "CLIENT", "MONTANT", "ESPECES",
        "CARTE", "BON", "COMMANDE", "DUPLICATA",
    )

    /**
     * Mots bruités lus par l'OCR (fragments de mise en page, sigles, libellés de total, voies) :
     * jamais un libellé de lieu. `SAT` = fragment OCR du ticket McDonald's du S25 (« SAT 158 »).
     * Partagé avec [NdfName] : une seule liste, jamais deux copies qui divergent.
     */
    internal val MOTS_BRUIT = MOTS_GENERIQUES + setOf(
        "SAT", "HT", "TTC", "EUR", "AVOIR", "RENDU", "PAYE", "PRIX", "QTE", "ARTICLE",
        "ADRESSE", "WEB", "WWW", "SARL", "SAS", "SASU", "RCS", "NAF", "APE", "PAGE",
        "NUM", "NUMERO", "EDITION", "IMPRESSION", "VALIDITE", "EXPIRATION",
        "RUE", "AVENUE", "AV", "BOULEVARD", "BD", "PLACE", "CHEMIN", "ROUTE", "ALLEE", "IMPASSE",
    )

    // ------------------------------------------------- table des lieux compilée

    private val LIEUX_MATCH: List<Pair<Lieu, Regex>> = LieuxTable.entrees.map { lieu ->
        lieu to Regex("\\b" + Regex.escape(normaliser(lieu.motCle)) + "\\b")
    }

    // ---------------------------------------------------------------- API

    /** Parse un ticket. Ne rend jamais `null` : sans match, `categorie = A_CLASSER`. */
    fun parse(text: String): ReceiptRecord = parseInterne(text)

    /**
     * Lieu de la **bande d'en-tête**, restreint à [LieuxTable] (même fenêtre et même scoring que
     * [parse]) : nom normalisé quand la table en fournit un (« CHU »), sinon le mot-clé de
     * la table (« ESSO ») — jamais la ligne OCR brute, trop longue et variable pour un nom de
     * fichier. `null` si aucun mot-clé connu n'apparaît dans l'en-tête.
     *
     * Utilisé par le nommage NDF (`NdfName`) ; ne modifie rien et ne relit pas le reste du ticket
     * (ni montants ni TVA).
     */
    fun lieuEntete(text: String): String? {
        val cand = trouverLieu(lignesDe(text)) ?: return null
        return cand.lieu.nom ?: cand.lieu.motCle
    }

    /**
     * Libellé de repli de l'en-tête quand [LieuxTable] ne reconnaît pas le commerçant : premier
     * token significatif de l'en-tête (`≥ 3` caractères, au moins 2 lettres, hors [MOTS_BRUIT]),
     * `null` si aucun. Même philosophie que [lieuEntete] et que le nommage NDF ([NdfName]) :
     * jamais la ligne OCR brute, jamais un libellé générique (`TICKET`, `TOTAL`, `RUE`…), jamais
     * une ligne de montant, de date, de téléphone ou d'adresse web.
     */
    fun lieuEnTete(text: String): String? = tokenEntete(lignesDe(text), ENTETE_LONGUEUR_MIN)?.first

    /**
     * Premier token porteur de sens de l'en-tête et la ligne qui le porte (`ligne` = ligne OCR
     * nettoyée). `longueurMin` = 3 pour un libellé de lieu, 4 pour un segment de nom de fichier.
     */
    private fun tokenEntete(lignes: List<String>, longueurMin: Int): Pair<String, String>? {
        for (ligne in lignes.take(LIGNES_ENTETE)) {
            if (!ligneEnteteCandidate(ligne)) continue
            for (m in RE_TOKEN_ENTETE.findAll(ligne)) {
                val token = m.value.trim('-', '\'')
                if (token.length < longueurMin) continue
                if (token.count { it.isLetter() } < 2) continue
                if (normaliser(token) in MOTS_BRUIT) continue
                return token to ligne.trim()
            }
        }
        return null
    }

    /** Token d'en-tête de merchant pour le nommage NDF : ≥ 4 caractères, ni nombre, ni bruit. */
    internal fun tokenEnteteSignificatif(text: String?, longueurMin: Int = 4): String? =
        text?.takeIf { it.isNotBlank() }?.let { tokenEntete(lignesDe(it), longueurMin)?.first }

    /** Lignes non vides du texte OCR, fins de ligne CR retirées (même découpe que [parse]). */
    private fun lignesDe(text: String): List<String> =
        text.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }

    /**
     * Ligne d'en-tête exploitable comme libellé de lieu : ni montant, ni date/heure, ni téléphone
     * (≥ 6 chiffres : tél., n° de carte, SIRET), ni adresse web, ni ligne « code postal + ville ».
     * Une ligne d'adresse reste candidate pour ses autres mots, mais `RUE`, `12`… sont écartés par
     * [tokenEntete].
     */
    private fun ligneEnteteCandidate(ligne: String): Boolean {
        val l = ligne.trim()
        if (l.isEmpty()) return false
        val n = normaliser(l)
        if ('@' in l || "WWW" in n) return false
        if (RE_MONTANT.containsMatchIn(l)) return false
        if (RE_HEURE.containsMatchIn(l)) return false
        if (RE_DATE.containsMatchIn(normaliserChiffresDates(l))) return false
        if (RE_CODE_POSTAL.containsMatchIn(n)) return false
        if (l.count { it.isDigit() } >= 6) return false
        return true
    }

    /**
     * Parse un ticket **filtré sur une période** : `mois` hors [periode] (ou date absente) ⇒ `null`.
     * C'est un filtre dur — jamais de correction de date pour rentrer dans la période.
     */
    fun parse(text: String, periode: YearMonth): ReceiptRecord? {
        val r = parseInterne(text)
        return if (r.mois == periode) r else null
    }

    // ------------------------------------------------------------ extraction

    private fun parseInterne(text: String): ReceiptRecord {
        val lignes = text.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }

        val lieuCand = trouverLieu(lignes)
        // Table muette (commerçant inconnu) : libellé de repli de l'en-tête, jamais un lieu vide.
        // La catégorie reste A_CLASSER (règle 6) et la confiance A_VERIFIER : rien n'est deviné.
        val entete = if (lieuCand == null) tokenEntete(lignes, ENTETE_LONGUEUR_MIN) else null
        val montants = classerMontants(lignes)
        val dateHeure = dateHeureTicket(lignes.joinToString("\n"))
        val tvas = trouverTva(text)
        val categorie = lieuCand?.lieu?.categorie ?: Categorie.A_CLASSER
        val sousType = if (categorie == Categorie.REPAS) slotRepas(dateHeure?.heure) else null
        val montant = montants.firstOrNull()?.valeur
        val lieu = lieuCand?.lieu

        return ReceiptRecord(
            lieu = lieu?.nom ?: lieuCand?.let { normaliserLibelle(it.ligne) } ?: entete?.first,
            lieuBrut = lieuCand?.ligne ?: entete?.second.orEmpty(),
            ville = lieu?.ville ?: trouverVille(lignes),
            type = libelleType(categorie, sousType),
            categorie = categorie,
            sousType = sousType,
            date = dateHeure?.date,
            mois = dateHeure?.date?.let { YearMonth.from(it) },
            heure = dateHeure?.heure,
            montantTtc = montant,
            tva = tvas.firstOrNull(),
            tvaParTaux = tvas,
            paiement = trouverPaiement(text),
            referenceExterne = null, // jamais parsée : champ manuel de la fiche
            confiance = if (lieuCand != null && dateHeure != null && montant != null) Confiance.HAUTE else Confiance.A_VERIFIER,
            alternativesMontant = montants.drop(1).take(3).map { it.valeur },
        )
    }

    // ---------------------------------------------------------------- lieu

    /** Uniformise ligne et mot-clé : accents retirés (NFD + marques), majuscules. */
    fun normaliser(s: String): String = Texte.foldMaj(s)

    private data class CandidatLieu(val score: Double, val lieu: Lieu, val ligne: String)

    /**
     * Scoring de spécificité : longueur du mot-clé, bonus d'en-tête, pénalité de position,
     * bonus carburant (+6 : une station d'autoroute reste du carburant), pénalité péage tardif
     * (−4 : mention d'autoroute en tête d'un ticket de station).
     */
    private fun trouverLieu(lignes: List<String>): CandidatLieu? {
        val cands = mutableListOf<CandidatLieu>()
        for ((i, ligne) in lignes.take(LIGNES_ENTETE).withIndex()) {
            val n = normaliser(ligne)
            for ((lieu, re) in LIEUX_MATCH) {
                if (!re.containsMatchIn(n)) continue
                var score = lieu.motCle.length + (if (i < 3) 3 else 0) - i * 0.3
                if (lieu.categorie == Categorie.STATION_SERVICE) score += 6
                if (lieu.categorie == Categorie.PEAGE && i > 2) score -= 4
                cands += CandidatLieu(score, lieu, ligne.trim())
            }
        }
        if (cands.isEmpty()) return null
        // Un libellé normalisé connu (nom non nul) désigne un lieu identifié ; un descripteur
        // générique (« Parc de stationnement », plus long que « CHU ») ne fait que confirmer la
        // catégorie. Sans cette priorité, le mot-clé générique volerait le nom du lieu.
        val nommes = cands.filter { it.lieu.nom != null }
        return (if (nommes.isNotEmpty()) nommes else cands).maxByOrNull { it.score }
    }

    /** Libellé de repli quand la table ne fournit pas de nom : la ligne OCR, nettoyée. */
    private fun normaliserLibelle(ligne: String): String? =
        ligne.trim().takeIf { it.isNotEmpty() }

    /** Ville : libellé certain de la table, sinon ligne « code postal + ville » (mise en forme Titre). */
    private fun trouverVille(lignes: List<String>): String? {
        for (ligne in lignes) {
            val m = RE_CODE_POSTAL.find(ligne) ?: continue
            val brute = m.groupValues[2].trim()
            if (brute.isEmpty()) continue
            return brute.split(" ", "-").filter { it.isNotEmpty() }
                .joinToString(if ("-" in brute) "-" else " ") { mot ->
                    mot.lowercase(Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) }
                }
        }
        return null
    }

    // ---------------------------------------------------------------- montant

    private data class CandidatMontant(val valeur: Double, val ligne: String, val score: Double)

    /**
     * Classe tous les montants du ticket par contexte. Le total gagne par : position basse,
     * mots-clés de total, et **répétition du même littéral** (un total apparaît plusieurs fois :
     * ligne de total, ligne de carte, pied de ticket).
     */
    private fun classerMontants(lignes: List<String>): List<CandidatMontant> {
        val cands = mutableListOf<CandidatMontant>()
        for ((i, ligne) in lignes.withIndex()) {
            val n = normaliser(ligne)
            for (m in RE_MONTANT.findAll(ligne)) {
                val litteral = m.groupValues[1]
                val valeur = litteral.replace(',', '.').toDoubleOrNull() ?: continue
                if (valeur <= 0.0 || valeur > 5000.0) continue // rejet : jamais un total plausible

                var score = 0.0
                val base = (i.toDouble() / maxOf(1, lignes.size)) * 1.5 // bas de ticket = poids fort
                if (CLES_TOTAL.any { it in n }) score += 3
                if ('%' in ligne) score -= 4 // ligne de taux, pas un total
                if (RE_LIGNE_TAUX.containsMatchIn(n)) score -= 2
                if (RE_PENALITE.containsMatchIn(n)) score -= 5 // tarifs de pénalité, jamais le prix payé
                if (RE_ENTREE.containsMatchIn(n) && "FIN" !in n) score -= 2
                if (valeur >= 1.0) score += 0.5
                val occurrences = lignes.count { ligneAutre ->
                    Regex("(?<![\\d.,])" + Regex.escape(litteral) + "(?![\\d.,])").containsMatchIn(ligneAutre)
                }
                score += minOf(occurrences, 3) * 0.8

                cands += CandidatMontant(valeur, ligne.trim(), score + base)
            }
        }
        return cands.sortedByDescending { it.score }
    }

    // ---------------------------------------------------------------- date

    internal data class DateHeure(val date: LocalDate, val heure: LocalTime?)

    /**
     * Date du ticket (et heure lue sur la même ligne), **avec contexte** :
     * 1. les jetons de date sont d'abord corrigés des confusions OCR (`O6-11-26` → `06-11-26`,
     *    `20Z6` → `2026`) ;
     * 2. les lignes « expiration / validité » (et la ligne suivante qui porte leur valeur) sont
     *    ignorées ;
     * 3. une heure en forme de date précédée de `A`/`à` (`A 14-04-14`) est ignorée ;
     * 4. une date impossible, **future** (> demain) ou hors fenêtre `année ± [5, 1]` est rejetée ;
     * 5. entre plusieurs candidats valides, une ligne porteuse de contexte (`DATE`, `LE `,
     *    `ENTREE`, `PAIEMENT`, `CDE`, `DUPLICATA`, `OPERATION`, `ANALYSE BUDGETAIRE`, `A 1x h`)
     *    gagne ; sinon l'ordre de lecture décide ;
     * 6. l'heure est lue sur la ligne de date, sinon **hors** de cette ligne
     *    ([heureHorsLigneDate] : `HEURE 12:34`, `12:34`, `à 19:45`…).
     *
     * `null` si aucune date plausible.
     */
    fun dateTicket(texte: String?, aujourdhui: LocalDate = LocalDate.now()): LocalDate? =
        dateHeureTicket(texte, aujourdhui)?.date

    internal fun dateHeureTicket(texte: String?, aujourdhui: LocalDate = LocalDate.now()): DateHeure? {
        if (texte.isNullOrBlank()) return null
        val lignes = texte.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        val candidats = mutableListOf<Triple<Boolean, DateHeure, Int>>() // (contexte, valeur, position)
        var sauterSuivante = false
        for ((i, ligne) in lignes.withIndex()) {
            val n = normaliser(ligne)
            val ligneDates = normaliserChiffresDates(ligne)
            if (sauterSuivante) {
                sauterSuivante = false
                if (RE_DATE.containsMatchIn(ligneDates)) continue
            }
            if (MOTS_EXPIRATION.any { it in n }) {
                // La valeur est sur la ligne suivante seulement si elle n'est pas déjà sur celle-ci.
                if (!RE_DATE.containsMatchIn(ligneDates)) sauterSuivante = true
                continue
            }
            val contexte = MOTS_CONTEXTE_DATE.any { it in n } ||
                RE_CONTEXTE_LE.containsMatchIn(n) ||
                RE_CONTEXTE_HEURE.containsMatchIn(n)
            val ligneUp = ligneDates.uppercase(Locale.FRENCH)
            for (m in RE_DATE.findAll(ligneDates)) {
                if (estHeureEnFormeDate(ligneUp, m)) continue
                val d = dateDuMatch(m, aujourdhui) ?: continue
                val heure = RE_HEURE.find(ligneDates)?.let { h ->
                    runCatching { LocalTime.of(h.groupValues[1].toInt(), h.groupValues[2].toInt()) }.getOrNull()
                }
                candidats += Triple(contexte, DateHeure(d, heure), i * 10_000 + m.range.first)
            }
        }
        if (candidats.isEmpty()) return null
        val retenu = candidats.firstOrNull { it.first }
            ?: candidats.minByOrNull { it.third }
            ?: return null
        val dh = retenu.second
        // L'heure peut être écrite sur une autre ligne que la date (`HEURE 12:34`, `12:34`,
        // `à 19:45`…) : la ligne de date fait foi quand elle porte déjà une heure.
        return if (dh.heure != null) dh else dh.copy(heure = heureHorsLigneDate(lignes))
    }

    /**
     * Heure du ticket lue **hors de la ligne de date**, quand celle-ci n'en porte pas.
     *
     * Candidats = jetons [RE_HEURE] isolés des lignes qui ne sont ni « expiration / validité »
     * (ni la ligne de valeur qui les suit), ni montant / taux / paiement / téléphone / n° de
     * carte (`%`, `TVA`, `TOTAL`, `MONTANT`, `ESPECES`, `CARTE`, `CB`, `SIRET`, `SIREN`, `TEL`,
     * `N°`, `EXPIR`, `VALID`) ; un jeton collé à d'autres chiffres ou séparateurs (`1:12:34`,
     * `12:34.56`) est écarté, les secondes d'un horaire complet (`12:34:56`) sont jetées.
     *
     * Scoring (le meilleur gagne, à égalité la ligne la plus haute du ticket) :
     * 1. ligne portant `HEURE` (ou `H :`) ;
     * 2. ligne qui n'est **que** l'heure (`12:34`, `(12:34)`, `12:34.`) ;
     * 3. heure précédée de `A`/`à` ;
     * 4. jeton d'heure isolé.
     *
     * `null` si aucune candidate plausible.
     */
    private fun heureHorsLigneDate(lignes: List<String>): LocalTime? {
        var meilleurScore = -1
        var meilleure: LocalTime? = null
        var sauterSuivante = false // ligne de valeur d'une mention « expiration / validité »
        for (ligne in lignes) {
            val n = normaliser(ligne)
            if (sauterSuivante) {
                sauterSuivante = false
                continue
            }
            if (MOTS_EXPIRATION.any { it in n }) {
                sauterSuivante = true
                continue
            }
            if ('%' in ligne || "N°" in n || RE_LIGNE_HORS_HEURE.containsMatchIn(n)) continue
            for (m in RE_HEURE.findAll(ligne)) {
                val fin = finJetonHeure(ligne, m) ?: continue
                val heure = runCatching {
                    LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
                }.getOrNull() ?: continue
                val score = when {
                    RE_LIGNE_HEURE.containsMatchIn(n) -> 3
                    estSeuleHeure(ligne, m, fin) -> 2
                    precedeDeA(ligne, m) -> 1
                    else -> 0
                }
                if (score > meilleurScore) {
                    meilleurScore = score
                    meilleure = heure
                }
            }
        }
        return meilleure
    }

    /**
     * Fin exclusive du jeton d'heure (`HH:MM`, secondes `12:34:56` comprises), `null` si le jeton
     * est collé à un chiffre ou à un séparateur numérique (`1:12:34`, `12:34.56`, `12:34/…`).
     */
    private fun finJetonHeure(ligne: String, m: MatchResult): Int? {
        val avant = ligne.getOrNull(m.range.first - 1)
        if (avant != null) {
            if (avant.isDigit() || avant in ",./-") return null
            // `1:12:34` : un `:` précédé d'un chiffre = horaire à champs, pas un jeton isolé.
            if (avant == ':' && ligne.getOrNull(m.range.first - 2)?.isDigit() == true) return null
        }
        var fin = m.range.last + 1
        // Secondes d'un horaire complet (`12:34:56`) : jetées, le jeton reste l'heure.
        if (ligne.getOrNull(fin) == ':' &&
            ligne.getOrNull(fin + 1)?.isDigit() == true &&
            ligne.getOrNull(fin + 2)?.isDigit() == true &&
            ligne.getOrNull(fin + 3)?.let { it.isDigit() || it in ",.:/-" } != true
        ) fin += 3
        val apres = ligne.getOrNull(fin)
        if (apres != null) {
            if (apres.isDigit() || apres in ",:/-") return null
            if (apres == '.' && ligne.getOrNull(fin + 1)?.isDigit() == true) return null
        }
        return fin
    }

    /** Vrai si la ligne ne porte que l'heure, ponctuation de bord tolérée (`12:34`, `(12:34)`). */
    private fun estSeuleHeure(ligne: String, m: MatchResult, fin: Int): Boolean =
        ligne.trim().trim { it.isWhitespace() || it in PONCTUATION_HEURE } ==
            ligne.substring(m.range.first, fin)

    /** Vrai si l'heure est précédée de `A`/`À` (`à 19:45`, `A 14 h`). */
    private fun precedeDeA(ligne: String, m: MatchResult): Boolean =
        RE_AVANT_HEURE.containsMatchIn(ligne.substring(0, m.range.first).uppercase(Locale.FRENCH))

    /** Corrige les seules confusions de chiffres dans les jetons de date ; les mots restent intacts. */
    private fun normaliserChiffresDates(ligne: String): String =
        RE_DATE.replace(ligne) { m ->
            val token = m.value
            if (token.none { it.isDigit() }) token
            else token.map { c ->
                when (c) {
                    'O', 'o' -> '0'
                    'I', 'l' -> '1'
                    'Z', 'z' -> '2'
                    'S', 's' -> '5'
                    'B' -> '8'
                    else -> c
                }
            }.joinToString("")
        }

    /** Vrai si le match est une heure `HH-MM-SS` précédée de `A`/`A:`/`à` (pas une date). */
    private fun estHeureEnFormeDate(ligneUppercase: String, m: MatchResult): Boolean {
        val g = m.groupValues
        if (g[1].length > 2 || g[2].length > 2 || g[3].length > 2) return false
        val hh = g[1].toIntOrNull() ?: return false
        val mm = g[2].toIntOrNull() ?: return false
        val ss = g[3].toIntOrNull() ?: return false
        if (hh > 23 || mm > 59 || ss > 59) return false
        val avant = ligneUppercase.substring(0, m.range.first)
        return RE_AVANT_HEURE.containsMatchIn(avant)
    }

    /** Date d'un match valide et plausible (fenêtre d'année, pas plus tard que demain). */
    private fun dateDuMatch(m: MatchResult, aujourdhui: LocalDate): LocalDate? {
        val g1 = m.groupValues[1]
        val g2 = m.groupValues[2]
        val g3 = m.groupValues[3]
        val valeurs: Triple<Int?, Int?, Int?> = if (g1.length == 4) {
            Triple(g3.toIntOrNull(), g2.toIntOrNull(), g1.toIntOrNull())
        } else {
            val a = g3.toIntOrNull()?.let { if (g3.length == 2) 2000 + it else it }
            Triple(g1.toIntOrNull(), g2.toIntOrNull(), a)
        }
        val jour = valeurs.first
        val mois = valeurs.second
        val annee = valeurs.third
        if (jour == null || mois == null || annee == null) return null
        if (annee !in (aujourdhui.year - ANNEES_AVANT)..(aujourdhui.year + ANNEES_APRES)) return null
        if (annee > 2100 || annee < 2000) return null
        val date = try {
            LocalDate.of(annee, mois, jour)
        } catch (e: DateTimeException) {
            return null
        }
        if (date.isAfter(aujourdhui.plusDays(1))) return null
        return date
    }

    /** Midi 11 h–15 h, soir ≥ 18 h ou < 2 h, sinon aucun créneau. */
    private fun slotRepas(heure: LocalTime?): SousType? {
        val h = heure?.hour ?: return null
        return when {
            h in 11..14 -> SousType.REPAS_MIDI
            h >= 18 || h < 2 -> SousType.REPAS_SOIR
            else -> null
        }
    }

    // ---------------------------------------------------------------- TVA / paiement

    /** Toutes les lignes TVA (taux exigé avec `%`), dédoublonnées, dans l'ordre du texte. */
    private fun trouverTva(text: String): List<TvaLigne> {
        val out = mutableListOf<TvaLigne>()
        for (m in RE_TVA.findAll(text)) {
            val taux = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            val montant = m.groupValues[2].trim().takeIf { it.isNotEmpty() }
                ?.replace(',', '.')?.toDoubleOrNull()
            val ligne = TvaLigne(taux, montant)
            if (ligne !in out) out += ligne
        }
        return out
    }

    private fun trouverPaiement(text: String): Paiement? {
        val n = normaliser(text)
        return when {
            RE_CB.containsMatchIn(n) -> Paiement.CB
            RE_ESPECES.containsMatchIn(n) -> Paiement.ESPECES
            else -> null
        }
    }

    // ---------------------------------------------------------------- libellé

    private fun libelleType(categorie: Categorie, sousType: SousType?): String = when (categorie) {
        Categorie.STATION_SERVICE -> "Carburant"
        Categorie.PARKING -> "Parking"
        Categorie.PEAGE -> "Péage"
        Categorie.REPAS -> when (sousType) {
            SousType.REPAS_MIDI -> "Repas midi"
            SousType.REPAS_SOIR -> "Repas soir"
            null -> "Repas"
        }
        Categorie.TRANSPORT -> "Transport"
        Categorie.HEBERGEMENT -> "Hébergement"
        Categorie.FOURNITURES -> "Fournitures"
        Categorie.A_CLASSER -> "À classer"
    }
}
