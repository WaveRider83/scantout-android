package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Détection et fusion des fiches NDF en double (carte NDF lot 4) — tests JVM purs. */
class NdfDoublonsTest {

    private fun fiche(
        date: LocalDate? = LocalDate.of(2026, 12, 8),
        heure: LocalTime? = null,
        lieu: String? = "McDo",
        ville: String? = "Nice",
        type: String? = "Repas",
        ttc: Double? = 12.4,
        carte: Boolean? = null,
        ref: String? = null,
        note: String? = null,
    ) = TicketFiche(date = date, heure = heure, lieu = lieu, ville = ville, type = type,
        ttc = ttc, carte = carte, refExterne = ref, noteAnomalie = note)

    @Test
    fun memeDateMemeMontantMemeLieu_estUnDoublon() {
        val fiches = mapOf(
            "a.jpg" to fiche(),
            "b.jpg" to fiche(lieu = "  mcdo "),
        )
        val groupes = NdfDoublons.doublons(fiches)
        assertEquals(1, groupes.size)
        assertEquals(RaisonDoublon.DATE_MONTANT_LIEU, groupes.single().raison)
        assertEquals(listOf("a.jpg", "b.jpg"), groupes.single().captures.map { it.first })
    }

    @Test
    fun accentsEtCasseIgnoresSurLeLieu() {
        val fiches = mapOf(
            "a.jpg" to fiche(lieu = "Café de la Gare"),
            "b.jpg" to fiche(lieu = "CAFE  DE LA GARE"),
        )
        assertEquals(1, NdfDoublons.doublons(fiches).size)
    }

    @Test
    fun memeReferenceWO_estUnDoublonMemeSiDatesEtMontantsDifferents() {
        val fiches = mapOf(
            "a.jpg" to fiche(date = LocalDate.of(2026, 12, 8), ttc = 10.0, ref = "WO-42"),
            "b.jpg" to fiche(date = LocalDate.of(2026, 12, 9), ttc = 20.0, lieu = "ESSO", ref = "wo-42"),
        )
        val groupes = NdfDoublons.doublons(fiches)
        assertEquals(1, groupes.size)
        assertEquals(RaisonDoublon.REFERENCE, groupes.single().raison)
        assertEquals(listOf("a.jpg", "b.jpg"), groupes.single().captures.map { it.first })
    }

    @Test
    fun pasDeFauxPositifs_montantOuDateDifferents() {
        val fiches = mapOf(
            "a.jpg" to fiche(ttc = 12.4),
            "b.jpg" to fiche(ttc = 12.5),
            "c.jpg" to fiche(date = LocalDate.of(2026, 12, 9), ttc = 12.4),
        )
        assertTrue(NdfDoublons.doublons(fiches).isEmpty())
    }

    @Test
    fun pasDeDoublonSansDateMontantOuLieu() {
        val fiches = mapOf(
            "a.jpg" to fiche(date = null),
            "b.jpg" to fiche(date = null),
            "c.jpg" to fiche(ttc = null),
            "d.jpg" to fiche(ttc = null),
            "e.jpg" to fiche(lieu = null, ville = null),
            "f.jpg" to fiche(lieu = null, ville = null),
        )
        assertTrue(NdfDoublons.doublons(fiches).isEmpty())
    }

    @Test
    fun arrondiAuxCentimes_eviteLesFauxPositifsFlottants() {
        val fiches = mapOf(
            "a.jpg" to fiche(ttc = 12.399999999),
            "b.jpg" to fiche(ttc = 12.40),
        )
        assertEquals(1, NdfDoublons.doublons(fiches).size)
    }

    @Test
    fun groupesQuiSeRecoupent_sontFusionnesEnUnSeul() {
        // A et B : même date/montant/lieu ; B et C : même réf WO → une seule composante A, B, C.
        val fiches = mapOf(
            "a.jpg" to fiche(ref = null),
            "b.jpg" to fiche(ref = "WO-7"),
            "c.jpg" to fiche(date = LocalDate.of(2026, 1, 2), ttc = 99.0, lieu = "ESSO", ref = "WO-7"),
        )
        val groupes = NdfDoublons.doublons(fiches)
        assertEquals(1, groupes.size)
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), groupes.single().captures.map { it.first })
    }

    @Test
    fun determiniSte_ordreTrieEtChaqueCaptureUneSeuleFois() {
        val fiches = mapOf(
            "z.jpg" to fiche(ttc = 5.0, ref = "R1"),
            "m.jpg" to fiche(ttc = 5.0, ref = "R1"),
            "a.jpg" to fiche(ttc = 5.0, ref = "R1"),
        )
        val groupes = NdfDoublons.doublons(fiches)
        assertEquals(1, groupes.size)
        assertEquals(listOf("a.jpg", "m.jpg", "z.jpg"), groupes.single().captures.map { it.first })
    }

    @Test
    fun fusionner_remplitLesVidesSansEcraserLeNonVideEtGardeStatutEtNotes() {
        val notes = listOf(TicketChamp("Projet", "Client A"))
        val gardee = TicketFiche(
            date = LocalDate.of(2026, 12, 8),
            lieu = "McDo",
            statut = StatutFiche.EN_COURS,
            champs = notes,
            ttc = null,
        )
        val autre = TicketFiche(
            date = LocalDate.of(2026, 1, 1), // jamais écrasé
            heure = LocalTime.of(12, 30),
            lieu = "AUTRE LIEU", // jamais écrasé
            ville = "Nice",
            type = "Repas",
            ttc = 12.4,
            carte = true,
            tvaParTaux = listOf(TicketsTva(20.0, 2.07)),
            refExterne = "WO-9",
            noteAnomalie = "ticket plié",
            statut = StatutFiche.DISPO,
            champs = listOf(TicketChamp("Autre", "note")),
        )
        val f = NdfDoublons.fusionner(gardee, listOf(autre))
        assertEquals(gardee.date, f.date)
        assertEquals("McDo", f.lieu)
        assertEquals(LocalTime.of(12, 30), f.heure)
        assertEquals("Nice", f.ville)
        assertEquals("Repas", f.type)
        assertEquals(12.4, f.ttc!!, 1e-9)
        assertEquals(true, f.carte)
        assertEquals(1, f.tvaParTaux.size)
        assertEquals("WO-9", f.refExterne)
        assertEquals("ticket plié", f.noteAnomalie)
        // Statut et notes dynamiques de la gardée sont conservés.
        assertEquals(StatutFiche.EN_COURS, f.statut)
        assertEquals(notes, f.champs)
    }

    @Test
    fun fusionner_sansAutres_rendLaGardeeTelleQuelle() {
        val g = fiche(ref = "X")
        assertEquals(g, NdfDoublons.fusionner(g, emptyList()))
    }

    @Test
    fun fusionner_remplitParPremiereValeurNonVideDesAutres() {
        val gardee = TicketFiche()
        val a = TicketFiche(ville = "Nice", ttc = 3.0)
        val b = TicketFiche(ville = "Paris", ttc = 9.0, refExterne = "R2")
        val f = NdfDoublons.fusionner(gardee, listOf(a, b))
        assertEquals("Nice", f.ville)
        assertEquals(3.0, f.ttc!!, 1e-9)
        assertEquals("R2", f.refExterne)
        assertNotNull(f.refExterne)
    }
}
