package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * [NdfToggle] — bouton caméra 3 états du chemin NDF post-capture.
 * Logique pure (aucun Android) : cycle, valeurs invalides, politique effective, et surtout
 * l'invariant « on persiste le choix utilisateur, jamais l'état détecté ».
 */
class NdfToggleTest {

    // ---------------------------------------------------------------- valeurs

    @Test
    fun default_est_auto_et_ne_change_pas_le_comportement_ndf4() {
        assertEquals(NdfToggle.AUTO, NdfToggle.DEFAULT)
        assertEquals(PolitiqueNdf.CLASSIFIEUR, NdfToggle.politique(NdfToggle.DEFAULT))
    }

    @Test
    fun les_trois_etats_sont_stables() {
        assertEquals(NdfToggle.OFF, NdfToggle.normaliser(NdfToggle.OFF))
        assertEquals(NdfToggle.ON, NdfToggle.normaliser(NdfToggle.ON))
        assertEquals(NdfToggle.AUTO, NdfToggle.normaliser(NdfToggle.AUTO))
    }

    @Test
    fun valeur_invalide_retombe_sur_le_defaut() {
        assertEquals(NdfToggle.DEFAULT, NdfToggle.normaliser(-1))
        assertEquals(NdfToggle.DEFAULT, NdfToggle.normaliser(3))
        assertEquals(NdfToggle.DEFAULT, NdfToggle.normaliser(99))
    }

    // ---------------------------------------------------------------- cycle

    @Test
    fun cycle_off_vers_on_vers_auto() {
        assertEquals(NdfToggle.ON, NdfToggle.suivant(NdfToggle.OFF))
        assertEquals(NdfToggle.AUTO, NdfToggle.suivant(NdfToggle.ON))
    }

    @Test
    fun en_auto_un_tap_ramene_a_on_jamais_a_off() {
        assertEquals(NdfToggle.ON, NdfToggle.suivant(NdfToggle.AUTO))
        assertNotEquals(NdfToggle.OFF, NdfToggle.suivant(NdfToggle.AUTO))
    }

    @Test
    fun le_cycle_ne_sort_jamais_des_trois_etats() {
        var mode = NdfToggle.OFF
        val vus = mutableListOf(mode)
        repeat(20) {
            mode = NdfToggle.suivant(mode)
            vus.add(mode)
        }
        val legal = setOf(NdfToggle.OFF, NdfToggle.ON, NdfToggle.AUTO)
        assertEquals(emptySet<Int>(), vus.toSet() - legal)
        // Séquence observée : OFF, ON, AUTO, ON, AUTO, … (2 états après l'initial)
    }

    @Test
    fun off_reste_atteignable_malgre_le_cycle_litteral() {
        // Le cycle imposé (OFF → ON → AUTO → ON) n'a aucune transition vers OFF : l'appui long
        // est l'unique échappatoire, sinon OFF serait un état mort dès le premier tap.
        assertEquals(NdfToggle.OFF, NdfToggle.appuiLong())
        for (mode in intArrayOf(NdfToggle.OFF, NdfToggle.ON, NdfToggle.AUTO)) {
            assertEquals(PolitiqueNdf.AUCUNE, NdfToggle.politique(NdfToggle.appuiLong()))
            // …et le tap, lui, ne ramène jamais à OFF depuis ON ou AUTO.
            assertNotEquals(NdfToggle.politique(NdfToggle.suivant(mode)), PolitiqueNdf.AUCUNE)
        }
    }

    // ---------------------------------------------------------------- politique

    @Test
    fun politique_par_etat() {
        assertEquals(PolitiqueNdf.AUCUNE, NdfToggle.politique(NdfToggle.OFF))
        assertEquals(PolitiqueNdf.FORCEE, NdfToggle.politique(NdfToggle.ON))
        assertEquals(PolitiqueNdf.CLASSIFIEUR, NdfToggle.politique(NdfToggle.AUTO))
    }

    @Test
    fun politique_dune_valeur_invalide_est_la_politique_par_defaut() {
        assertEquals(PolitiqueNdf.CLASSIFIEUR, NdfToggle.politique(7))
    }

    // ------------------------------------------- invariant de persistance

    @Test
    fun la_persistance_ignore_totalement_la_detection() {
        for (mode in intArrayOf(NdfToggle.OFF, NdfToggle.ON, NdfToggle.AUTO)) {
            assertEquals(mode, NdfToggle.valeurAPersister(mode, ticketDetecte = true))
            assertEquals(mode, NdfToggle.valeurAPersister(mode, ticketDetecte = false))
            // Aucune détection ne peut promouvoir OFF ni AUTO en ON ni dégrader ON.
            assertEquals(
                NdfToggle.valeurAPersister(mode, true),
                NdfToggle.valeurAPersister(mode, false)
            )
        }
    }

    @Test
    fun un_choix_utilisateur_invalide_se_persiste_normalise() {
        assertEquals(NdfToggle.DEFAULT, NdfToggle.valeurAPersister(-42, ticketDetecte = true))
    }

    // ---------------------------------------------------------------- textes

    @Test
    fun libelles_et_descriptions_couvrent_les_trois_etats_et_sont_distincts() {
        val libelles = intArrayOf(NdfToggle.OFF, NdfToggle.ON, NdfToggle.AUTO).map { NdfToggle.libelle(it) }
        val descriptions = intArrayOf(NdfToggle.OFF, NdfToggle.ON, NdfToggle.AUTO).map { NdfToggle.description(it) }
        assertEquals(3, libelles.toSet().size)
        assertEquals(3, descriptions.toSet().size)
        libelles.zip(descriptions).forEach { (l, d) ->
            assertEquals(true, l.startsWith("NDF : "))
            assertEquals(true, d.contains("tap :"))
        }
    }
}
