package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Style du récap HTML automatique (décision Ric 21/12/2026) : plus de choix utilisateur, le rendu
 * « ndf » s'applique dès que la sélection touche une fiche NDF / un groupe NDF, sinon « capture ».
 */
class ShareHtmlStyleTest {

    @Test
    fun `ndf present rendu ndf`() {
        assertEquals("ndf", resolveShareHtmlStyle(true))
    }

    @Test
    fun `sans ndf rendu capture`() {
        assertEquals("capture", resolveShareHtmlStyle(false))
    }
}
