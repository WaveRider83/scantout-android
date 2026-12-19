package com.ric.scantoutv5

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale

/**
 * Lot « export local en arrière-plan » — décisions PURES et moteur d'état, testés en JVM :
 *  - reprise : même nom + même taille ⇒ fichier sauté ;
 *  - horodatage FR de génération du HTML ;
 *  - état unique (StateFlow) du moteur : un seul export à la fois, progression, annulation.
 */
class ExportBackgroundTest {

    private fun date(y: Int, m: Int, d: Int, h: Int, min: Int): Date =
        GregorianCalendar(y, m - 1, d, h, min).time

    // ---- horodatage ----

    @Test
    fun l_horodatage_de_generation_est_en_locale_francaise() {
        assertEquals("Généré le 18/12/2026 à 14:05", generatedStampLabel(date(2026, 12, 18, 14, 5)))
        assertEquals("Généré le 01/01/2026 à 00:00", generatedStampLabel(date(2026, 1, 1, 0, 0)))
    }

    @Test
    fun l_horodatage_porte_bien_la_date_et_l_heure() {
        val cal = Calendar.getInstance(Locale.FRANCE)
        cal.time = date(2026, 7, 4, 9, 42)
        val label = generatedStampLabel(cal.time)
        assertTrue(label.contains("04/07/2026"))
        assertTrue(label.contains("09:42"))
    }

    // ---- reprise : skip si taille identique ----

    @Test
    fun un_fichier_de_meme_taille_est_saute() {
        assertTrue(shouldSkipWrite(existingSize = 1024L, incomingSize = 1024L))
        assertTrue(shouldSkipWrite(existingSize = 0L, incomingSize = 0L))
    }

    @Test
    fun un_fichier_de_taille_differente_est_reecrit() {
        assertFalse(shouldSkipWrite(existingSize = 1024L, incomingSize = 1025L))
        assertFalse(shouldSkipWrite(existingSize = 0L, incomingSize = 12L))
    }

    @Test
    fun un_fichier_absent_est_toujours_ecrit() {
        assertFalse(shouldSkipWrite(existingSize = null, incomingSize = 42L))
    }

    @Test
    fun les_documents_horodates_sont_toujours_reecrits() {
        // HTML et fiche PDF : même taille d'un export à l'autre, seule la date change.
        assertFalse(shouldSkipWrite(existingSize = 2048L, incomingSize = 2048L, alwaysRewrite = true))
        // Les images / .txt OCR, eux, restent sautés quand rien n'a bougé.
        assertTrue(shouldSkipWrite(existingSize = 2048L, incomingSize = 2048L, alwaysRewrite = false))
    }

    @Test
    fun le_html_genere_porte_l_horodatage_de_generation() {
        val label = generatedStampLabel(date(2026, 12, 18, 14, 5))
        val html = com.ric.scantoutv5.receipt.RecapHtml.renderCapture(
            titre = "SITE ALPHA",
            sections = emptyList(),
            genereLe = label,
        )
        assertTrue(html.contains("Généré le 18/12/2026 à 14:05"))
    }

    // ---- libellés ----

    @Test
    fun le_message_final_compte_les_ecrits_et_les_inchanges() {
        assertEquals("12 écrits, 45 inchangés", exportTallyLabel(12, 45))
        assertEquals("0 écrits, 3 inchangés", exportTallyLabel(0, 3))
        assertEquals("2 écrits, 0 inchangés, 1 en échec", exportTallyLabel(2, 0, 1))
    }

    @Test
    fun le_message_d_un_export_reussi_porte_les_deux_comptes() {
        val msg = exportResultMessage(
            ExportOneDrive.Result.Ok(filesCopied = 3, groups = 2, validated = 5, unchanged = 9),
        )
        assertEquals("2 groupe(s) : 3 écrits, 9 inchangés", msg)
    }

    @Test
    fun un_export_annule_dit_ce_qui_a_deja_ete_fait() {
        val msg = exportResultMessage(ExportOneDrive.Result.Cancelled(filesCopied = 4, unchanged = 1, groups = 1))
        assertEquals("Export annulé — 4 écrits, 1 inchangés", msg)
    }

    // ---- état StateFlow du moteur ----

    @Test
    fun l_etat_commence_a_idle() {
        val engine = ExportEngine(CoroutineScope(Dispatchers.Unconfined))
        assertEquals(ExportUiState.Idle, engine.state.value)
    }

    @Test
    fun un_export_passe_par_running_puis_done() {
        val engine = ExportEngine(CoroutineScope(Dispatchers.Unconfined))
        var stateInsideBlock: ExportUiState? = null
        val started = engine.start(ExportTarget.All, { _, onProgress ->
            stateInsideBlock = engine.state.value
            onProgress(1, 3, "Groupe A")
            onProgress(3, 3, "Terminé")
            ExportOneDrive.Result.Ok(filesCopied = 7, groups = 2, validated = 3, unchanged = 1)
        })
        assertTrue(started)
        // L'état observé DANS l'export est bien « en cours » : c'est ce que voit un écran qui revient.
        assertTrue(stateInsideBlock is ExportUiState.Running)
        val running = stateInsideBlock as ExportUiState.Running
        assertEquals(ExportTarget.All, running.target)
        val done = engine.state.value as ExportUiState.Done
        assertEquals(7, done.written)
        assertEquals(1, done.unchanged)
        assertEquals(2, done.groups)
        assertEquals("2 groupe(s) : 7 écrits, 1 inchangés", done.message)
    }

    @Test
    fun la_progression_du_moteur_suit_les_crans_du_moteur_d_export() {
        val engine = ExportEngine(CoroutineScope(Dispatchers.Unconfined))
        var fractionSeen = -1f
        engine.start(ExportTarget.Group("g1"), { _, onProgress ->
            onProgress(1, 4, "Groupe A")
            fractionSeen = (engine.state.value as ExportUiState.Running).fraction
            ExportOneDrive.Result.Ok(filesCopied = 1, groups = 1, validated = 1)
        })
        assertEquals(0.25f, fractionSeen, 0.0001f)
        val done = engine.state.value as ExportUiState.Done
        assertEquals(ExportTarget.Group("g1"), done.target)
    }

    @Test
    fun un_seul_export_a_la_fois() = runBlocking {
        val engine = ExportEngine(CoroutineScope(Dispatchers.Default))
        val started = engine.start(ExportTarget.All, { cancel, _ ->
            // Premier export : reste « en cours » jusqu'à la demande d'arrêt.
            while (!cancel.isCancelled) delay(2)
            ExportOneDrive.Result.Cancelled()
        })
        assertTrue(started)
        withTimeout(2_000) { while (engine.state.value !is ExportUiState.Running) delay(2) }
        // Second déclencheur : refusé, l'écran doit observer le premier export.
        assertFalse(engine.start(ExportTarget.Group("autre"), { _, _ -> ExportOneDrive.Result.Cancelled() }))
        engine.cancel()
        withTimeout(2_000) { while (engine.state.value !is ExportUiState.Done) delay(2) }
        assertTrue((engine.state.value as ExportUiState.Done).message.contains("annulé"))
    }

    @Test
    fun une_erreur_du_moteur_finit_en_etat_erreur() {
        val engine = ExportEngine(CoroutineScope(Dispatchers.Unconfined))
        engine.start(ExportTarget.All, { _, _ -> throw IllegalStateException("disque plein") })
        val error = engine.state.value as ExportUiState.Error
        assertTrue(error.message.contains("disque plein"))
    }

    @Test
    fun le_jeton_d_annulation_est_unique_et_collaboratif() {
        val token = ExportCancelToken()
        assertFalse(token.isCancelled)
        token.cancel()
        assertTrue(token.isCancelled)
        // Annuler deux fois ne casse rien.
        token.cancel()
        assertTrue(token.isCancelled)
    }
}
