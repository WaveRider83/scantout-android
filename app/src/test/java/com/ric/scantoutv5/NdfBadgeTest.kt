package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.StatutFiche
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Décision de badge NDF (« en cours » / « dispo » / rien), extraite en fonction **pure** pour être
 * vérifiée sans Android ni disque.
 *
 * Règle métier (décision Ric 10/12) : la fiche persistée fait foi ; un refus explicite éteint tout
 * badge ; une capture classée « ticket » dont la fiche n'est pas encore écrite s'affiche « en
 * cours » (fenêtre OCR/détection de ~4 s sur le S22, puis la fiche prend le relais).
 */
class NdfBadgeTest {

    @Test
    fun `fiche en cours affiche le badge en cours`() {
        assertEquals(BadgeNdf.EN_COURS, NdfAuto.badgeDe(StatutFiche.EN_COURS, refus = false, detecte = false))
        // Le classifieur ou un refus ne peuvent pas dégrader une fiche existante.
        assertEquals(BadgeNdf.EN_COURS, NdfAuto.badgeDe(StatutFiche.EN_COURS, refus = true, detecte = true))
    }

    @Test
    fun `fiche dispo affiche le badge dispo`() {
        assertEquals(BadgeNdf.DISPO, NdfAuto.badgeDe(StatutFiche.DISPO, refus = false, detecte = false))
        assertEquals(BadgeNdf.DISPO, NdfAuto.badgeDe(StatutFiche.DISPO, refus = false, detecte = true))
    }

    @Test
    fun `detection sans fiche affiche en cours`() {
        assertEquals(BadgeNdf.EN_COURS, NdfAuto.badgeDe(null, refus = false, detecte = true))
    }

    @Test
    fun `refus eteint le badge meme si le texte reste un ticket`() {
        assertEquals(BadgeNdf.AUCUN, NdfAuto.badgeDe(null, refus = true, detecte = true))
    }

    @Test
    fun `capture non detectee sans fiche n a aucun badge`() {
        assertEquals(BadgeNdf.AUCUN, NdfAuto.badgeDe(null, refus = false, detecte = false))
    }
}
