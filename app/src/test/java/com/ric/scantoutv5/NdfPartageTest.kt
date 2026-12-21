package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.ReceiptParser
import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.ticketFromRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Verrouille la règle du gate OFF (décision Ric 21/12/2026) :
 * - OFF = silence **automatique** seulement (`surNouvelleCapture` / `analyseAutoAutorisee`) ;
 * - les actions explicites (partage HTML, bouton d'analyse, actualisation) ne sont plus gatées :
 *   un groupe NDF en mode OFF est bien retenu pour la vérification/renommage au partage.
 * JVM pure : aucune lecture Android.
 */
class NdfPartageTest {

    private fun groupe(id: String, pages: List<String>, parentId: String? = null, ndf: Boolean = false) =
        CaptureGroup(id = id, name = "G-$id", createdAt = 1L, pages = pages, parentId = parentId, ndf = ndf)

    @Test
    fun gateOff_neCoupeQueLAnalyseAutomatique() {
        assertFalse(NdfAuto.analyseAutoAutorisee(Settings.DOC_DETECT_OFF))
        assertTrue(NdfAuto.analyseAutoAutorisee(Settings.DOC_DETECT_OPENCV))
        assertTrue(NdfAuto.analyseAutoAutorisee(Settings.DOC_DETECT_MLKIT))
        // Groupe NDF = demande explicite d'analyse : OFF ne coupe plus (décision Ric 21/12/2026).
        assertTrue(NdfAuto.analyseAutoAutorisee(true, Settings.DOC_DETECT_OFF))
        assertFalse(NdfAuto.analyseAutoAutorisee(false, Settings.DOC_DETECT_OFF))
    }

    @Test
    fun partageHtml_offEtGroupeNdf_laSelectionRetientLesCaptures() {
        // Groupe « NDF » réel du S25 (ndf=true, 13 captures NDF_261210-….jpg) + un groupe non NDF.
        val groups = listOf(
            groupe("ca0a23cb", listOf("NDF_261210-1514.jpg", "NDF_261210-1520.jpg"), ndf = true),
            groupe("autre", listOf("photo.jpg")),
        )
        val noms = NdfAuto.nomsNdf(
            groups,
            listOf("NDF_261210-1514.jpg", "NDF_261210-1520.jpg", "photo.jpg", "inconnu.jpg"),
        )
        // Aucune condition de mode : la vérification du partage HTML passe toujours par ici.
        assertEquals(listOf("NDF_261210-1514.jpg", "NDF_261210-1520.jpg"), noms)
        // Captures sans fiche ni nom au format ⇒ toutes retenues par l'actualisation (pas de sortie muette).
        assertEquals(noms, NdfAuto.aActualiser(noms, emptyMap(), emptySet()))
    }

    @Test
    fun partageHtml_groupeNdfHerite_retenuAussi() {
        val groups = listOf(
            groupe("parent", emptyList(), ndf = true),
            groupe("enfant", listOf("scan_1.jpg"), parentId = "parent"),
        )
        assertEquals(listOf("scan_1.jpg"), NdfAuto.nomsNdf(groups, listOf("scan_1.jpg")))
    }

    @Test
    fun ticketParkingChu19novembre_donneNomEtFicheDatee() {
        // Ticket parking « CHU P7 » daté du 19/11/26 (retour Ric 21/12) : la date du ticket gagne
        // sur la date du fichier (10/12).
        val texte = listOf(
            "CHU P7",
            "ENTREE LE 19/11/26 A 08:43",
            "EQUIPEMENT: E2P7 N:2",
            "TICKET ID :57942",
        ).joinToString("\n")
        val fiche = ticketFromRecord(ReceiptParser.parse(texte))
        assertEquals(LocalDate.of(2026, 11, 19), fiche.date)
        assertEquals(
            "2026-11-19_CHU",
            NdfName.proposer(texte, LocalDate.of(2026, 12, 10), fiche.ville),
        )
        // Une fois la fiche créée et le nom posé, l'actualisation ne reprend plus la capture.
        val fiches = mapOf("2026-11-19_CHU.jpg" to fiche.copy(ville = "CHU"))
        assertTrue(NdfAuto.aActualiser(listOf("2026-11-19_CHU.jpg"), fiches, emptySet()).isEmpty())
    }

    @Test
    fun ticketEssonMalDate_realignementSurActionExplicite() {
        val texte = listOf(
            "STATION ESSO",
            "13600 LA CIOTAT",
            "Date d'expiration: 31/03/28",
            "08-12-2026 14:16:12",
        ).joinToString("\n")
        val fiche = ticketFromRecord(ReceiptParser.parse(texte)).copy(date = LocalDate.of(2028, 3, 31))
        val fiches = mapOf("2028-03-31_LA-CIOTAT.jpg" to fiche)
        val textes = mapOf("2028-03-31_LA-CIOTAT.jpg" to texte)
        val dates = mapOf<String, LocalDate?>("2028-03-31_LA-CIOTAT.jpg" to LocalDate.of(2026, 12, 21))
        // Nom déjà au format mais daté d'une mauvaise lecture : retenu par le réalignement explicite.
        assertEquals(
            listOf("2028-03-31_LA-CIOTAT.jpg"),
            NdfAuto.aRealigner(fiches.keys, fiches, textes, dates),
        )
        // Une fois au bon nom, plus rien à réaligner (idempotent).
        val corrigees = mapOf("2026-12-08_LA-CIOTAT.jpg" to fiche.copy(date = LocalDate.of(2026, 12, 8)))
        assertTrue(NdfAuto.aRealigner(corrigees.keys, corrigees, textes, dates).isEmpty())
    }
}
