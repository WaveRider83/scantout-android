package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.TicketFiche
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * Verrouille la sélection de l'actualisation intelligente NDF (décision Ric 21/12/2026) :
 * - capture sans fiche non refusée ⇒ actualisée (OCR, fiche, renommage auto) ;
 * - capture avec fiche dont le nom est encore automatique et hors format ⇒ renommée ;
 * - nom choisi à la main ⇒ jamais renommé ; refusée ⇒ jamais reprise ;
 * - capture déjà au format NDF ⇒ rien (idempotent).
 */
class NdfActualisationTest {

    private val fiche = TicketFiche(date = LocalDate.of(2026, 12, 18), ville = "CHU")

    @Test
    fun sansFicheNonRefusee_estRetenue() {
        val pages = listOf("scan_1.jpg", "scan_2.jpg", "refus.jpg")
        val fiches = mapOf("scan_2.jpg" to fiche)
        // scan_1 : sans fiche ; scan_2 : fiche mais nom auto hors format ; refus.jpg : refusée.
        assertEquals(
            listOf("scan_1.jpg", "scan_2.jpg"),
            NdfAuto.aActualiser(pages, fiches, refuses = setOf("refus.jpg")),
        )
    }

    @Test
    fun ficheAvecNomAutoHorsFormat_estRetenuePourRenommage() {
        val pages = listOf("scan_1766000000.jpg", "IMG_0421.jpg", "ndf-decembre_261221-1834.jpg")
        val fiches = pages.associateWith { fiche }
        assertEquals(pages, NdfAuto.aActualiser(pages, fiches, emptySet()))
    }

    @Test
    fun nomManuelJamaisRenomme_etNomDejaAuFormatIgnore() {
        val pages = listOf("Facture EDF.jpg", "2026-12-18_CHU.jpg", "scan_1.jpg", "scan_2.jpg")
        val fiches = mapOf(
            "Facture EDF.jpg" to fiche,
            "2026-12-18_CHU.jpg" to fiche,
            "scan_1.jpg" to fiche,
            "scan_2.jpg" to fiche,
        )
        // Facture EDF = nom manuel hors format ; 2026-12-18_CHU = déjà au format ;
        // scan_2 = refusée. Seule scan_1 (nom auto hors format) est retenue.
        assertEquals(
            listOf("scan_1.jpg"),
            NdfAuto.aActualiser(pages, fiches, refuses = setOf("scan_2.jpg")),
        )
    }

    @Test
    fun doublonsDuSousArbre_eliminesEtRienAfaireIdempotent() {
        val pages = listOf("scan_1.jpg", "scan_1.jpg", "2026-12-18_CHU.jpg")
        val fiches = mapOf("2026-12-18_CHU.jpg" to fiche)
        assertEquals(listOf("scan_1.jpg"), NdfAuto.aActualiser(pages, fiches, emptySet()))
        // Une fois tout actualisé (fiche + nom au format), la sélection est vide : rien ne boucle.
        assertEquals(
            emptyList<String>(),
            NdfAuto.aActualiser(listOf("2026-12-18_CHU.jpg"), mapOf("2026-12-18_CHU.jpg" to fiche), emptySet()),
        )
    }

    /**
     * Cas réel S22 « Nimes CHU P7 » : classifieur négatif, date du ticket 18/12/26 et lieu CHU,
     * fiche datée du 18/12/2026 et nom `2026-12-18_CHU` — le nom auto hors format est donc bien
     * retenu par l'actualisation (avec fiche, nom auto), puis renommé vers ce nom.
     */
    @Test
    fun parkingNimesChu_ficheDateeEtNomAutoRetenuPourRenommage() {
        val texte = listOf(
            "Nimes CHU P7",
            "ENTREE LE 18/12/26 A 08:43",
            "EQUIPEMENT: E2P7 N:2",
            "TICKET ID :57942",
        ).joinToString("\n")
        val ficheParking = TicketFiche(date = LocalDate.of(2026, 12, 18), lieu = "Nimes CHU P7")
        assertEquals(
            "2026-12-18_CHU",
            NdfName.proposer(texte, LocalDate.of(2026, 12, 21), ficheParking.ville),
        )
        val pages = listOf("scan_1766000000.jpg")
        assertEquals(
            pages,
            NdfAuto.aActualiser(pages, mapOf("scan_1766000000.jpg" to ficheParking), emptySet()),
        )
    }
}
