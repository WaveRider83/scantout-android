package com.ric.scantoutv5

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale

/**
 * C14 — logique pure de la publication vers OneDrive (`PublishShare`).
 *
 * Aucun Android, aucun appareil : liste des fichiers réellement présents, type MIME réel,
 * `ACTION_SEND` vs `ACTION_SEND_MULTIPLE`, URI `FileProvider` correctement encodées, poids total.
 */
class PublishShareTest {

    private val tmpDirs = mutableListOf<File>()

    private fun tempDir(): File {
        val d = Files.createTempDirectory("publish_share_test").toFile()
        tmpDirs += d
        return d
    }

    private fun file(dir: File, name: String, bytes: Int = 10): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes)) }

    @After
    fun cleanup() {
        tmpDirs.forEach { runCatching { it.deleteRecursively() } }
    }

    // ---- construction de la liste ----

    @Test
    fun ne_garde_que_les_fichiers_reellement_presents() {
        val dir = tempDir()
        val pdf = file(dir, "Fiche_captures.pdf", 1000)
        val json = file(dir, "base_data_clients.json", 500)
        val missing = File(dir, "absent.xlsx")
        File(dir, "sous_dossier").mkdirs()

        val items = PublishShare.plan(listOf(pdf, missing, json, File(dir, "sous_dossier")))

        assertEquals(listOf("Fiche_captures.pdf", "base_data_clients.json"), items.map { it.name })
        assertFalse(items.any { it.file == missing })
    }

    @Test
    fun l_ordre_des_candidats_est_conserve() {
        val dir = tempDir()
        val a = file(dir, "b.pdf")
        val b = file(dir, "a.json")
        assertEquals(listOf("b.pdf", "a.json"), PublishShare.plan(listOf(a, b)).map { it.name })
    }

    @Test
    fun un_fichier_vide_est_quand_meme_publie() {
        val dir = tempDir()
        val empty = file(dir, "vide.json", 0)
        val items = PublishShare.plan(listOf(empty))
        assertEquals(1, items.size)
        assertEquals(0L, items.first().size)
    }

    // ---- type MIME réel ----

    @Test
    fun chaque_extension_recoit_son_type_mime() {
        assertEquals("application/pdf", PublishShare.mimeOf("Fiche_captures.pdf"))
        assertEquals("application/pdf", PublishShare.mimeOf("FICHE.PDF"))
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            PublishShare.mimeOf("clients_2026.xlsx"),
        )
        assertEquals("application/json", PublishShare.mimeOf("base_data_clients.json"))
        assertEquals("image/jpeg", PublishShare.mimeOf("scan.jpg"))
        assertEquals("image/jpeg", PublishShare.mimeOf("scan.jpeg"))
        assertEquals("application/octet-stream", PublishShare.mimeOf("inconnu.bin"))
        assertEquals("application/octet-stream", PublishShare.mimeOf("sans_extension"))
    }

    @Test
    fun le_type_du_lot_est_le_type_commun_ou_joker() {
        val dir = tempDir()
        val pdfs = PublishShare.plan(listOf(file(dir, "a.pdf"), file(dir, "b.pdf")))
        assertEquals("application/pdf", PublishShare.typeFor(pdfs))

        val mixed = PublishShare.plan(listOf(file(dir, "a.pdf"), file(dir, "b.json")))
        assertEquals("*/*", PublishShare.typeFor(mixed))

        assertEquals("*/*", PublishShare.typeFor(emptyList()))
    }

    // ---- action ----

    @Test
    fun un_seul_fichier_part_en_action_send() {
        assertEquals(PublishShare.ACTION_SEND, PublishShare.actionFor(1))
        assertEquals("android.intent.action.SEND", PublishShare.actionFor(1))
    }

    @Test
    fun plusieurs_fichiers_partent_en_action_send_multiple() {
        assertEquals(PublishShare.ACTION_SEND_MULTIPLE, PublishShare.actionFor(2))
        assertEquals(PublishShare.ACTION_SEND_MULTIPLE, PublishShare.actionFor(7))
        assertEquals("android.intent.action.SEND_MULTIPLE", PublishShare.actionFor(7))
    }

    // ---- poids et aperçus ----

    @Test
    fun le_poids_total_somme_les_tailles_reelles() {
        val dir = tempDir()
        val items = PublishShare.plan(listOf(file(dir, "a.pdf", 1200), file(dir, "b.json", 800)))
        assertEquals(2000L, PublishShare.totalBytes(items))
    }

    @Test
    fun les_poids_sont_lisibles() {
        assertEquals("512 o", PublishShare.formatSize(512))
        assertEquals("2 ko", PublishShare.formatSize(1500))
        assertEquals("1,5 Mo", PublishShare.formatSize(1_500_000))
    }

    @Test
    fun l_apercu_avant_envoi_liste_chaque_fichier_et_le_total() {
        val dir = tempDir()
        val items = PublishShare.plan(listOf(file(dir, "Fiche_captures.pdf", 1_200_000), file(dir, "base.json", 1_000)))
        val listing = PublishShare.listing(items)
        assertTrue(listing.contains("Fiche_captures.pdf — "))
        assertTrue(listing.contains("base.json — "))
        assertTrue(listing.contains("Total : 2 fichier(s)"))
    }

    @Test
    fun l_apercu_d_un_lot_vide_le_dit() {
        assertEquals("Aucun fichier.", PublishShare.listing(emptyList()))
    }

    @Test
    fun le_resume_reste_court() {
        val dir = tempDir()
        val items = PublishShare.plan((1..6).map { file(dir, "f$it.pdf", 10) })
        val summary = PublishShare.summary(items, maxNames = 2)
        assertTrue(summary.startsWith("6 fichier(s) — "))
        assertTrue(summary.contains("f1.pdf, f2.pdf +4"))
    }

    // ---- noms envoyés : stables et lisibles ----

    @Test
    fun les_separateurs_de_chemin_sont_aplatis() {
        assertEquals("Clients_2026_Fiche", PublishShare.flatName("Clients/2026/Fiche"))
        assertEquals("Clients_2026_Fiche", PublishShare.flatName("Clients\\2026\\Fiche"))
        assertEquals("a_b_c.pdf", PublishShare.flatName("a:b*c.pdf"))
        assertEquals("publication.pdf", PublishShare.flatName("   "))
    }

    @Test
    fun un_nom_lisible_est_conserve_tel_quel() {
        assertEquals("Fiche_captures.pdf", PublishShare.flatName("Fiche_captures.pdf"))
        assertEquals("Clients 2026 — Fiche.pdf", PublishShare.flatName("Clients 2026 — Fiche.pdf"))
    }

    // ---- URI FileProvider ----

    @Test
    fun uri_simple_sans_encodage_inutile() {
        val dir = tempDir()
        val item = PublishShare.plan(listOf(file(dir, "Fiche_captures.pdf"))).first()
        assertEquals(
            "content://com.ric.scantoutv5.fileprovider/publish/Fiche_captures.pdf",
            PublishShare.contentUri(item),
        )
    }

    @Test
    fun uri_encode_les_espaces_et_les_caracteres_reserves() {
        val dir = tempDir()
        val item = PublishShare.plan(listOf(file(dir, "Clients 2026 & Cie #1.pdf"))).first()
        assertEquals(
            "content://com.ric.scantoutv5.fileprovider/publish/Clients%202026%20%26%20Cie%20%231.pdf",
            PublishShare.contentUri(item),
        )
    }

    @Test
    fun uri_encode_les_accents_en_utf8() {
        val dir = tempDir()
        val item = PublishShare.plan(listOf(file(dir, "Fiche été.pdf"))).first()
        assertEquals(
            "content://com.ric.scantoutv5.fileprovider/publish/Fiche%20%C3%A9t%C3%A9.pdf",
            PublishShare.contentUri(item),
        )
    }

    @Test
    fun uri_encode_le_pour_cent_pour_et_ne_laisse_passer_aucun_separateur() {
        val dir = tempDir()
        val item = PublishShare.plan(listOf(file(dir, "100%.pdf"))).first()
        val uri = PublishShare.contentUri(item)
        assertTrue(uri.endsWith("/100%25.pdf"))
        // Un seul « / » par niveau : autorité, tag, puis le nom (aucun « / » non encodé dans le nom).
        assertEquals(2, uri.removePrefix("content://").count { it == '/' })
    }

    @Test
    fun le_tag_de_racine_est_encode_comme_un_segment() {
        val dir = tempDir()
        val item = PublishShare.plan(listOf(file(dir, "a.pdf"))).first()
        assertEquals(
            "content://authority/publi%20sh/a.pdf",
            PublishShare.contentUri(item, authority = "authority", rootTag = "publi sh"),
        )
    }

    // ---- format de partage « Fichiers du groupe » : originaux seuls ----

    @Test
    fun stage_originals_copie_les_images_sans_les_compresses() {
        val originals = tempDir()
        val opt = tempDir()
        val staging = tempDir()
        file(originals, "scan_1.jpg", 100)
        file(opt, "scan_1_c.jpg", 40)

        val out = PublishShare.stageOriginals(listOf("scan_1.jpg"), originals, staging)

        assertEquals(1, out.size)
        assertEquals("scan_1.jpg", out[0].name)
        assertEquals(100L, out[0].length())
        // Un seul jeu d'images : aucune version `_c` n'est copiée par ce format.
        assertFalse(File(staging, "scan_1_c.jpg").exists())
        // La source reste en place, intacte.
        assertEquals(100L, File(originals, "scan_1.jpg").length())
    }

    @Test
    fun stage_originals_ignore_une_capture_absente() {
        val originals = tempDir()
        val staging = tempDir()
        file(originals, "a.jpg", 5)

        val out = PublishShare.stageOriginals(listOf("a.jpg", "absente.jpg"), originals, staging)

        assertEquals(listOf("a.jpg"), out.map { it.name })
    }

    // ---- groupe d'accroche du format « Fichiers du groupe » ----

    @Test
    fun branch_root_prend_la_racine_d_une_branche() {
        val groups = listOf(
            GroupRef("a", "A", null),
            GroupRef("b", "B", "a"),
            GroupRef("c", "C", "b"),
            GroupRef("z", "Z", null),
        )
        assertEquals("a", PublishShare.branchRoot(groups, listOf("a", "b", "c")))
        assertEquals("b", PublishShare.branchRoot(groups, listOf("b", "c")))
        assertEquals("c", PublishShare.branchRoot(groups, listOf("c")))
    }

    @Test
    fun branch_root_refuse_une_selection_heterogene() {
        val groups = listOf(
            GroupRef("a", "A", null),
            GroupRef("b", "B", "a"),
            GroupRef("z", "Z", null),
        )
        // Deux branches sans ancêtre commun : aucun dossier ne peut porter le lot.
        assertNull(PublishShare.branchRoot(groups, listOf("a", "z")))
        assertNull(PublishShare.branchRoot(groups, emptyList()))
        // Identifiant inconnu de l'arbre (groupe supprimé) : rien à préparer.
        assertNull(PublishShare.branchRoot(groups, listOf("inconnu")))
    }

    // --- Jeu d'images : originaux, compressés, ou les deux ---

    private fun tempDirs(): Triple<java.io.File, java.io.File, java.io.File> {
        val base = kotlin.io.path.createTempDirectory("lot").toFile()
        val orig = java.io.File(base, "scans").apply { mkdirs() }
        val opt = java.io.File(base, "scans_opt").apply { mkdirs() }
        val staging = java.io.File(base, "publish").apply { mkdirs() }
        return Triple(orig, opt, staging)
    }

    @Test
    fun le_mode_compresse_ne_depose_que_les_derives_suffixes() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        java.io.File(opt, "a.jpg").writeBytes(ByteArray(10))
        val out = PublishShare.stageSet(listOf("a.jpg"), orig, opt, staging, ImageSet.COMPRESSEES)
        assertEquals(listOf("a_c.jpg"), out.map { it.name })
        assertEquals(10, out.single().length().toInt())
    }

    @Test
    fun le_mode_originales_ne_depose_pas_de_compresse() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        java.io.File(opt, "a.jpg").writeBytes(ByteArray(10))
        val out = PublishShare.stageSet(listOf("a.jpg"), orig, opt, staging, ImageSet.ORIGINALES)
        assertEquals(listOf("a.jpg"), out.map { it.name })
    }

    @Test
    fun le_mode_les_deux_depose_original_puis_compresse() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        java.io.File(opt, "a.jpg").writeBytes(ByteArray(10))
        val out = PublishShare.stageSet(listOf("a.jpg"), orig, opt, staging, ImageSet.LES_DEUX)
        assertEquals(listOf("a.jpg", "a_c.jpg"), out.map { it.name })
    }

    @Test
    fun un_derive_absent_n_invente_pas_de_fichier() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        // Pas de dérivé : le lot compressé est vide, il ne retombe pas sur l'original.
        assertTrue(PublishShare.stageSet(listOf("a.jpg"), orig, opt, staging, ImageSet.COMPRESSEES).isEmpty())
    }

    @Test
    fun le_nom_depose_porte_la_date_de_prise() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        java.io.File(opt, "a.jpg").writeBytes(ByteArray(10))
        val out = PublishShare.stageSet(
            listOf("a.jpg"), orig, opt, staging, ImageSet.LES_DEUX,
            dates = mapOf("a.jpg" to "2026-11-27"),
        )
        assertEquals(listOf("2026-11-27_a.jpg", "2026-11-27_a_c.jpg"), out.map { it.name })
    }

    @Test
    fun une_capture_sans_date_garde_son_nom() {
        val (orig, opt, staging) = tempDirs()
        java.io.File(orig, "a.jpg").writeBytes(ByteArray(100))
        val out = PublishShare.stageSet(listOf("a.jpg"), orig, opt, staging, ImageSet.ORIGINALES)
        assertEquals(listOf("a.jpg"), out.map { it.name })
    }

    @Test
    fun la_date_iso_est_locale_et_refuse_les_instants_absurdes() {
        assertEquals(null, PublishShare.isoDate(null))
        assertEquals(null, PublishShare.isoDate(0L))
        assertEquals(null, PublishShare.isoDate(-1L))
        // Midi UTC : la date locale reste le même jour dans tous les fuseaux de test (UTC±12).
        assertEquals("2026-11-27", PublishShare.isoDate(1_795_780_800_000L))
    }

    // ---- archive ZIP ----

    @Test
    fun une_archive_range_chaque_piece_sous_son_groupe() {
        val d = tempDir()
        val a = file(d, "a.jpg")
        val b = file(d, "b.txt")
        val items = listOf(
            PublishItem(a, "a.jpg", "image/jpeg", "g1", "Groupe A", listOf("Groupe A")),
            PublishItem(b, "b.txt", "text/plain", "g1", "Groupe A", listOf("Groupe A", "Sous")),
        )
        assertEquals(
            listOf("Groupe A/a.jpg", "Groupe A/Sous/b.txt"),
            PublishShare.zipEntries(items).entries.map { it.first },
        )
    }

    @Test
    fun une_piece_sans_dossier_reste_a_la_racine_de_l_archive() {
        val d = tempDir()
        val a = file(d, "a.jpg")
        val items = listOf(PublishItem(a, "a.jpg", "image/jpeg", null, null, null))
        assertEquals(listOf("a.jpg"), PublishShare.zipEntries(items).entries.map { it.first })
    }

    @Test
    fun deux_pieces_de_meme_chemin_sont_departagees_et_le_disent() {
        val d = tempDir()
        val items = listOf(
            PublishItem(file(d, "x.jpg", 1), "x.jpg", "image/jpeg", "g", "G", listOf("G")),
            PublishItem(file(d, "y.jpg", 2), "x.jpg", "image/jpeg", "g", "G", listOf("G")),
        )
        val table = PublishShare.zipEntries(items)
        assertEquals(listOf("G/x.jpg", "G/x-2.jpg"), table.entries.map { it.first })
        assertEquals(1, table.renamed)
    }

    @Test
    fun l_archive_ecrite_se_relit_avec_son_arborescence_et_son_contenu() {
        val d = tempDir()
        val src = java.io.File(d, "src").apply { mkdirs() }
        val img = java.io.File(src, "a.jpg").apply { writeBytes(ByteArray(64) { 7 }) }
        val txt = java.io.File(src, "a.txt").apply { writeText("bonjour", Charsets.UTF_8) }
        val out = java.io.File(d, "lot.zip")
        val size = PublishShare.writeZip(
            listOf("Groupe/a.jpg" to img, "Groupe/a.txt" to txt),
            out,
        )
        assertTrue(size != null && size > 0)
        val names = java.util.zip.ZipFile(out).use { z -> z.entries().toList().map { it.name } }
        assertEquals(listOf("Groupe/a.jpg", "Groupe/a.txt"), names)
        val read = java.util.zip.ZipFile(out).use { z ->
            z.getInputStream(z.getEntry("Groupe/a.txt")).readBytes().toString(Charsets.UTF_8)
        }
        assertEquals("bonjour", read)
    }

    @Test
    fun les_extras_du_groupe_sont_tries_et_recursifs() {
        val base = kotlin.io.path.createTempDirectory("docs").toFile()
        java.io.File(base, "zz.docx").writeText("z")
        java.io.File(base, "a").mkdirs()
        java.io.File(base, "a/b.txt").writeText("b")
        java.io.File(base, "m.pdf").writeText("m")
        val names = PublishToCloud.collectExtras(base).map { it.relativeTo(base).path }
        assertEquals(listOf("a/b.txt", "m.pdf", "zz.docx"), names)
        // Dossier absent : liste vide, jamais d'exception.
        assertTrue(PublishToCloud.collectExtras(java.io.File(base, "absent")).isEmpty())
    }

    @Test
    fun le_jeu_d_images_relit_ses_cles() {
        assertEquals(ImageSet.ORIGINALES, ImageSet.fromKey("orig"))
        assertEquals(ImageSet.COMPRESSEES, ImageSet.shareDefaultFromKey("opt"))
        assertEquals(ImageSet.LES_DEUX, ImageSet.fromKey(null))
        // Défauts distincts : partage compressé, synchro les deux.
        assertEquals(ImageSet.COMPRESSEES, ImageSet.shareDefaultFromKey(null))
        assertFalse(ImageSet.COMPRESSEES.hasOriginals)
        assertTrue(ImageSet.LES_DEUX.hasOriginals)
        assertTrue(ImageSet.LES_DEUX.hasCompressed)
    }

    @Test
    fun une_archive_declare_les_dossiers_meme_vides() {
        val tmp = kotlin.io.path.createTempDirectory("zipdirs").toFile()
        try {
            val f = java.io.File(tmp, "a.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val out = java.io.File(tmp, "lot.zip")
            val entries = listOf("Racine/Groupe/a.jpg" to f)
            val dirs = listOf("Racine", "Racine/Groupe", "Racine/Groupe/Vide")
            val bytes = PublishShare.writeZip(entries, out, dirs)
            assertTrue(bytes != null && bytes > 0)
            java.util.zip.ZipFile(out).use { z ->
                val names = z.entries().toList().map { it.name }
                assertTrue("dossier racine déclaré", names.contains("Racine/"))
                assertTrue("sous-dossier déclaré", names.contains("Racine/Groupe/"))
                assertTrue("feuille vide conservée", names.contains("Racine/Groupe/Vide/"))
                assertTrue("fichier présent", names.contains("Racine/Groupe/a.jpg"))
                assertEquals("aucun doublon", names.size, names.toSet().size)
                assertEquals("contenu intact", 3, z.getEntry("Racine/Groupe/a.jpg").size)
            }
        } finally {
            tmp.deleteRecursively()
        }
    }
}
