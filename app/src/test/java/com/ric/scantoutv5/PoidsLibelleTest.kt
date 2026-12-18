package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ligne « poids prévu » du dialogue de partage : elle doit annoncer une mesure, et nommer à part ce
 * qui reste à générer. Une taille inventée sur un envoi de 110 Mo ferait plus de mal que rien.
 */
class PoidsLibelleTest {

    private val grand = ExportOneDrive.LotSize(
        groupes = 8,
        dossiers = 12,
        images = 157,
        imagesBytes = 110L * 1024 * 1024,
        textes = 76,
        textesBytes = 24 * 1024,
    )

    @Test
    fun sans_mesure_on_annonce_le_calcul() {
        assertEquals("Poids : calcul…", poidsLibelle(ShareFormat.ZIP, null, 0, 0))
    }

    @Test
    fun le_zip_annonce_le_lot_puis_ce_qui_sera_genere() {
        val s = poidsLibelle(ShareFormat.ZIP, grand, 79, 1)
        assertTrue(s, s.startsWith("Lot : "))
        assertTrue(s, s.contains("157 image(s)"))
        assertTrue(s, s.contains("76 texte(s) OCR"))
        assertTrue(s, s.contains("12 dossier(s)"))
        assertTrue(s, s.endsWith("archive générée à l'envoi"))
    }

    @Test
    fun les_fichiers_du_groupe_partent_tels_quels_sans_mention_d_archive() {
        val s = poidsLibelle(ShareFormat.FICHIERS, grand, 79, 1)
        assertTrue(s, s.endsWith("envoyé tel quel"))
        assertFalse(s, s.contains("archive"))
    }

    @Test
    fun un_lot_sans_texte_le_dit_au_lieu_de_taire_zero() {
        val s = poidsLibelle(ShareFormat.TEXTE, grand.copy(textes = 0, textesBytes = 0), 5, 1)
        assertEquals("Poids : aucun texte OCR", s)
    }

    @Test
    fun pdf_et_html_n_annoncent_que_la_source_des_images() {
        assertTrue(poidsLibelle(ShareFormat.PDF, grand, 5, 0).endsWith("PDF généré à l'envoi"))
        assertTrue(poidsLibelle(ShareFormat.HTML, grand, 5, 0).endsWith("HTML généré à l'envoi"))
    }

    @Test
    fun le_format_image_ne_promet_rien_de_genere() {
        val s = poidsLibelle(ShareFormat.IMAGE, grand, 5, 0)
        assertFalse(s, s.contains("généré"))
        assertTrue(s, s.contains("157 image(s)"))
    }
}
