package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le dernier format de partage doit revenir tel quel à la réouverture du dialogue — y compris les
 * formats ajoutés après coup (Fichiers du groupe, ZIP). Un `shareFormat` qui filtre sur une liste
 * de clés tenue à la main retombait silencieusement sur PDF : ces tests verrouillent le contraire.
 */
class ShareFormatTest {

    @Test
    fun chaque_format_se_relit_a_l_identique() {
        for (f in ShareFormat.entries) {
            assertEquals(f, ShareFormat.fromKey(f.key))
            assertEquals(f.key, ShareFormat.fromKey(f.key).key)
        }
    }

    @Test
    fun les_formats_recents_sont_memorisables() {
        assertEquals(ShareFormat.FICHIERS, ShareFormat.fromKey("fichiers"))
        assertEquals(ShareFormat.ZIP, ShareFormat.fromKey("zip"))
    }

    @Test
    fun les_cles_sont_uniques_et_stables() {
        assertEquals(ShareFormat.entries.size, ShareFormat.keys.size)
        assertEquals(ShareFormat.keys.size, ShareFormat.keys.toSet().size)
        assertTrue(ShareFormat.keys.containsAll(listOf("image", "pdf", "texte", "html", "fichiers", "zip")))
    }

    @Test
    fun une_valeur_absente_ou_inconnue_retombe_sur_pdf() {
        assertEquals(ShareFormat.PDF, ShareFormat.fromKey(null))
        assertEquals(ShareFormat.PDF, ShareFormat.fromKey(""))
        assertEquals(ShareFormat.PDF, ShareFormat.fromKey("docx"))
        // Casse : les clés sont écrites en minuscules, une variation ne doit pas changer de format.
        assertEquals(ShareFormat.PDF, ShareFormat.fromKey("ZIP"))
    }
}
