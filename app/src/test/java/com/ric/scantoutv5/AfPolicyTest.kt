package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Verrouille la sémantique du bouton AF : le mode affiché ne doit jamais mentir sur le mode réel. */
class AfPolicyTest {

    @Test
    fun triggerManuel_neSAutoAnnulePas() {
        // tap-focus = verrou volontaire : la distance reste figée (préférence UX Ric).
        assertNull(AfPolicy.autoCancelMs(manual = true))
    }

    @Test
    fun triggerAuto_SAutoAnnule() {
        // AF auto (OCV ou auxiliaire) : doit rendre la main à l'AF continu, sinon focus mort.
        assertEquals(AfPolicy.AUTO_TRIGGER_CANCEL_MS, AfPolicy.autoCancelMs(manual = false))
    }

    @Test
    fun verrouManuel_primeSurDernierFocusReussi() {
        // Cas du bug : afState==2 (dernier AF OK) ne doit PAS repeindre le bouton en « auto ».
        assertEquals(AfMode.LOCKED_MANUAL, AfPolicy.mode(manualLock = true, afState = 2))
        assertEquals(AfMode.LOCKED_MANUAL, AfPolicy.mode(manualLock = true, afState = 0))
    }

    @Test
    fun etatsDeTrigger() {
        assertEquals(AfMode.AUTO, AfPolicy.mode(manualLock = false, afState = 0))
        assertEquals(AfMode.SEARCHING, AfPolicy.mode(manualLock = false, afState = 1))
        assertEquals(AfMode.JUST_OK, AfPolicy.mode(manualLock = false, afState = 2))
        assertEquals(AfMode.FAILED, AfPolicy.mode(manualLock = false, afState = 3))
    }
}
