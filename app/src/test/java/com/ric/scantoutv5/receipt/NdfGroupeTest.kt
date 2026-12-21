package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Verrouille la logique pure de la fiche NDF de groupe (carte NDF 10) : périmètre des captures
 * NDF d'un groupe et propositions de nommage en lot `AAAA-MM-JJ_LIEU` (jamais imposées).
 * JVM pure, aucun Android.
 */
class NdfGroupeTest {

    private val texteEsso =
        "ESSO LA CIOTAT\n13600 LA CIOTAT\n04/11/2026 12:32\nTOTAL TTC 8,58\nTVA 20% 1,40"

    private val fiche = TicketFiche(date = LocalDate.of(2026, 11, 4), ttc = 8.58)

    // ------------------------------------------------------------------ perimetre

    @Test
    fun perimetre_ficheFaitFoi_refusExclut_ordreConserve() {
        val pages = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg")
        val fiches = mapOf("a.jpg" to fiche)
        val textes = mapOf(
            "a.jpg" to "texte illisible",
            "b.jpg" to texteEsso,
            "c.jpg" to texteEsso,
            "d.jpg" to "BREF RIEN DU TOUT",
        )
        val perimetre = NdfGroupe.perimetre(pages, fiches, textes, refuses = setOf("b.jpg"))
        // a = fiche persistée (même sans texte), b = refus explicite (exclu), c = OCR ticket
        // sans fiche encore écrite, d = rien.
        assertEquals(listOf("a.jpg", "c.jpg"), perimetre)
    }

    @Test
    fun perimetre_pageAbsenteDesSources_estExclue() {
        assertEquals(emptyList<String>(), NdfGroupe.perimetre(listOf("x.jpg"), emptyMap(), emptyMap()))
    }

    @Test
    fun perimetre_groupeNdf_toutesLesCapturesSaufRefus() {
        val pages = listOf("a.jpg", "b.jpg", "c.jpg")
        val perimetre = NdfGroupe.perimetre(
            pages, emptyMap(), mapOf("a.jpg" to "BREF RIEN"), refuses = setOf("c.jpg"), groupeNdf = true,
        )
        assertEquals(listOf("a.jpg", "b.jpg"), perimetre)
    }

    // ---------------------------------------------------------------- rattrapage

    @Test
    fun aRattraper_sansFicheEtNonRefusee_ordreConserve() {
        val pages = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg")
        val fiches = mapOf("a.jpg" to fiche, "d.jpg" to fiche)
        val refuses = setOf("c.jpg")
        assertEquals(listOf("b.jpg"), NdfGroupe.aRattraper(pages, fiches, refuses))
    }

    @Test
    fun aRattraper_refusExcluEtFicheExistanteExclue() {
        val pages = listOf("refus.jpg", "fiche.jpg", "scan_1.jpg", "scan_2.jpg")
        val fiches = mapOf("fiche.jpg" to fiche)
        val refuses = setOf("refus.jpg")
        assertEquals(listOf("scan_1.jpg", "scan_2.jpg"), NdfGroupe.aRattraper(pages, fiches, refuses))
        // rien à faire ⇒ liste vide (idempotent : rien ne boucle)
        assertTrue(NdfGroupe.aRattraper(emptyList(), fiches, refuses).isEmpty())
    }

    @Test
    fun aRattraper_doublonsDuSousArbre_elimines() {
        val pages = listOf("x.jpg", "x.jpg", "y.jpg")
        assertEquals(listOf("x.jpg", "y.jpg"), NdfGroupe.aRattraper(pages, emptyMap(), emptySet()))
    }

    // ------------------------------------------------------------------ propositions

    @Test
    fun propositions_dejaAuFormat_neSontJamaisProposees() {
        val p = NdfGroupe.propositions(
            listOf(CaptureNdfGroupe("2026-11-04_ESSO.jpg", texteEsso)),
        )
        assertEquals(1, p.size)
        assertNull(p[0].nomPropose)
        assertTrue(p[0].raison != null)
    }

    @Test
    fun propositions_horsFormat_dateEtLieuDepuisOcr() {
        val p = NdfGroupe.propositions(listOf(CaptureNdfGroupe("IMG_0421.jpg", texteEsso)))
        assertEquals("2026-11-04_ESSO", p[0].nomPropose)
        assertTrue(p[0].aAppliquer)
    }

    @Test
    fun propositions_dateDeRepliQuandOcrSansDate() {
        val p = NdfGroupe.propositions(
            listOf(CaptureNdfGroupe("scan_1.jpg", "ESSO LA CIOTAT\nTOTAL TTC 8,58", LocalDate.of(2026, 12, 1))),
        )
        assertEquals("2026-12-01_ESSO", p[0].nomPropose)
    }

    @Test
    fun propositions_sansLieuOuSansDate_nonProposable() {
        val p = NdfGroupe.propositions(
            listOf(
                CaptureNdfGroupe("scan_1.jpg", "TICKET\n04/11/2026\nTOTAL 3,20"),
                CaptureNdfGroupe("scan_2.jpg", "ESSO LA CIOTAT\nTOTAL 3,20"),
            ),
        )
        assertNull(p[0].nomPropose)
        assertNull(p[1].nomPropose)
        assertTrue(p.all { it.raison != null })
    }

    @Test
    fun propositions_collisionDansLeLot_suffixe_2() {
        val p = NdfGroupe.propositions(
            listOf(
                CaptureNdfGroupe("IMG_1.jpg", texteEsso),
                CaptureNdfGroupe("IMG_2.jpg", texteEsso),
            ),
        )
        assertEquals("2026-11-04_ESSO", p[0].nomPropose)
        assertEquals("2026-11-04_ESSO_2", p[1].nomPropose)
    }

    @Test
    fun propositions_collisionAvecNomExistant_suffixe_2() {
        val p = NdfGroupe.propositions(
            listOf(CaptureNdfGroupe("IMG_1.jpg", texteEsso)),
            nomsPris = listOf("2026-11-04_ESSO.jpg"),
        )
        assertEquals("2026-11-04_ESSO_2", p[0].nomPropose)
    }

    @Test
    fun propositions_utilisentLaVilleDeLaFiche() {
        val p = NdfGroupe.propositions(
            listOf(CaptureNdfGroupe("IMG_1.jpg", texteEsso, ville = "La Ciotat")),
        )
        assertEquals("2026-11-04_LA-CIOTAT", p[0].nomPropose)
    }

    @Test
    fun nomLibre_sauteSuffixesDejaPris() {
        assertEquals("A", NdfGroupe.nomLibre("A", emptySet()))
        assertEquals("A_3", NdfGroupe.nomLibre("A", setOf("A", "A_2")))
        assertEquals("A", NdfGroupe.nomLibre("A.jpg", emptySet()))
    }
}
