package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/**
 * Bibliothèque des rapports d'intervention WOFR : persistance JSON et liaison par date.
 * Données synthétiques : aucun contenu client réel dans le dépôt public.
 */
class WoStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val r1 = WoRapport("WOFR-00012345", "2026-12-18", "WOFR-00012345_2026-12-18.pdf", "123456")
    private val r2 = WoRapport("WOFR-00012346", "2026-12-19", "WOFR-00012346_2026-12-19.pdf", "123457")

    @Test
    fun ecriture_et_relecture_json() {
        val f = tmp.newFile("wo_reports.json")
        WoStore.writeFile(f, listOf(r1, r2))
        val relus = WoStore.readFile(f)
        assertEquals(listOf(r1, r2), relus)

        val vide = tmp.newFile("vide.json")
        assertTrue(WoStore.readFile(vide).isEmpty())
        assertTrue(WoStore.readFile(tmp.root.resolve("absent.json")).isEmpty())
    }

    @Test
    fun rapport_sans_date_ni_rapport_relu_tel_quel() {
        val f = tmp.newFile("wo_reports.json")
        val sans = WoRapport("WOFR-00012345")
        WoStore.writeFile(f, listOf(sans))
        assertEquals(listOf(sans), WoStore.readFile(f))
    }

    @Test
    fun json_corrompu_renvoie_vide_sans_lever() {
        val f = tmp.newFile("wo_reports.json")
        f.writeText("{pas du json")
        assertTrue(WoStore.readFile(f).isEmpty())
    }

    @Test
    fun du_jour_ne_retient_que_la_date_demandee() {
        val tous = listOf(r1, r2)
        assertEquals(listOf(r1), WoStore.duJour(tous, LocalDate.of(2026, 12, 18)))
        assertTrue(WoStore.duJour(tous, LocalDate.of(2026, 12, 20)).isEmpty())
        assertTrue(WoStore.duJour(tous, null).isEmpty())
    }

    @Test
    fun ref_unique_seulement_si_un_seul_rapport_ce_jour() {
        val seul = listOf(r1)
        assertEquals("WOFR-00012345", WoStore.refUnique(seul, LocalDate.of(2026, 12, 18)))
        assertNull(WoStore.refUnique(seul, LocalDate.of(2026, 12, 19)))
        assertNull(WoStore.refUnique(seul, null))

        val deuxMemeJour = listOf(r1, r1.copy(wo = "WOFR-00012347", rapport = "123458"))
        assertNull(WoStore.refUnique(deuxMemeJour, LocalDate.of(2026, 12, 18)))
    }

    @Test
    fun candidats_du_jour_tries_par_numero_wo() {
        val r3 = r1.copy(wo = "WOFR-00012347", rapport = "123458", pdf = "WOFR-00012347_2026-12-18.pdf")
        val deux = listOf(r3, r1, r2)
        val candidats = WoStore.candidats(deux, LocalDate.of(2026, 12, 18))
        assertEquals(listOf("WOFR-00012345", "WOFR-00012347"), candidats.map { it.wo })
        assertNull(WoStore.refUnique(deux, LocalDate.of(2026, 12, 18)))
        assertTrue(WoStore.candidats(deux, LocalDate.of(2026, 12, 20)).isEmpty())
        assertTrue(WoStore.candidats(deux, null).isEmpty())
    }

    @Test
    fun fiches_a_clotter_compte_les_fiches_sans_ref_avec_plusieurs_wo() {
        val r3 = r1.copy(wo = "WOFR-00012347", rapport = "123458", pdf = "WOFR-00012347_2026-12-18.pdf")
        val rapports = listOf(r1, r3, r2)
        val fiches = mapOf(
            "a.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 18)),
            "b.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 18), refExterne = "WOFR-00012345"),
            "c.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 19)),
        )
        assertEquals(1, WoStore.fichesAClotter(fiches, rapports) { _, f -> f.date })
    }
}
