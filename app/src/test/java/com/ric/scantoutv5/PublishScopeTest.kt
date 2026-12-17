package com.ric.scantoutv5

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * C15 — logique pure de l'arborescence « groupe = dossier » de la publication OneDrive.
 *
 * Aucun Android, aucun appareil : repli ASCII, chemin de dossiers stable (ancêtres + groupe),
 * collisions de noms repliés entre frères, découpage d'un lot par groupe (jamais de mélange),
 * nom de fichier identique quel que soit le périmètre.
 */
class PublishScopeTest {

    private val tmpDirs = mutableListOf<File>()

    private fun tempDir(): File {
        val d = Files.createTempDirectory("publish_scope_test").toFile()
        tmpDirs += d
        return d
    }

    private fun file(dir: File, name: String, bytes: Int = 10): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes)) }

    private fun item(
        dir: File,
        name: String,
        groupId: String? = null,
        groupName: String? = null,
        folder: List<String>? = null,
    ): PublishItem =
        PublishShare.plan(listOf(file(dir, name)), groupId, groupName, folder).first()

    @After
    fun cleanup() {
        tmpDirs.forEach { runCatching { it.deleteRecursively() } }
    }

    // ---- repli ASCII ----

    @Test
    fun les_accents_sont_replies_en_ascii() {
        assertEquals("Chu Nimes", PublishShare.asciiFold("Chu Nîmes"))
        assertEquals("Restaurant Hotel de Ville", PublishShare.asciiFold("Restaurant Hôtel de Ville"))
        assertEquals("aeiou", PublishShare.asciiFold("àéîõü"))
        assertEquals("Ane", PublishShare.asciiFold("Âne"))
    }

    @Test
    fun un_nom_deja_ascii_n_est_pas_modifie() {
        assertEquals("GROUPE", PublishShare.asciiFold("GROUPE"))
        assertEquals("Clients 2026 - Site 5", PublishShare.asciiFold("Clients 2026 - Site 5"))
    }

    // ---- segment : caractères interdits, longueur bornée ----

    @Test
    fun les_caracteres_interdits_sur_windows_sont_remplaces() {
        assertEquals("a_b_c_d_e_f_g_h_i", PublishShare.segment("a/b\\c:d*e?f\"g<h>i"))
        assertEquals("Client_2026", PublishShare.segment("Client|2026"))
    }

    @Test
    fun les_espaces_sont_compactes_et_les_points_finaux_retires() {
        assertEquals("GROUPE", PublishShare.segment("  CHU   GROUPE  "))
        assertEquals("Groupe", PublishShare.segment("Groupe..."))
        assertEquals("Groupe", PublishShare.segment("Groupe . "))
    }

    @Test
    fun un_nom_vide_donne_un_segment_de_remplacement() {
        assertEquals("_", PublishShare.segment("   "))
        assertEquals("___", PublishShare.segment("///"))
    }

    @Test
    fun un_nom_trop_long_est_borne() {
        val segment = PublishShare.segment("A".repeat(200))
        assertEquals(PublishShare.SEGMENT_MAX, segment.length)
        assertEquals(segment.trim(), segment)
        assertFalse(segment.endsWith("."))
    }

    @Test
    fun le_repli_est_stable_entre_deux_appels() {
        val raw = "CHU NÎMES — GROUPE (2026)"
        assertEquals(PublishShare.segment(raw), PublishShare.segment(raw))
    }

    // ---- chemin de dossiers : ancêtres puis groupe ----

    @Test
    fun un_groupe_racine_publie_dans_son_propre_dossier() {
        val refs = listOf(GroupRef("id-a", "GROUPE", null))
        val crumb = PublishShare.breadcrumb(refs, "id-a")
        assertEquals(listOf("GROUPE"), crumb)
        assertEquals(listOf("GROUPE"), PublishShare.segments(crumb))
        assertEquals("…/GROUPE", PublishShare.targetPath(PublishShare.segments(crumb)))
    }

    @Test
    fun un_sous_groupe_publie_sous_le_dossier_de_ses_ancetres() {
        val refs = listOf(
            GroupRef("aaaa", "Clients", null),
            GroupRef("bbbb", "Hôtel de Ville", "aaaa"),
            GroupRef("cccc", "GROUPE", "bbbb"),
        )
        val crumb = PublishShare.breadcrumb(refs, "cccc")
        assertEquals(listOf("Clients", "Hôtel de Ville", "GROUPE"), crumb)
        assertEquals(
            "…/Clients/Hotel de Ville/GROUPE",
            PublishShare.targetPath(PublishShare.segments(crumb)),
        )
    }

    @Test
    fun le_chemin_est_stable_entre_deux_appels() {
        val refs = listOf(GroupRef("x", "GROUPE", null))
        val a = PublishShare.targetPath(PublishShare.segments(PublishShare.breadcrumb(refs, "x")))
        val b = PublishShare.targetPath(PublishShare.segments(PublishShare.breadcrumb(refs, "x")))
        assertEquals(a, b)
    }

    @Test
    fun deux_freres_de_meme_nom_ont_le_meme_chemin_et_sont_signales() {
        val refs = listOf(
            GroupRef("id1", "GROUPE", null),
            GroupRef("id2", "GROUPE", null),
        )
        val collisions = PublishShare.siblingCollisions(refs)
        assertEquals(setOf("id1", "id2"), collisions.keys)
        assertEquals("GROUPE", collisions.getValue("id1").segment)
        assertEquals("id2", collisions.getValue("id1").otherId)
    }

    @Test
    fun deux_noms_qui_se_replient_identiquement_sont_une_collision() {
        val refs = listOf(
            GroupRef("id1", "Secteur Nîmes", null),
            GroupRef("id2", "Secteur Nimes", null),
        )
        assertEquals(setOf("id1", "id2"), PublishShare.siblingCollisions(refs).keys)
    }

    @Test
    fun deux_groupes_de_parents_differents_ne_collisionnent_pas() {
        val refs = listOf(
            GroupRef("p1", "Parent 1", null),
            GroupRef("p2", "Parent 2", null),
            GroupRef("c1", "GROUPE", "p1"),
            GroupRef("c2", "GROUPE", "p2"),
        )
        assertTrue(PublishShare.siblingCollisions(refs).isEmpty())
        // … et leurs chemins, eux, diffèrent.
        assertNotEquals(
            PublishShare.segments(PublishShare.breadcrumb(refs, "c1")),
            PublishShare.segments(PublishShare.breadcrumb(refs, "c2")),
        )
    }

    @Test
    fun un_fil_d_ariane_trop_profond_est_borne() {
        val refs = (0 until 100).map { i ->
            GroupRef("id$i", "G$i", if (i == 0) null else "id${i - 1}")
        }
        val crumb = PublishShare.breadcrumb(refs, "id99")
        assertTrue(crumb.size <= PublishShare.MAX_DEPTH)
        assertEquals("G99", crumb.last())
    }

    @Test
    fun un_identifiant_inconnu_ne_produit_aucun_chemin() {
        val refs = listOf(GroupRef("a", "Groupe", null))
        assertEquals(emptyList<String>(), PublishShare.breadcrumb(refs, "inconnu"))
        assertEquals(emptyList<String>(), PublishShare.breadcrumb(refs, null))
        assertEquals("… (à plat)", PublishShare.targetPath(null))
        assertEquals("… (à plat)", PublishShare.targetPath(emptyList()))
    }

    // ---- nom de fichier : préfixe conservé, identique quel que soit le périmètre ----

    @Test
    fun le_fichier_porte_le_prefixe_du_groupe() {
        assertEquals("GROUPE.pdf", PublishShare.fileName(listOf("GROUPE")))
        assertEquals("Clients - Hotel de Ville.pdf", PublishShare.fileName(listOf("Clients", "Hôtel de Ville")))
    }

    @Test
    fun le_nom_de_fichier_ne_depend_ni_du_nombre_de_groupes_ni_du_perimetre() {
        val mono = PublishShare.fileName(listOf("GROUPE"))
        val flat = PublishShare.fileName("GROUPE".split('/'))
        assertEquals(mono, flat)
        assertEquals("GROUPE.pdf", mono)
    }

    // ---- découpage du lot : aucun mélange ----

    @Test
    fun chaque_fichier_reste_dans_son_groupe() {
        val dir = tempDir()
        val items = listOf(
            item(dir, "GROUPE.pdf", "idA", "GROUPE", listOf("GROUPE")),
            item(dir, "GROUPE.pdf", "idB", "GROUPE", listOf("GROUPE")),
            item(dir, "GROUPE 2.pdf", "idA", "GROUPE", listOf("GROUPE")),
        )
        val batches = PublishShare.splitByGroup(items)

        assertEquals(2, batches.size)
        assertEquals(listOf("GROUPE.pdf", "GROUPE 2.pdf"), batches.first { it.groupId == "idA" }.items.map { it.name })
        assertEquals(listOf("GROUPE.pdf"), batches.first { it.groupId == "idB" }.items.map { it.name })
        assertEquals(items.size, batches.sumOf { it.items.size })
        assertTrue(batches.all { batch -> batch.items.all { it.groupId == batch.groupId } })
    }

    @Test
    fun chaque_lot_a_son_propre_chemin() {
        val dir = tempDir()
        val items = listOf(
            item(dir, "a.pdf", "idA", "A", listOf("A")),
            item(dir, "b.pdf", "idB", "B", listOf("Parent", "B")),
        )
        val folders = PublishShare.splitByGroup(items).map { it.folder }
        assertEquals(listOf(listOf("A"), listOf("Parent", "B")), folders)
        assertNotEquals(folders[0], folders[1])
    }

    @Test
    fun les_fichiers_de_base_forment_un_lot_a_plat() {
        val dir = tempDir()
        val items = listOf(
            item(dir, "GROUPE.pdf", "idA", "GROUPE", listOf("GROUPE")),
            item(dir, "base_data_clients.json"),
        )
        val batches = PublishShare.splitByGroup(items)
        assertEquals(2, batches.size)
        assertEquals(null, batches.first { it.groupId == null }.folder)
        assertEquals(listOf("base_data_clients.json"), batches.first { it.groupId == null }.items.map { it.name })
    }

    @Test
    fun un_lot_vide_ne_produit_aucun_bloc() {
        assertEquals(emptyList<GroupBatch>(), PublishShare.splitByGroup(emptyList()))
    }

    // ---- images : original + compressé, jamais de PDF ni de JSON ----

    @Test
    fun le_nom_compresse_insere_le_suffixe_avant_l_extension() {
        assertEquals("scan_1_c.jpg", PublishShare.compressedName("scan_1.jpg"))
        assertEquals("scan_1_c.JPG", PublishShare.compressedName("scan_1.JPG"))
        assertEquals("scan_1_c", PublishShare.compressedName("scan_1"))
        // idempotence du résultat : deux appels donnent le même nom, jamais `_c_c`.
        assertEquals(
            PublishShare.compressedName("a.jpg"),
            PublishShare.compressedName("a.jpg"),
        )
    }

    @Test
    fun chaque_capture_donne_un_original_et_un_compresse() {
        val orig = tempDir()
        val opt = tempDir()
        val stage = tempDir()
        file(orig, "scan_1.jpg", 100)
        file(orig, "scan_2.jpg", 200)
        file(opt, "scan_1.jpg", 30)
        file(opt, "scan_2.jpg", 60)

        val out = PublishShare.stageCaptures(listOf("scan_1.jpg", "scan_2.jpg"), orig, opt, stage)
        assertEquals(listOf("scan_1.jpg", "scan_1_c.jpg", "scan_2.jpg", "scan_2_c.jpg"), out.map { it.name })
        assertEquals(390L, out.sumOf { it.length() })
        assertTrue(out.none { it.name.endsWith(".pdf") || it.name.endsWith(".json") })
    }

    @Test
    fun un_original_sans_compresse_part_quand_meme() {
        val orig = tempDir()
        val opt = tempDir()
        val stage = tempDir()
        file(orig, "scan_1.jpg", 10)
        file(orig, "scan_2.jpg", 10)
        file(opt, "scan_1.jpg", 3)

        val items = PublishShare.plan(PublishShare.stageCaptures(listOf("scan_1.jpg", "scan_2.jpg"), orig, opt, stage), "g", "G", listOf("G"))
        val tally = PublishShare.tally(items)
        assertEquals(2, tally.originals)
        assertEquals(1, tally.compressed)
        assertEquals(3, tally.total)
    }

    @Test
    fun une_capture_absente_n_invente_aucun_fichier() {
        val orig = tempDir()
        val opt = tempDir()
        val stage = tempDir()
        file(orig, "scan_1.jpg", 10)
        val out = PublishShare.stageCaptures(listOf("scan_1.jpg", "disparu.jpg"), orig, opt, stage)
        assertEquals(listOf("scan_1.jpg"), out.map { it.name })
    }

    @Test
    fun le_lot_image_ne_contient_que_les_pages_du_groupe() {
        val orig = tempDir()
        val opt = tempDir()
        val stage = tempDir()
        file(orig, "scan_1.jpg", 10)
        file(orig, "scan_autre_groupe.jpg", 10)
        file(opt, "scan_1.jpg", 4)
        file(opt, "scan_autre_groupe.jpg", 4)

        val items = PublishShare.plan(
            PublishShare.stageCaptures(listOf("scan_1.jpg"), orig, opt, stage),
            "g1", "Groupe 1", listOf("Parent", "Groupe 1"),
        )
        assertEquals(listOf("scan_1.jpg", "scan_1_c.jpg"), items.map { it.name })
        assertTrue(items.all { it.groupId == "g1" && it.groupFolder == listOf("Parent", "Groupe 1") })
        assertEquals(1, PublishShare.splitByGroup(items).size)
    }

    // ---- récapitulatif ----

    @Test
    fun le_recapitulatif_apres_envoi_dit_ou_chaque_fichier_est_parti() {
        val dir = tempDir()
        val items = listOf(
            item(dir, "GROUPE.pdf", "idA", "GROUPE", listOf("GROUPE")),
            item(dir, "base_data_clients.json"),
        )
        val lines = PublishShare.recapByGroup(PublishShare.splitByGroup(items))
        assertEquals(2, lines.size)
        assertTrue(lines[0].startsWith("GROUPE → …/GROUPE"))
        assertTrue(lines[0].contains("GROUPE.pdf"))
        assertTrue(lines[1].startsWith("Fichiers de base → … (à plat)"))
    }
}
