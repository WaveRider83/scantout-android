package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * C9 — logique pure de l'écran « Dossier de publication » :
 * calcul de l'état, libellé du chemin replié, refus de remonter au-dessus de la racine logique.
 * Aucun Android, aucun disque.
 */
class PublishFolderTest {

    private val docs = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FScans"
    private val nested =
        "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FClients%2F2026%2FScans"

    // ---- état ----

    @Test
    fun sans_uri_letat_est_non_defini() {
        assertEquals(PublishFolderState.NON_DEFINI, PublishFolder.stateOf(null, false))
        assertEquals(PublishFolderState.NON_DEFINI, PublishFolder.stateOf("", true))
        assertEquals(PublishFolderState.NON_DEFINI, PublishFolder.stateOf("   ", false))
    }

    @Test
    fun uri_avec_droit_ecriture_persiste_est_defini() {
        assertEquals(PublishFolderState.DEFINI, PublishFolder.stateOf(docs, true))
    }

    @Test
    fun uri_sans_droit_ecriture_est_acces_perdu() {
        assertEquals(PublishFolderState.ACCES_PERDU, PublishFolder.stateOf(docs, false))
    }

    @Test
    fun libelles_detat() {
        assertEquals("Non défini", PublishFolder.stateLabel(PublishFolderState.NON_DEFINI))
        assertEquals("Défini", PublishFolder.stateLabel(PublishFolderState.DEFINI))
        assertEquals("Accès perdu — à revalider", PublishFolder.stateLabel(PublishFolderState.ACCES_PERDU))
    }

    // ---- nom + chemin replié ----

    @Test
    fun nom_lisible_est_le_dernier_segment_decode() {
        assertEquals("Scans", PublishFolder.displayName(docs))
        assertEquals("Scans", PublishFolder.displayName(nested))
        assertEquals("Documents", PublishFolder.displayName("content://com.android.externalstorage.documents/tree/primary%3ADocuments"))
    }

    @Test
    fun nom_dun_dossier_accentue_est_decode_en_utf8() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAnn%C3%A9e%202026"
        assertEquals("Année 2026", PublishFolder.displayName(uri))
    }

    @Test
    fun chemin_replie_garde_le_provider_et_les_deux_derniers_segments() {
        assertEquals("Stockage interne / Documents / Scans", PublishFolder.foldedPath(docs))
        // 4 segments → les 2 derniers, début masqué mais provider conservé (stockage vs cloud).
        assertEquals("Stockage interne / … / 2026 / Scans", PublishFolder.foldedPath(nested))
    }

    @Test
    fun chemin_replie_tolere_plus_de_segments_et_une_racine_seule() {
        assertEquals("Stockage interne / … / Clients / 2026 / Scans", PublishFolder.foldedPath(nested, maxSegments = 3))
        assertEquals("Stockage interne", PublishFolder.foldedPath("content://com.android.externalstorage.documents/tree/primary%3A"))
    }

    @Test
    fun chemin_replie_ne_revele_pas_un_identifiant_onedrive_opaque() {
        val onedrive = "content://com.microsoft.skydrive.content.external/tree/F4A1B2C3!123/root:/Backup"
        assertEquals("OneDrive / Backup", PublishFolder.foldedPath(onedrive))
        assertEquals("Backup", PublishFolder.displayName(onedrive))
    }

    @Test
    fun uri_absente_ou_invalide_donne_un_chemin_null() {
        assertNull(PublishFolder.foldedPath(null))
        assertNull(PublishFolder.foldedPath(""))
        assertNull(PublishFolder.foldedPath("pas une uri"))
        assertNull(PublishFolder.displayName(null))
    }

    // ---- racine logique ----

    @Test
    fun remonter_sarrete_a_la_racine_logique() {
        val ref = PublishFolder.parse(nested)!!
        // Documents / Clients / 2026 / Scans → 4 remontées jusqu'au volume, puis refus.
        val p1 = PublishFolder.parentOf(ref)!!
        assertEquals(listOf("Documents", "Clients", "2026"), p1.segments)
        val p2 = PublishFolder.parentOf(p1)!!
        assertEquals(listOf("Documents", "Clients"), p2.segments)
        val p3 = PublishFolder.parentOf(p2)!!
        assertEquals(listOf("Documents"), p3.segments)
        val p4 = PublishFolder.parentOf(p3)!!
        assertEquals(emptyList<String>(), p4.segments)
        // racine logique : plus de parent, on ne sort jamais du volume
        assertNull(PublishFolder.parentOf(p4))
    }

    @Test
    fun racine_dun_volume_na_pas_de_parent() {
        val root = PublishFolder.parse("content://com.android.externalstorage.documents/tree/primary%3A")!!
        assertEquals(emptyList<String>(), root.segments)
        assertEquals("primary", root.volume)
        assertNull(PublishFolder.parentOf(root))
    }

    // ---- pré-positionnement du picker ----

    @Test
    fun pre_positionnement_convertit_tree_en_document() {
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FScans",
            PublishFolder.initialDocumentUri(docs)
        )
    }

    @Test
    fun pre_positionnement_refuse_la_racine_dun_volume() {
        // La racine est refusée par DocumentsUI : on renvoie null pour que l'appelant utilise Documents.
        assertNull(PublishFolder.initialDocumentUri("content://com.android.externalstorage.documents/tree/primary%3A"))
        assertNull(PublishFolder.initialDocumentUri(null))
        assertNotNull(PublishFolder.FALLBACK_INITIAL_DOCUMENT_URI)
    }

    @Test
    fun parse_rejette_ce_qui_nest_pas_une_uri_saf() {
        assertNull(PublishFolder.parse(null))
        assertNull(PublishFolder.parse(""))
        assertNull(PublishFolder.parse("pas une uri"))
        assertNull(PublishFolder.parse("content://com.android.externalstorage.documents/tree/"))
    }
}
