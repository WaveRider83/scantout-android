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
 * Verrouille le parseur sur les 3 tickets réels du prototype validé (Esso La Ciotat,
 * 2 parkings CHU Nîmes) + les règles qui ont chacune corrigé un échec réel.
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

        assertEquals("La Ciotat", r.lieu)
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

        assertEquals("CHU Nîmes", r.lieu)
        assertEquals("NIMES CHU P4 P7", r.lieuBrut)
        assertEquals(Categorie.PARKING, r.categorie)
        assertEquals("Parking", r.type)
        assertEquals("Nîmes", r.ville)              // certaine via la table (aucun code postal sur ces tickets)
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

        assertEquals("CHU Nîmes", r.lieu)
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
        val r = ReceiptParser.parse(fixture("inconnu.txt"))

        assertNull(r.lieu)
        assertEquals("", r.lieuBrut)
        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertEquals("À classer", r.type)
        assertEquals(Confiance.A_VERIFIER, r.confiance)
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

        assertEquals(Categorie.A_CLASSER, r.categorie)
        assertNull(r.lieu)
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
            CHU NIMES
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
            CHU NIMES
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
        val ecransAndroid = setOf("ReceiptScreen.kt", "TicketFicheScreen.kt", "RecapNdfScreen.kt", "FicheGroupeNdfScreen.kt")
        val sources = dir.listFiles { f -> f.name.endsWith(".kt") && f.name !in ecransAndroid }.orEmpty()
        assertTrue("aucune source trouvée dans $dir", sources.isNotEmpty())
        sources.forEach { f ->
            val texte = f.readText()
            assertTrue("${f.name} importe android.*", !texte.contains("import android."))
            assertTrue("${f.name} importe androidx.*", !texte.contains("import androidx."))
        }
    }
}
