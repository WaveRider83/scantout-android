package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La signature est un TRACÉ, pas une image : elle se relit et se redessine à toute taille. On
 * vérifie l'aller-retour de sérialisation, la normalisation et l'en-tête du profil.
 */
class TechProfileTest {

    private val trait = listOf(0.1f to 0.2f, 0.5f to 0.8f, 0.9f to 0.3f)

    @Test
    fun `un trace fait l'aller-retour sans perte visible`() {
        val json = TechProfile.strokesToJson(listOf(trait))
        val relu = TechProfile.parseStrokes(json)
        assertEquals(1, relu.size)
        assertEquals(trait.size, relu[0].size)
        // Précision au millième : ce que l'écran affiche et ce qu'un document imprime.
        assertEquals(trait[1].first, relu[0][1].first, 0.001f)
        assertEquals(trait[1].second, relu[0][1].second, 0.001f)
    }

    @Test
    fun `un point isole n'est pas un trait`() {
        assertTrue(TechProfile.parseStrokes(TechProfile.strokesToJson(listOf(listOf(0.5f to 0.5f)))).isEmpty())
        assertTrue(TechProfile.Info().hasSignature.not())
        assertTrue(TechProfile.Info(strokes = listOf(trait)).hasSignature)
    }

    @Test
    fun `une valeur hors cadre est ramenee dans le cadre`() {
        val relu = TechProfile.parseStrokes("[[-2,0.5,0.5,9]]")
        assertEquals(1, relu.size)
        assertEquals(0f, relu[0][0].first, 0.001f)
        assertEquals(1f, relu[0][1].second, 0.001f)
    }

    @Test
    fun `une signature illisible ne casse rien`() {
        assertTrue(TechProfile.parseStrokes("pas du json").isEmpty())
        assertTrue(TechProfile.parseStrokes(null).isEmpty())
        assertTrue(TechProfile.parseStrokes("[[\"a\"]]").isEmpty())
    }

    @Test
    fun `l'en-tete reprend nom fonction et societe`() {
        val i = TechProfile.Info(name = "Prenom Nom", company = "Societe X", role = "Technicien")
        assertEquals("Prenom Nom — Technicien, Societe X", i.headline())
        assertEquals("Prenom Nom — Technicien", TechProfile.Info(name = "Prenom Nom").headline())
    }

    @Test
    fun `un rendu sans trait ne produit pas d'image`() {
        assertEquals(null, TechProfile.render(emptyList(), 300, 100))
        assertEquals(null, TechProfile.render(listOf(trait), 0, 100))
    }
}
