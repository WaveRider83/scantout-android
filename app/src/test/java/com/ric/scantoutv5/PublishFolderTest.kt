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

    // ---- résolution de la cible (source unique : écran + export) ----

    private val legacyTree = "content://com.microsoft.skydrive.content.external/tree/F4A1B2C3!123/root:/Backup"

    @Test
    fun cle_neuve_gagne_quand_les_deux_sont_presentes() {
        assertEquals(docs, PublishFolder.resolveUri(docs, legacyTree))
    }

    @Test
    fun ancienne_cle_sert_de_repli_si_la_neuve_est_absente() {
        // Installation existante : mise à jour sans perte du réglage (onedrive_tree_uri seul).
        assertEquals(legacyTree, PublishFolder.resolveUri(null, legacyTree))
    }

    @Test
    fun les_deux_absentes_donnent_non_configure() {
        assertNull(PublishFolder.resolveUri(null, null))
    }

    @Test
    fun une_cle_vide_ne_masque_pas_lautre() {
        assertEquals(legacyTree, PublishFolder.resolveUri("", legacyTree))
        assertEquals(legacyTree, PublishFolder.resolveUri("   ", legacyTree))
        assertEquals(docs, PublishFolder.resolveUri(docs, ""))
        assertNull(PublishFolder.resolveUri("", "  "))
    }

    @Test
    fun la_resolution_est_un_pur_calcul() {
        // R2 : la résolution ne lit ni n'écrit aucune préférence — elle rend l'URI telle quelle.
        val out = PublishFolder.resolveUri(docs, legacyTree)
        assertEquals(docs, out)
        assertEquals(PublishFolderState.DEFINI, PublishFolder.stateOf(out, true))
        // Clé neuve présente mais droit perdu ⇒ « accès perdu », pas « non défini ».
        assertEquals(PublishFolderState.ACCES_PERDU, PublishFolder.stateOf(out, false))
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

    // ---- migration t_58fd9e4b : résolution à trois niveaux (publish › onedrive_tree › out_dir) ----

    private val legacyOutDir = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FScantout"

    @Test
    fun la_cle_courante_gagne_sur_les_deux_anciennes() {
        assertEquals(docs, PublishFolder.resolveEffective(docs, legacyTree, legacyOutDir))
    }

    @Test
    fun onedrive_tree_gagne_sur_out_dir_quand_publish_est_absente() {
        assertEquals(legacyTree, PublishFolder.resolveEffective(null, legacyTree, legacyOutDir))
    }

    @Test
    fun out_dir_sert_de_dernier_repli() {
        // Fiche WO seulement : l'ancienne cible des bons de travail reste honorée une version.
        assertEquals(legacyOutDir, PublishFolder.resolveEffective(null, null, legacyOutDir))
    }

    @Test
    fun les_blancs_sont_traites_comme_absents_dans_tous_les_niveaux() {
        assertEquals(legacyOutDir, PublishFolder.resolveEffective("", "   ", legacyOutDir))
        assertNull(PublishFolder.resolveEffective(null, "", "  "))
        assertNull(PublishFolder.resolveEffective())
    }

    // ---- « Oublier le répertoire » (revue round 1) ----

    @Test
    fun les_cibles_lues_et_oubliees_sont_les_memes_trois_niveaux() {
        // Garantit que la résolution et l'oubli partagent la même liste, dans le même ordre.
        assertEquals(
            listOf("publish_folder_uri", "onedrive_tree_uri", "out_dir_uri"),
            PublishFolder.TARGET_KEYS,
        )
    }

    @Test
    fun oublier_efface_les_trois_niveaux_et_ne_laisse_aucune_cible() {
        // État d'une installation migrée : les trois clés coexistent.
        val prefs = mutableMapOf(
            PublishFolder.KEY_PUBLISH_FOLDER to docs,
            PublishFolder.KEY_ONEDRIVE_URI to legacyTree,
            PublishFolder.KEY_OUT_DIR to legacyOutDir,
        )
        assertEquals(docs, PublishFolder.resolveFromPrefs { prefs[it] })

        // « Oublier » = Settings.setPublishTarget(context, null) : il efface TARGET_KEYS entièrement.
        PublishFolder.TARGET_KEYS.forEach { prefs.remove(it) }

        // Avant correctif, out_dir_uri survivait et redevenait la cible effective.
        assertNull(PublishFolder.resolveFromPrefs { prefs[it] })
    }
}
