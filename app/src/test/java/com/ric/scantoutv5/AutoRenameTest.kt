package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nom automatique d'une capture : le SN ne doit pas y figurer deux fois.
 *
 * Cas d'usage : un groupe nommé d'après le numéro de série de la machine, sous un client.
 * Le slug du groupe porte alors déjà le SN, et l'ancien code produisait
 * `SNTESTFIXTURE01_SNTESTFIXTURE01_261219-1530`.
 *
 * Fixtures volontairement neutres : aucun identifiant réel ne doit entrer dans le dépôt.
 */
class AutoRenameTest {

    private val sn = "SNTESTFIXTURE01"

    @Test
    fun `le slug du groupe porte deja le SN`() {
        val slug = AutoRename.slug(sn)
        assertEquals(sn, slug)
        assertTrue(AutoRename.slugCarriesSn(slug, sn))
    }

    @Test
    fun `la comparaison ignore la casse`() {
        assertTrue(AutoRename.slugCarriesSn(sn.lowercase(), sn))
    }

    @Test
    fun `un nom court dont le SN est un token le porte deja`() {
        val slug = AutoRename.slug("$sn A")
        assertTrue(AutoRename.slugCarriesSn(slug, sn))
    }

    @Test
    fun `le slug est borne a 24 caracteres donc le suffixe porte le SN d un nom long`() {
        // Le slug tronque a 24 caracteres peut couper le SN en fin de nom : dans ce cas le
        // suffixe doit le remettre, sinon le SN disparaitrait completement du nom de fichier.
        val slug = AutoRename.slug("AtelierNordCentre $sn")
        assertFalse(AutoRename.slugCarriesSn(slug, sn))
    }

    @Test
    fun `un groupe sans le SN garde le SN dans le nom de fichier`() {
        val slug = AutoRename.slug("Atelier Nord")
        assertFalse(AutoRename.slugCarriesSn(slug, sn))
    }

    @Test
    fun `un SN qui n'est qu'un fragment du slug ne compte pas`() {
        // « SNFIXTURE » n'est pas le SN entier : le nom de fichier doit le porter.
        assertFalse(AutoRename.slugCarriesSn(AutoRename.slug("SNFIXTURE"), sn))
    }

    @Test
    fun `un SN vide n'est jamais present`() {
        assertFalse(AutoRename.slugCarriesSn("atelier-nord", ""))
    }

    // ------------------------------------------------------------ nom automatique

    @Test
    fun `noms automatiques reconnus`() {
        assertTrue(AutoRename.estNomAuto("scan_1766000000.jpg"))
        assertTrue(AutoRename.estNomAuto("IMG_0421.jpg"))
        assertTrue(AutoRename.estNomAuto("ndf-decembre_261221-1834.jpg"))
        assertTrue(AutoRename.estNomAuto("ndf-decembre_261221-1834_2.jpg"))
        assertTrue(AutoRename.estNomAuto("atelier-nord_${sn}_261219-1530.jpg"))
    }

    @Test
    fun `noms choisis a la main ne sont pas automatiques`() {
        assertFalse(AutoRename.estNomAuto("2026-11-02_NIMES-FRANCE.jpg"))
        assertFalse(AutoRename.estNomAuto("2026-12-18_CHU.jpg"))
        assertFalse(AutoRename.estNomAuto("Facture EDF.jpg"))
        assertFalse(AutoRename.estNomAuto("ticket-restaurant.jpg"))
        assertFalse(AutoRename.estNomAuto("scan.jpg"))
    }
}
