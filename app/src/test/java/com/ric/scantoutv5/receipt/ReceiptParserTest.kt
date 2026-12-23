package com.ric.scantoutv5.receipt

import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Verrouille le parseur sur les 3 tickets réels du prototype validé (station-service,
 * 2 parkings) + les règles qui ont chacune corrigé un échec réel.
 *
 * Fixtures = textes OCR réels, versionnés dans `qa/ndf-fixtures/` (extraits du prototype, pas
 * retapés). Le parseur est du Kotlin pur : ces tests tournent en JVM, sans Android.
 */
class ReceiptParserTest {

    private fun fixture(nom: String): String {
        val candidats = listOf(
            File("../qa/ndf-fixtures/$nom"),
            File("qa/ndf-fixtures/$nom"),
        )
        val f = candidats.firstOrNull { it.exists() }
        // qa/ est hors git (tickets réels = données perso) : hors poste de Ric, ces tests sont ignorés.
        assumeTrue("fixture qa/ndf-fixtures/$nom absente (hors dépôt, données perso) — test ignoré", f != null)
        return f!!.readText()
    }

    // ------------------------------------------------------------ 3 tickets de référence

    @Test
    fun esso_LaCiotat() {
        val r = ReceiptParser.parse(fixture("esso.txt"))

        assertEquals("ESSO", r.lieu)
        assertEquals("STATION ESSO des FRERES LUMIERES", r.lieuBrut)
        assertEquals("La Ciotat", r.ville)          // déduite de « 13600 LA CIOTAT »
        assertEquals(Categorie.STATION_SERVICE, r.categorie)
        assertEquals("Carburant", r.type)
        assertNull(r.sousType)
        assertEquals(LocalDate.of(2026, 12, 3), r.date)
        assertEquals(YearMonth.of(2026, 12), r.mois)
        assertEquals(LocalTime.of(14, 16), r.heure)
        // Le piège du prototype : le prix d'article « 6,50 » ne doit pas gagner contre le total 8,58.
        assertEquals(8.58, r.montantTtc!!, 1e-9)
        assertEquals(listOf(8.58, 6.5), r.alternativesMontant)
        // « TVA type / 3 / 6.50 » n'a pas de signe « % » : aucun taux ne doit être produit.
        assertNull(r.tva)
        assertTrue(r.tvaParTaux.isEmpty())
        assertEquals(Paiement.CB, r.paiement)
        assertNull(r.referenceExterne)              // champ manuel, jamais parsé
        assertEquals(Confiance.HAUTE, r.confiance)
    }

    @Test
    fun chu_440() {
        val r = ReceiptParser.parse(fixture("chu_440.txt"))

        assertEquals("CHU", r.lieu)
        assertEquals("GROUPE CHU P4 P7", r.lieuBrut)
        assertEquals(Categorie.PARKING, r.categorie)
        assertEquals("Parking", r.type)
        assertNull(r.ville)                        // plus de table de villes : aucune déduction possible
        assertEquals(LocalDate.of(2026, 12, 4), r.date)
        assertEquals(YearMonth.of(2026, 12), r.mois)
        // Date d'entrée, pas la date de paiement.
        assertEquals(LocalTime.of(9, 33), r.heure)
        assertEquals(4.40, r.montantTtc!!, 1e-9)
        assertEquals(listOf(4.4, 3.67, 0.73), r.alternativesMontant)
        assertEquals(TvaLigne(20.0, 0.73), r.tva)
        assertEquals(Paiement.CB, r.paiement)
        assertEquals(Confiance.HAUTE, r.confiance)
    }

    @Test
    fun chu_1000() {
        val r = ReceiptParser.parse(fixture("chu_1000.txt"))

        assertEquals("CHU", r.lieu)
        assertEquals(Categorie.PARKING, r.categorie)
        assertEquals(LocalDate.of(2026, 12, 1), r.date)
        assertEquals(LocalTime.of(9, 25), r.heure)
        assertEquals(10.00, r.montantTtc!!, 1e-9)
        assertEquals(listOf(10.0, 8.33, 1.67), r.alternativesMontant)
        assertEquals(TvaLigne(20.0, 1.67), r.tva)
        assertEquals(Confiance.HAUTE, r.confiance)
    }

    // ------------------------------------------------------------ test négatif

    @Test
    fun ticketSansLieuConnu_sortAClasser() {
        val texte = fixture("inconnu.txt")
        val r = ReceiptParser.parse(texte)

        // Commerçant hors table : la catégorie reste A_CLASSER (règle 6, jamais devinée) et la
        // confiance A_VERIFIER, mais le champ Lieu n'est plus vide : libellé de repli de l'en-tête.
        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertEquals("À classer", r.type)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
        assertNotNull(r.lieu)
        assertTrue(r.lieuBrut.isNotBlank())
        assertTrue("lieu « ${r.lieu} » hors de la ligne d'en-tête « ${r.lieuBrut} »",
            r.lieuBrut.contains(r.lieu!!))
        // Les autres champs restent renseignés : seul le classement manque, rien n'est deviné.
        assertEquals(LocalDate.of(2026, 12, 3), r.date)
        assertNotNull(r.montantTtc)
    }

    @Test
    fun motCle_enSousChaineNeMatchePas() {
        // « PAULINE » contient « PAUL » : sans frontière de mot, ce ticket sortirait en REPAS.
        val texte = """
            BOULANGERIE PAULINE
            12 rue des Lilas
            PAIN 2,50
            TOTAL 2,50
            03/12/2026 12:30
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        // Aucun match table → A_CLASSER (jamais REPAS deviné), et lieu = libellé d'en-tête.
        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertEquals("À classer", r.type)
        assertNull(r.sousType)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
        assertEquals("BOULANGERIE", r.lieu)
        assertEquals("BOULANGERIE PAULINE", r.lieuBrut)
        // La date et l'heure de la ligne de date restent lues normalement.
        assertEquals(LocalDate.of(2026, 12, 3), r.date)
        assertEquals(LocalTime.of(12, 30), r.heure)
    }

    @Test
    fun motTotal_dUneLigneDeTotalNEstPasUneStationService() {
        // Le mot « TOTAL » figure sur quasiment tous les tickets : il ne doit pas suffire à
        // classer un ticket en STATION_SERVICE.
        val r = ReceiptParser.parse(fixture("inconnu.txt"))
        assertEquals(Categorie.A_CLASSER, r.categorie)
    }

    // ------------------------------------------------------------ TVA

    @Test
    fun tvaSansPourcent_neProduitPasDeTaux() {
        val texte = """
            STATION ESSO
            TICKET
            TVA type
            3
            6.50
            8.58
            MONTANT
            8.58
            03/12/2026 14:16
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertNull(r.tva)
        assertTrue(r.tvaParTaux.isEmpty())
    }

    @Test
    fun tvaAvecPourcent_produitTauxEtMontant() {
        val texte = """
            PARKING ALPHA
            Montant Transaction EUR 12,00
            (dont TVA 20% EUR 2,00)
            (dont TVA 5,5% EUR 0,55)
            04/12/2026 09:33
            MONTANT REEL 12,00
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(2, r.tvaParTaux.size)
        assertEquals(TvaLigne(20.0, 2.0), r.tvaParTaux[0])
        assertEquals(TvaLigne(5.5, 0.55), r.tvaParTaux[1])
        assertEquals(r.tvaParTaux[0], r.tva)
    }

    // ------------------------------------------------------------ repas

    @Test
    fun repas_midi() {
        val r = ReceiptParser.parse("MCDONALD'S\nTOTAL 9,90\n04/12/2026 12:30\n")
        assertEquals(Categorie.REPAS, r.categorie)
        assertEquals(SousType.REPAS_MIDI, r.sousType)
        assertEquals("Repas midi", r.type)
    }

    @Test
    fun repas_soir() {
        val r = ReceiptParser.parse("MCDONALD'S\nTOTAL 9,90\n04/12/2026 20:15\n")
        assertEquals(SousType.REPAS_SOIR, r.sousType)
        assertEquals("Repas soir", r.type)
    }

    @Test
    fun repas_horsCreneau_pasDeSousType() {
        val r = ReceiptParser.parse("MCDONALD'S\nTOTAL 9,90\n04/12/2026 16:40\n")
        assertEquals(Categorie.REPAS, r.categorie)
        assertNull(r.sousType)
        assertEquals("Repas", r.type)
    }

    @Test
    fun sousTypeJamaisHorsRepas() {
        // Un parking à 12:30 ne doit pas produire de créneau repas.
        val r = ReceiptParser.parse(fixture("chu_440.txt"))
        assertNull(r.sousType)
    }

    // ------------------------------------------------------------ date

    @Test
    fun dateInvalide_ignoree_etPremiereValideRetenue() {
        val texte = """
            STATION SHELL
            Date edition 31/02/2026 10:00
            TICKET 7,10
            04/12/26 18:05
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(LocalDate.of(2026, 12, 4), r.date)
        assertEquals(LocalTime.of(18, 5), r.heure)
    }

    @Test
    fun anneeDeuxChiffres_devient20xx() {
        val r = ReceiptParser.parse("STATION SHELL\nTOTAL 7,10\n04/12/26 09:05\n")
        assertEquals(LocalDate.of(2026, 12, 4), r.date)
    }

    // ----------------------------------------- heure hors de la ligne de date (fiche NDF)

    @Test
    fun heure_surLigneHeure_separeeDeLaDate() {
        val texte = """
            BOULANGERIE MARTIN
            03/12/2026
            HEURE 12:34
            TOTAL 4,50
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(LocalDate.of(2026, 12, 3), r.date)
        assertEquals(LocalTime.of(12, 34), r.heure)
    }

    @Test
    fun heure_seule_surSaPropreLigne() {
        // Ligne qui n'est que l'heure, ponctuation de bord tolérée.
        assertEquals(
            LocalTime.of(12, 34),
            ReceiptParser.parse("BOULANGERIE MARTIN\n03/12/2026\n(12:34)\nTOTAL 4,50\n").heure,
        )
        // Horaire complet avec secondes : les secondes sont jetées.
        assertEquals(
            LocalTime.of(8, 28),
            ReceiptParser.parse("PARKING DU PORT\n03/12/2026\n08:28:13\nTOTAL 4,50\n").heure,
        )
    }

    @Test
    fun heure_precedeeDeA_et_creneauSoir() {
        val texte = """
            MCDONALD'S
            03/12/2026
            à 19:45
            TOTAL 9,90
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(LocalTime.of(19, 45), r.heure)
        assertEquals(SousType.REPAS_SOIR, r.sousType)
        assertEquals("Repas soir", r.type)
    }

    @Test
    fun heure_ligneHeure_gagneSurUnJetonIsolePlusHaut() {
        val texte = """
            MCDONALD'S
            ENTREE 08:00
            03/12/2026
            HEURE 12:34
            TOTAL 9,90
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(LocalTime.of(12, 34), r.heure)   // « HEURE » bat le jeton isolé
        assertEquals(SousType.REPAS_MIDI, r.sousType)
    }

    @Test
    fun heure_ligneDeDateRestePrioritaire() {
        // Heure déjà portée par la ligne de date : rien ne change, même avec un autre jeton ailleurs.
        val texte = """
            STATION ESSO
            HEURE 08:00
            03/12/2026 14:16
            TOTAL 8,58
        """.trimIndent()

        assertEquals(LocalTime.of(14, 16), ReceiptParser.parse(texte).heure)
    }

    @Test
    fun heure_gardeFous_montant_telephone_tva_expiration() {
        val texte = """
            TICKET
            03/12/2026
            12,34
            TOTAL 12,34
            TEL 04 78 12:34
            TVA 20% 2,06
            MONTANT 12,34
            Date d'expiration
            31/12/2026 23:59
            CARTE VALIDITE 12/28 11:11
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(LocalDate.of(2026, 12, 3), r.date)
        assertNull(r.heure)
    }

    // -------------------------------------------- lieu inconnu : repli libellé d'en-tête

    @Test
    fun lieuInconnu_repliEnTete_sansDevinerLaCategorie() {
        val texte = """
            TICKET
            LE BISTROT DU PORT
            14 quai des Chartrons
            TOTAL 12,00
            03/12/2026 20:10
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        // Commerçant hors table : catégorie A_CLASSER, type « À classer », confiance A_VERIFIER.
        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertEquals("À classer", r.type)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
        // Libellé = premier token significatif de l'en-tête (« TICKET » générique et « LE » écartés).
        assertEquals("BISTROT", r.lieu)
        assertEquals("LE BISTROT DU PORT", r.lieuBrut)
    }

    @Test
    fun lieuInconnu_enTeteSansLibelleResteNull() {
        val r = ReceiptParser.parse("TICKET\nTOTAL 12,00\n03/12/2026 20:10\n")

        assertNull(r.lieu)
        assertEquals("", r.lieuBrut)
        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
    }

    @Test
    fun ficheEtNomNdf_consommentLeLieuEtLHeureDeRepli() {
        val texte = """
            LE BISTROT DU PORT
            03/12/2026
            HEURE 20:10
            TOTAL 12,00
        """.trimIndent()

        val r = ReceiptParser.parse(texte)
        val fiche = ticketFromRecord(r)

        // La fiche NDF reçoit le lieu de repli et l'heure, sans catégorie inventée.
        assertEquals("BISTROT", fiche.lieu)
        assertEquals(LocalTime.of(20, 10), fiche.heure)
        assertEquals(LocalDate.of(2026, 12, 3), fiche.date)
        assertEquals("À classer", fiche.type)
        // Le nommage NDF garde le format AAAA-MM-JJ_LIEU avec ce même lieu (proposition et nom auto).
        val jour = LocalDate.of(2026, 12, 23)
        assertEquals("2026-12-03_BISTROT", NdfName.proposer(texte, aujourdhui = jour))
        assertEquals("2026-12-03_BISTROT", NdfName.nomAuto(texte, aujourdhui = jour))
    }

    // ------------------------------------------------------------ filtre de période (dur)

    @Test
    fun periode_horsMois_rejetteSansCorriger() {
        val texte = fixture("chu_1000.txt") // 01/12/2026
        assertNull(ReceiptParser.parse(texte, YearMonth.of(2026, 11)))
        assertNotNull(ReceiptParser.parse(texte, YearMonth.of(2026, 12)))
    }

    // ------------------------------------------------------------ montant

    @Test
    fun montantJamaisLePlusGrandNombre() {
        // Un ticket avec un montant de pénalité plus élevé que le total payé.
        val texte = """
            PARKING ALPHA
            Park de stationnement
            Forfait depassement 25,00
            Montant Transaction EUR 4,40
            MONTANT REEL 4,40
            DEBIT
            04/12/2026 09:33
        """.trimIndent()

        val r = ReceiptParser.parse(texte)

        assertEquals(4.40, r.montantTtc!!, 1e-9)
    }

    @Test
    fun montant_rejetteHorsBornes() {
        val r = ReceiptParser.parse("STATION ESSO\nTOTAL 0,00\n9999,00\n03/12/2026 14:16\n")
        // 0,00 est rejeté (≤ 0) et 9999,00 aussi (> 5000) : aucun montant retenu.
        assertNull(r.montantTtc)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
    }

    // ------------------------------------------------------------ pureté Kotlin

    @Test
    fun parseur_sansDependanceAndroid() {
        val dossiers = listOf(
            File("src/main/java/com/ric/scantoutv5/receipt"),
            File("app/src/main/java/com/ric/scantoutv5/receipt"),
        )
        val dir = dossiers.firstOrNull { it.isDirectory } ?: throw AssertionError("package receipt introuvable")
        // Les écrans Compose sont les seules pièces Android du package : elles ne sont pas du parsing.
        // Tout le reste (modèles, parseur, lieux, pré-remplissage OCR) doit rester du Kotlin pur.
        val ecransAndroid = setOf("TicketFicheScreen.kt", "RecapNdfScreen.kt", "FicheGroupeNdfScreen.kt")
        val sources = dir.listFiles { f -> f.name.endsWith(".kt") && f.name !in ecransAndroid }.orEmpty()
        assertTrue("aucune source trouvée dans $dir", sources.isNotEmpty())
        sources.forEach { f ->
            val texte = f.readText()
            assertTrue("${f.name} importe android.*", !texte.contains("import android."))
            assertTrue("${f.name} importe androidx.*", !texte.contains("import androidx."))
        }
    }
}
