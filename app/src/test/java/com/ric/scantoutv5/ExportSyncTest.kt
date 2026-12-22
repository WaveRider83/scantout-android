package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Icône d'état de synchronisation d'un groupe (fiche groupe) : empreinte du contenu exportable,
 * décision d'état, et persistance des traces. Tout est pur, donc vérifiable sans appareil.
 */
class ExportSyncTest {

    private val a = CaptureMeta("a.jpg", 100, 1_700_000_000_000)
    private val b = CaptureMeta("b.jpg", 200, 1_700_000_001_000)

    // ---- empreinte ----

    @Test
    fun l_empreinte_ne_depend_pas_de_l_ordre_des_captures() {
        assertEquals(
            ExportSync.fingerprint("G", "notes", listOf(a, b)),
            ExportSync.fingerprint("G", "notes", listOf(b, a)),
        )
    }

    @Test
    fun un_fichier_remplace_change_l_empreinte() {
        val avant = ExportSync.fingerprint("G", "", listOf(a))
        // Même nom, même taille : seule la date de modification trahit le remplacement.
        val apres = ExportSync.fingerprint("G", "", listOf(a.copy(modifiedMs = a.modifiedMs + 1)))
        assertNotEquals(avant, apres)
        // Idem si la taille change.
        assertNotEquals(avant, ExportSync.fingerprint("G", "", listOf(a.copy(size = 101))))
    }

    @Test
    fun renommer_le_groupe_ou_changer_les_notes_change_l_empreinte() {
        val base = ExportSync.fingerprint("G", "notes", listOf(a))
        assertNotEquals(base, ExportSync.fingerprint("G2", "notes", listOf(a)))
        assertNotEquals(base, ExportSync.fingerprint("G", "autres notes", listOf(a)))
        // Espaces de bord ignorés : le nom est nettoyé avant export, l'empreinte suit.
        assertEquals(base, ExportSync.fingerprint(" G ", "notes ", listOf(a)))
    }

    @Test
    fun une_capture_ajoutee_change_l_empreinte() {
        assertNotEquals(
            ExportSync.fingerprint("G", "", listOf(a)),
            ExportSync.fingerprint("G", "", listOf(a, b)),
        )
    }

    @Test
    fun le_rapport_wofr_rattache_change_l_empreinte() {
        val sans = ExportSync.fingerprint("G", "", listOf(a))
        val avec = ExportSync.fingerprint("G", "", listOf(a), "WOFR-00012345")
        assertNotEquals(sans, avec)
        // Changer de rapport WOFR change aussi ce qui sera écrit dans le dossier.
        assertNotEquals(avec, ExportSync.fingerprint("G", "", listOf(a), "WOFR-00012346"))
        // Casse et espaces ignorés (même n° WO = même PDF).
        assertEquals(avec, ExportSync.fingerprint("G", "", listOf(a), " wofr-00012345 "))
    }

    @Test
    fun sans_rapport_wofr_l_empreinte_reste_celle_d_avant() {
        // Rétrocompatible : null, vide ou blanc n'ajoutent aucune ligne → pas de « Modifié » en
        // masse au déploiement pour les groupes sans rapport.
        val base = ExportSync.fingerprint("G", "notes", listOf(a, b))
        assertEquals(base, ExportSync.fingerprint("G", "notes", listOf(a, b), null))
        assertEquals(base, ExportSync.fingerprint("G", "notes", listOf(a, b), ""))
        assertEquals(base, ExportSync.fingerprint("G", "notes", listOf(a, b), "   "))
    }

    // ---- état ----

    @Test
    fun l_etat_suit_la_priorite_en_cours_echec_puis_empreinte() {
        val trace = SyncTrace(1_000L, "fp1")
        assertEquals(SyncState.EN_COURS, ExportSync.stateFor(true, true, trace, "fp1"))
        assertEquals(SyncState.ECHEC, ExportSync.stateFor(false, true, trace, "fp1"))
        assertEquals(SyncState.JAMAIS, ExportSync.stateFor(false, false, null, "fp1"))
        assertEquals(SyncState.A_JOUR, ExportSync.stateFor(false, false, trace, "fp1"))
        assertEquals(SyncState.MODIFIE, ExportSync.stateFor(false, false, trace, "fp2"))
        // Empreinte indisponible (lecture en cours) : on ne prétend pas « à jour ».
        assertEquals(SyncState.MODIFIE, ExportSync.stateFor(false, false, trace, null))
    }

    @Test
    fun le_libelle_dit_l_etat_et_la_date() {
        assertTrue(ExportSync.label(SyncState.A_JOUR, null, "18/12 15:20").contains("18/12 15:20"))
        assertTrue(ExportSync.label(SyncState.MODIFIE).contains("Modifié"))
        assertEquals("Ce groupe n'a jamais été synchronisé", ExportSync.label(SyncState.JAMAIS))
    }

    // ---- persistance ----

    @Test
    fun les_traces_font_un_aller_retour_stable() {
        val map = mapOf(
            "g1" to SyncTrace(1_700_000_000_000, "abc"),
            "g2" to SyncTrace(1_700_000_111_000, "def"),
        )
        val json = ExportSync.render(map)
        assertEquals(map, ExportSync.parse(json))
        // Rendu stable : deux écritures du même état donnent le même octet.
        assertEquals(json, ExportSync.render(ExportSync.parse(json)))
    }

    @Test
    fun un_fichier_de_traces_illisible_ne_leve_pas() {
        assertEquals(emptyMap<String, SyncTrace>(), ExportSync.parse(""))
        assertEquals(emptyMap<String, SyncTrace>(), ExportSync.parse("{cassé"))
        assertTrue(ExportSync.parse("""{"g1":{"ts":0,"fp":"x"}}""").isEmpty())
        assertTrue(ExportSync.parse("""{"g1":{"ts":10,"fp":""}}""").isEmpty())
        // Une entrée valide survit à côté d'une entrée illisible.
        val mixed = ExportSync.parse("""{"g1":{"ts":10,"fp":"ok"},"g2":{"ts":0}}""")
        assertEquals(setOf("g1"), mixed.keys)
    }
}
