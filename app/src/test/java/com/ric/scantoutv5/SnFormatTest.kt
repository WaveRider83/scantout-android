package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/** Lecture du SN guidée par les formes présentes dans la base. */
class SnFormatTest {

    // Forme A99AA9AA99A : c'est le format des « serial » de la base de Ric.
    private val connu = "X11AB2CD34E"
    private val shapes = SnFormat.shapesOf(listOf(connu))

    @Test
    fun `le format de la base est reconnu`() {
        assertEquals("A99AA9AA99A", SnFormat.shapeOf(connu))
        assertEquals(1, shapes.size)
    }

    @Test
    fun `un mot n'a pas la forme d'un sn`() {
        assertNull(SnFormat.shapeOf("ABCDEFGH"))      // tout en lettres
        assertNull(SnFormat.shapeOf("1234567890"))    // tout en chiffres
    }

    @Test
    fun `un mot colle au numero ne le remplace pas`() {
        // L'OCR ou la saisie collent le mot precedent au numéro : le numero doit être retrouvé
        // dans la fenêtre, et jamais remplacé par le mot.
        val cands = SnFormat.candidates("ABCDEFGH" + connu, shapes)
        assertTrue(cands.contains(connu.uppercase()))
        assertFalse(cands.any { it == "ABCDEFGH" })
        assertTrue(SnFormat.candidates("ABCDEFGH $connu", shapes).contains(connu.uppercase()))
    }

    @Test
    fun `un numero colle a un mot est retrouve dans la fenetre`() {
        // Le cas de la saisie : « machine » colle devant le numero, sans separateur.
        val casse = "machine" + connu
        assertTrue(SnFormat.candidates(casse, shapes).contains(connu.uppercase()))
    }

    @Test
    fun `les separateurs coupent le token`() {
        assertTrue(SnFormat.candidates("REF/$connu.", shapes).contains(connu.uppercase()))
        assertTrue(SnFormat.candidates("REF-$connu", shapes).contains(connu.uppercase()))
    }

    @Test
    fun `le sn present en base est prefere`() {
        val autre = "Z22QW3ER45T"   // meme forme, absent de la base
        val pick = SnFormat.pick("$autre et $connu", shapes) { it.equals(connu, ignoreCase = true) }
        assertEquals(connu.uppercase(), pick)
    }

    @Test
    fun `deux sn reels differents ne sont pas tranches`() {
        val autre = "Z22QW3ER45T"
        val pick = SnFormat.pick("$connu $autre", shapes) { true }
        assertNull(pick)
    }

    @Test
    fun `un seul candidat a la bonne forme est propose meme absent de la base`() {
        val inconnu = "Y33CC4DD56F"
        val pick = SnFormat.pick("num $inconnu", shapes) { false }
        assertEquals(inconnu, pick)
    }

    @Test
    fun `sans forme connue il ne propose rien`() {
        assertNull(SnFormat.pick("num $connu", emptySet()) { true })
    }
}
