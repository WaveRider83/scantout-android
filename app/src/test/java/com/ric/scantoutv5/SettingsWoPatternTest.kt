package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Préférence `wo_ref_pattern` (motif de référence PDF) : partie pure testable en JVM.
 * Les accesseurs SharedPreferences délèguent à ces mêmes helpers.
 */
class SettingsWoPatternTest {

    @Test
    fun motif_par_defaut_quand_absent_ou_vide() {
        assertEquals(WoReport.MOTIF_DEFAUT, Settings.motifEffectif(null))
        assertEquals(WoReport.MOTIF_DEFAUT, Settings.motifEffectif(""))
        assertEquals(WoReport.MOTIF_DEFAUT, Settings.motifEffectif("   "))
    }

    @Test
    fun motif_personnalise_conserve_tel_quel() {
        assertEquals("""REF-\d{4}""", Settings.motifEffectif("""REF-\d{4}"""))
        assertEquals("""REF-\d{4}""", Settings.motifEffectif("""  REF-\d{4}  """))
        assertTrue(Settings.motifValide("""REF-\d{4}"""))
        assertTrue(Settings.motifValide(""))
        assertTrue(Settings.motifValide(null))
    }

    @Test
    fun motif_invalide_est_refuse_et_retombe_sur_le_defaut() {
        assertFalse(Settings.motifValide("("))
        assertFalse(Settings.motifValide("[a-"))
        assertEquals(WoReport.MOTIF_DEFAUT, Settings.motifEffectif("("))
    }
}
