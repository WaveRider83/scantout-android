package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Verrouille la logique pure du récap NDF (carte NDF 9) : ordre chronologique, regroupement par
 * mois, totaux par mois et par taux de TVA. Aucun Android : JVM pure.
 */
class RecapNdfTest {

    private fun fiche(
        date: LocalDate?,
        heure: LocalTime? = null,
        ttc: Double? = null,
        tva: List<TicketsTva> = emptyList(),
        lieu: String? = null,
    ) = TicketFiche(date = date, heure = heure, ttc = ttc, tvaParTaux = tva, lieu = lieu)

    private fun entree(nom: String, f: TicketFiche) = RecapEntree(nom, f, emptyList())

    private val dec1 = entree("2026-12-01_A", fiche(LocalDate.of(2026, 12, 1), ttc = 10.0, tva = listOf(TicketsTva(10.0, 0.91)), lieu = "A"))
    private val dec3 = entree("2026-12-03_B", fiche(LocalDate.of(2026, 12, 3), LocalTime.of(14, 16), 8.58, listOf(TicketsTva(20.0, 1.43)), "B"))
    private val nov15 = entree("2026-11-15_C", fiche(LocalDate.of(2026, 11, 15), LocalTime.of(9, 0), 5.0, listOf(TicketsTva(5.5, 0.26)), "C"))
    private val sansDate = entree("scan_x_D", fiche(null, ttc = 3.0))

    @Test
    fun ordre_chronologique_et_sansDateEnDernier() {
        val tri = RecapNdf.trierChrono(listOf(dec3, sansDate, nov15, dec1))
        assertEquals(listOf("2026-11-15_C", "2026-12-01_A", "2026-12-03_B", "scan_x_D"), tri.map { it.nom })
    }

    @Test
    fun groupeParMois_moisRecentEnPremier_entreesCroissantes() {
        val groupes = RecapNdf.grouperParMois(listOf(dec3, sansDate, nov15, dec1))
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11), null), groupes.map { it.mois })
        assertEquals(listOf("2026-12-01_A", "2026-12-03_B"), groupes[0].entrees.map { it.nom })
        assertEquals(listOf("2026-11-15_C"), groupes[1].entrees.map { it.nom })
        assertEquals(listOf("scan_x_D"), groupes[2].entrees.map { it.nom })
    }

    @Test
    fun totaux_par_mois_et_par_taux() {
        val groupes = RecapNdf.grouperParMois(listOf(dec3, sansDate, nov15, dec1))
        val decembre = groupes.first { it.mois == YearMonth.of(2026, 12) }.totaux()
        assertEquals(2, decembre.nb)
        assertEquals(18.58, decembre.ttc, 1e-9)
        assertEquals(2.34, decembre.tva, 1e-9)
        assertEquals(1.43, decembre.tvaParTaux[20.0]!!, 1e-9)
        assertEquals(0.91, decembre.tvaParTaux[10.0]!!, 1e-9)

        val novembre = groupes.first { it.mois == YearMonth.of(2026, 11) }.totaux()
        assertEquals(5.0, novembre.ttc, 1e-9)
        assertEquals(0.26, novembre.tvaParTaux[5.5]!!, 1e-9)

        val sansDateTotaux = groupes.first { it.mois == null }.totaux()
        assertEquals(1, sansDateTotaux.nb)
        assertEquals(3.0, sansDateTotaux.ttc, 1e-9)
    }

    @Test
    fun totaux_globaux_et_tva_par_taux_tous_mois() {
        val toutes = listOf(dec3, sansDate, nov15, dec1)
        val t = RecapNdf.totaux(toutes)
        assertEquals(4, t.nb)
        assertEquals(26.58, t.ttc, 1e-9)
        val parTaux = RecapNdf.tvaParTaux(toutes)
        assertEquals(setOf(20.0, 10.0, 5.5), parTaux.keys)
        assertEquals(1.43, parTaux[20.0]!!, 1e-9)
        assertEquals(0.91, parTaux[10.0]!!, 1e-9)
        assertEquals(0.26, parTaux[5.5]!!, 1e-9)
    }

    @Test
    fun ficheSansMontant_comptee_mais_pas_sommee() {
        val t = RecapNdf.totaux(listOf(entree("a", fiche(LocalDate.of(2026, 12, 1))), dec1))
        assertEquals(2, t.nb)
        assertEquals(1, t.sansMontant)
        assertEquals(10.0, t.ttc, 1e-9)
    }

    @Test
    fun libelle_mois_francais_et_sansDate() {
        assertEquals("Novembre 2026", RecapNdf.libelleMois(YearMonth.of(2026, 11)))
        assertEquals("Décembre 2026", RecapNdf.libelleMois(YearMonth.of(2026, 12)))
        assertEquals("Sans date", RecapNdf.libelleMois(null))
    }

    @Test
    fun recap_vide() {
        assertTrue(RecapNdf.grouperParMois(emptyList()).isEmpty())
        val t = RecapNdf.totaux(emptyList())
        assertEquals(0, t.nb)
        assertEquals(0.0, t.ttc, 1e-9)
        assertNull(t.tvaParTaux[20.0])
    }
}
