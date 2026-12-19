package com.ric.scantoutv5

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le détail d'une capture doit s'ouvrir en recadrage seulement quand l'utilisateur a laissé le
 * recadrage automatique actif, qu'il y a un cadre à proposer, et qu'aucun recadrage manuel ne
 * fait déjà foi. Les trois erreurs coûtent cher : ouvrir en édition contredit le réglage de
 * l'utilisateur, ouvrir sans cadre laisse l'écran bloqué dans un mode inutile, et rouvrir en
 * édition un recadrage déjà validé invite à le modifier à chaque simple consultation.
 */
class CropGateTest {

    @Test
    fun `cadre releve, recadrage auto actif, pas de crop manuel, ouvre en recadrage`() {
        assertTrue(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, quadRawReleve = true, recadrageManuel = false
            )
        )
    }

    @Test
    fun `recadrage auto desactive, l'ecran reste en lecture`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = false, quadRawReleve = true, recadrageManuel = false
            )
        )
    }

    @Test
    fun `recadrage manuel deja pose ne rouvre pas l'edition`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, quadRawReleve = true, recadrageManuel = true
            )
        )
    }

    @Test
    fun `aucun cadre releve laisse l'ecran en lecture`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, quadRawReleve = false, recadrageManuel = false
            )
        )
    }

    @Test
    fun `recadrage manuel sans cadre releve reste en lecture`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, quadRawReleve = false, recadrageManuel = true
            )
        )
    }
}
