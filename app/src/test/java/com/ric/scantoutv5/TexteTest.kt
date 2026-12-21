package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pliage de texte partagé : accents retirés, casse et espaces selon la variante. */
class TexteTest {

    @Test
    fun fold_minusculeSansAccentEspacesCompactes() {
        assertEquals("ete 2026", Texte.fold("  Été  2026 "))
        assertEquals("etat", Texte.fold("ÉTAT"))
    }

    @Test
    fun foldMaj_majusculeSansAccent() {
        assertEquals("ETE 2026", Texte.foldMaj("Été 2026"))
    }

    @Test
    fun foldCasse_conserveLaCasse() {
        assertEquals("Ete 2026", Texte.foldCasse("Été 2026"))
    }
}
