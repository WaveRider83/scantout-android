package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Datage des fichiers exportés avec la date de prise de vue (spec Ric 18/12).
 *
 * Tout ce qui décide est pur : traduction docId SAF → chemin, décision « datage actif ? »,
 * choix de la date (EXIF → mtime → rien), bilan, et surtout le fait qu'aucun refus ne lève.
 */
class ExportDatingTest {

    private val authority = "content://com.android.externalstorage.documents"

    // ---- résolution SAF → chemin de fichier ----

    @Test
    fun le_dossier_documents_du_volume_interne_se_resout() {
        assertEquals(
            "/storage/emulated/0/Documents",
            ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments"),
        )
    }

    @Test
    fun la_racine_du_volume_interne_se_resout() {
        assertEquals("/storage/emulated/0", ExportDating.treeUriToPath("$authority/tree/primary%3A"))
    }

    @Test
    fun les_sous_dossiers_et_les_espaces_se_resolvent() {
        assertEquals(
            "/storage/emulated/0/Documents/Scans Ric/2026",
            ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments%2FScans%20Ric%2F2026"),
        )
    }

    @Test
    fun un_document_ecrit_se_resout_vers_son_chemin_reel() {
        // C'est le document REELLEMENT rendu par createFile qu'on résout (il peut avoir été renommé
        // par le fournisseur) — pas « racine + nom deviné ».
        assertEquals(
            "/storage/emulated/0/Documents/Groupe/img 1.jpg",
            ExportDating.documentUriToPath(
                "$authority/tree/primary%3ADocuments/document/primary%3ADocuments%2FGroupe%2Fimg%201.jpg"
            ),
        )
    }

    @Test
    fun les_accents_encodes_en_utf8_se_resolvent() {
        assertEquals(
            "/storage/emulated/0/Documents/Re\u00e7us d\u00e9cembre",
            ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments%2FRe%C3%A7us%20d%C3%A9cembre"),
        )
    }

    @Test
    fun une_carte_sd_n_est_pas_resoluble() {
        // Volume amovible : racine inconnue de l'app → comportement actuel de l'export, sans erreur.
        assertNull(ExportDating.treeUriToPath("$authority/tree/1234-ABCD%3ADocuments"))
        assertNull(ExportDating.treeUriToPath("$authority/tree/1234-ABCD%3A"))
    }

    @Test
    fun un_autre_fournisseur_n_est_pas_resoluble() {
        assertNull(ExportDating.treeUriToPath("content://com.android.providers.downloads.documents/tree/downloads"))
        assertNull(ExportDating.treeUriToPath("content://com.google.android.apps.docs.storage/tree/acc%3A"))
    }

    @Test
    fun une_uri_absente_ou_incomplete_n_est_pas_resoluble() {
        assertNull(ExportDating.treeUriToPath(null))
        assertNull(ExportDating.treeUriToPath(""))
        assertNull(ExportDating.treeUriToPath("primary:Documents"))
        assertNull(ExportDating.treeUriToPath("$authority/tree/"))
        assertNull(ExportDating.documentUriToPath("$authority/tree/primary%3ADocuments"))
    }

    @Test
    fun une_remontee_de_repertoire_est_refusee() {
        assertNull(ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments%2F..%2F..%2Fdata"))
        assertNull(ExportDating.docIdToPath("primary:Documents/./x"))
    }

    @Test
    fun un_encodage_invalide_est_refuse_sans_lever() {
        assertNull(ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments%2"))
        assertNull(ExportDating.treeUriToPath("$authority/tree/primary%3ADocuments%2F%ZZ"))
    }

    // ---- décision « datage actif ? » ----

    @Test
    fun le_datage_est_actif_seulement_avec_permission_et_cible_resoluble() {
        assertEquals(ExportDating.Mode.ACTIVE, ExportDating.mode(true, "/storage/emulated/0/Documents"))
        assertEquals(ExportDating.Mode.NO_PERMISSION, ExportDating.mode(false, "/storage/emulated/0/Documents"))
        assertEquals(ExportDating.Mode.UNRESOLVED, ExportDating.mode(true, null))
        assertEquals(ExportDating.Mode.NO_PERMISSION, ExportDating.mode(false, null))
    }

    // ---- choix de la date ----

    @Test
    fun la_date_vient_de_l_exif_puis_du_mtime_source_puis_de_rien() {
        assertEquals(1_700_000_000_000L, ExportDating.captureDate(1_700_000_000_000L, 1_600_000_000_000L))
        assertEquals(1_600_000_000_000L, ExportDating.captureDate(null, 1_600_000_000_000L))
        // Pas d'EXIF exploitable : on prend le mtime, sinon RIEN (jamais une date inventée).
        assertEquals(1_600_000_000_000L, ExportDating.captureDate(-1L, 1_600_000_000_000L))
        assertNull(ExportDating.captureDate(null, null))
        assertNull(ExportDating.captureDate(-1L, 0L))
        assertNull(ExportDating.captureDate(0L, 0L))
    }

    // ---- bilan ----

    @Test
    fun le_bilan_dit_ce_qui_a_ete_date_et_ce_qui_ne_l_a_pas_pu() {
        val tally = ExportDating.Tally().with(ExportDating.Outcome.DATED)
            .with(ExportDating.Outcome.DATED)
            .with(ExportDating.Outcome.UNRESOLVED)
        assertEquals(3, tally.images)
        assertEquals(
            "2/3 images datées (date de prise de vue), 1 chemin non résoluble",
            ExportDating.datingLabel(ExportDating.Mode.ACTIVE, tally),
        )
    }

    @Test
    fun le_bilan_detail_chaque_cause_de_non_datage() {
        val tally = ExportDating.Tally(images = 4, dated = 1, noDate = 1, unresolved = 1, failed = 1)
        assertEquals(
            "1/4 images datées (date de prise de vue), 1 sans date source, 1 chemin non résoluble, 1 date non posée",
            ExportDating.datingLabel(ExportDating.Mode.ACTIVE, tally),
        )
    }

    @Test
    fun le_bilan_explique_l_inactivite_du_datage() {
        val tally = ExportDating.Tally(images = 5, inactive = 5)
        assertEquals(
            "dates des fichiers : date de l'export (accès aux fichiers non accordé)",
            ExportDating.datingLabel(ExportDating.Mode.NO_PERMISSION, tally),
        )
        assertEquals(
            "dates des fichiers : date de l'export (dossier non résoluble — carte SD ou USB)",
            ExportDating.datingLabel(ExportDating.Mode.UNRESOLVED, tally),
        )
    }

    @Test
    fun le_bilan_est_vide_sans_aucune_image_a_dater() {
        assertEquals("", ExportDating.datingLabel(ExportDating.Mode.ACTIVE, ExportDating.Tally()))
        assertEquals("", ExportDating.Dating().label)
    }

    @Test
    fun les_bilans_de_plusieurs_groupes_s_additionnent() {
        val a = ExportDating.Dating(
            ExportDating.Mode.ACTIVE,
            ExportDating.Tally(images = 2, dated = 2),
        )
        val b = ExportDating.Dating(
            ExportDating.Mode.ACTIVE,
            ExportDating.Tally(images = 1, unresolved = 1),
        )
        assertEquals(
            ExportDating.Tally(images = 3, dated = 2, unresolved = 1),
            a.plus(b).tally,
        )
    }

    // ---- application au fichier écrit : ne bloque JAMAIS l'export ----

    @Test
    fun sans_permission_le_sink_ne_resout_meme_pas_et_ne_leve_pas() {
        val sink = ExportDatingSink(
            ExportDating.Mode.NO_PERMISSION,
            resolve = { throw AssertionError("aucune résolution ne doit avoir lieu sans permission") },
            setDate = { _, _ -> throw AssertionError("aucune date ne doit être posée sans permission") },
        )
        assertEquals(ExportDating.Outcome.INACTIVE, sink.date("$authority/document/primary%3Aa.jpg", 1_000L))
    }

    @Test
    fun un_chemin_non_resoluble_laisse_le_fichier_a_la_date_de_l_export() {
        val sink = ExportDatingSink(
            ExportDating.Mode.ACTIVE,
            resolve = { null },
            setDate = { _, _ -> throw AssertionError("aucune date ne doit être posée sur un chemin inconnu") },
        )
        assertEquals(ExportDating.Outcome.UNRESOLVED, sink.date("$authority/tree/1234-ABCD%3ADocuments", 1_000L))
    }

    @Test
    fun une_image_sans_date_source_n_est_pas_datee_a_1970() {
        val sink = ExportDatingSink(
            ExportDating.Mode.ACTIVE,
            resolve = { throw AssertionError("une image sans date ne doit pas être résolue") },
            setDate = { _, _ -> throw AssertionError("aucune date ne doit être inventée") },
        )
        assertEquals(ExportDating.Outcome.NO_DATE, sink.date("$authority/document/primary%3Aa.jpg", null))
        assertEquals(ExportDating.Outcome.NO_DATE, sink.date("$authority/document/primary%3Aa.jpg", 0L))
    }

    @Test
    fun un_refus_du_systeme_ne_remonte_jamais_comme_exception() {
        val refusal = ExportDatingSink(
            ExportDating.Mode.ACTIVE,
            resolve = { "/storage/emulated/0/Documents/a.jpg" },
            setDate = { _, _ -> throw SecurityException("refusé") },
        )
        assertEquals(ExportDating.Outcome.FAILED, refusal.date("$authority/document/primary%3Aa.jpg", 1_000L))

        // Un resolve qui lève n'échappe pas non plus : au pire le fichier n'est pas daté.
        val exploding = ExportDatingSink(
            ExportDating.Mode.ACTIVE,
            resolve = { error("document disparu") },
        )
        assertEquals(ExportDating.Outcome.FAILED, exploding.date("$authority/document/primary%3Aa.jpg", 1_000L))
    }

    @Test
    fun le_sink_pose_reellement_la_date_sur_le_fichier_resolu() {
        val f = File.createTempFile("export-dating", ".jpg")
        try {
            f.setLastModified(1_500_000_000_000L)
            val sink = ExportDatingSink(ExportDating.Mode.ACTIVE, resolve = { f.absolutePath })
            val capture = 1_700_000_000_000L
            assertEquals(ExportDating.Outcome.DATED, sink.date("$authority/document/primary%3Aa.jpg", capture))
            assertEquals(capture, f.lastModified())
        } finally {
            f.delete()
        }
    }

    // ---- message final ----

    @Test
    fun le_message_final_porte_le_bilan_du_datage() {
        val msg = exportResultMessage(
            ExportOneDrive.Result.Ok(
                filesCopied = 3, groups = 2, validated = 5, unchanged = 9,
                dating = ExportDating.Dating(
                    ExportDating.Mode.ACTIVE,
                    ExportDating.Tally(images = 43, dated = 43),
                ),
            )
        )
        assertEquals(
            "2 groupe(s) : 3 écrits, 9 inchangés · 43/43 images datées (date de prise de vue)",
            msg,
        )
    }

    @Test
    fun le_message_final_dit_aussi_quand_le_datage_est_inactif() {
        val msg = exportResultMessage(
            ExportOneDrive.Result.Ok(
                filesCopied = 1, groups = 1, validated = 1,
                dating = ExportDating.Dating(
                    ExportDating.Mode.NO_PERMISSION,
                    ExportDating.Tally(images = 2, inactive = 2),
                ),
            )
        )
        assertEquals(
            "1 groupe(s) : 1 écrits, 0 inchangés · dates des fichiers : date de l'export (accès aux fichiers non accordé)",
            msg,
        )
    }

    @Test
    fun un_export_sans_image_garde_exactement_son_ancien_message() {
        assertEquals(
            "2 groupe(s) : 3 écrits, 9 inchangés",
            exportResultMessage(ExportOneDrive.Result.Ok(filesCopied = 3, groups = 2, validated = 5, unchanged = 9)),
        )
        assertTrue(ExportDating.Dating().label.isEmpty())
        assertFalse(exportResultMessage(ExportOneDrive.Result.NeedFolder).contains("datées"))
    }
}
