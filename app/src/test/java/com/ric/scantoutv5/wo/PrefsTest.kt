package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le renommage des préférences ne doit rien perdre : les réglages déjà sur le téléphone sont
 * repris tels quels au premier lancement de la version renommée.
 */
class PrefsTest {

    @Test
    fun `les reglages de l'ancien fichier sont repris`() {
        val ancien = mapOf<String, Any?>("import_default_table_id" to "t_aaaa1111", "technician" to "prenom nom")
        val repris = Prefs.reprendre(ancien, emptyMap<String, Any?>())
        assertEquals("t_aaaa1111", repris["import_default_table_id"])
        assertEquals("prenom nom", repris["technician"])
    }

    @Test
    fun `un reglage deja ecrit sous le nouveau nom n'est pas ecrase`() {
        val ancien = mapOf<String, Any?>("technician" to "ancien nom", "theme" to "sombre")
        val neuf = mapOf<String, Any?>("technician" to "nom courant")
        val repris = Prefs.reprendre(ancien, neuf)
        assertEquals("nom courant", neuf["technician"])
        assertEquals(null, repris["technician"])
        assertEquals("sombre", repris["theme"])
    }

    @Test
    fun `la marque de migration n'est jamais recopiee comme un reglage`() {
        val repris = Prefs.reprendre(mapOf<String, Any?>("migre_depuis_ancien" to true), emptyMap<String, Any?>())
        assertTrue(repris.isEmpty())
    }
}
