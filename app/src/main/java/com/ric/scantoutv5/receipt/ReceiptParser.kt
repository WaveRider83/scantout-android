package com.ric.scantoutv5.receipt

import java.text.Normalizer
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
    private val RE_DATE = Regex("\\b(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{2,4})\\b")
    private val RE_HEURE = Regex("\\b([01]?\\d|2[0-3])[:hH]([0-5]\\d)\\b")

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

    // ------------------------------------------------- table des lieux compilée

    private val LIEUX_MATCH: List<Pair<Lieu, Regex>> = LieuxTable.entrees.map { lieu ->
        lieu to Regex("\\b" + Regex.escape(normaliser(lieu.motCle)) + "\\b")
    }

    // ---------------------------------------------------------------- API

    /** Parse un ticket. Ne rend jamais `null` : sans match, `categorie = A_CLASSER`. */
    fun parse(text: String): ReceiptRecord = parseInterne(text)

    /**
     * Lieu de la **bande d'en-tête**, restreint à [LieuxTable] (même fenêtre et même scoring que
     * [parse]) : nom normalisé quand la table en fournit un (« CHU Nîmes »), sinon le mot-clé de
     * la table (« ESSO ») — jamais la ligne OCR brute, trop longue et variable pour un nom de
     * fichier. `null` si aucun mot-clé connu n'apparaît dans l'en-tête.
     *
     * Utilisé par le nommage NDF (`NdfName`) ; ne modifie rien et ne relit pas le reste du ticket
     * (ni montants ni TVA).
     */
    fun lieuEntete(text: String): String? {
        val lignes = text.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        val cand = trouverLieu(lignes) ?: return null
        return cand.lieu.nom ?: cand.lieu.motCle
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
        val montants = classerMontants(lignes)
        val dateHeure = trouverDate(lignes)
        val tvas = trouverTva(text)
        val categorie = lieuCand?.lieu?.categorie ?: Categorie.A_CLASSER
        val sousType = if (categorie == Categorie.REPAS) slotRepas(dateHeure?.heure) else null
        val montant = montants.firstOrNull()?.valeur
        val lieu = lieuCand?.lieu

        return ReceiptRecord(
            lieu = lieu?.nom ?: lieuCand?.let { normaliserLibelle(it.ligne) },
            lieuBrut = lieuCand?.ligne.orEmpty(),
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
    fun normaliser(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .uppercase(Locale.FRENCH)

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

    private data class DateHeure(val date: LocalDate, val heure: LocalTime?)

    /**
     * Première date **valide** rencontrée, dans l'ordre du ticket. `LocalDate.of` rejette
     * 31/02 ou 45/13 ; l'heure est prise sur la même ligne quand elle s'y trouve.
     */
    private fun trouverDate(lignes: List<String>): DateHeure? {
        for (ligne in lignes) {
            for (m in RE_DATE.findAll(ligne)) {
                val jour = m.groupValues[1].toIntOrNull() ?: continue
                val mois = m.groupValues[2].toIntOrNull() ?: continue
                val anneeBrute = m.groupValues[3]
                val annee = (if (anneeBrute.length == 2) "20$anneeBrute" else anneeBrute).toIntOrNull() ?: continue
                val date = try {
                    LocalDate.of(annee, mois, jour)
                } catch (e: DateTimeException) {
                    continue
                }
                val h = RE_HEURE.find(ligne)
                val heure = h?.let {
                    runCatching { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull()
                }
                return DateHeure(date, heure)
            }
        }
        return null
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
