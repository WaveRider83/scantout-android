package com.ric.scantoutv5

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le détail d'une capture doit s'ouvrir en recadrage seulement quand l'utilisateur a laissé le
 * recadrage automatique actif, qu'un cadre **fiable** a été retenu à la prise (verrouillé et
 * accroché, celui qui s'affiche en vert et qui est mémorisé sous `#quad`), et qu'aucun recadrage
 * manuel ne fait déjà foi.
 *
 * Les quatre erreurs coûtent cher : ouvrir en édition contredit le réglage de l'utilisateur,
 * ouvrir sur un cadre seulement relevé propose de valider un cadrage que la détection n'a pas
 * retenu, ouvrir sans cadre laisse l'écran bloqué dans un mode inutile, et rouvrir en édition un
 * recadrage déjà validé invite à le modifier à chaque simple consultation.
 */
class CropGateTest {

    @Test
    fun `cadre fiable, recadrage auto actif, pas de crop manuel, ouvre en recadrage`() {
        assertTrue(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, cadreFiable = true, recadrageManuel = false
            )
        )
    }

    @Test
    fun `recadrage auto desactive, l'ecran reste en lecture`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = false, cadreFiable = true, recadrageManuel = false
            )
        )
    }

    @Test
    fun `cadre seulement releve, non fiable, ne propose pas le recadrage`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, cadreFiable = false, recadrageManuel = false
            )
        )
    }

    @Test
    fun `recadrage manuel deja pose ne rouvre pas l'edition`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, cadreFiable = true, recadrageManuel = true
            )
        )
    }

    @Test
    fun `aucun cadre fiable laisse l'ecran en lecture`() {
        assertFalse(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = true, cadreFiable = false, recadrageManuel = true
            )
        )
    }
}
