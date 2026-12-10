package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.TicketsTva
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate

/**
 * Verrouille [NdfDetectStore] : fichier **séparé** de `tickets.json` (une détection ne compte pas
 * dans les totaux), contrat atomique (bak → tmp → rename), tolérance à la corruption, et hooks
 * renommage / suppression.
 *
 * Le cœur travaille sur un [File], sans `Context` : ces tests tournent en JVM pure.
 */
class NdfDetectStoreTest {

    private val dir: File = Files.createTempDirectory("ndf-detect-test").toFile()
    private val file = File(dir, NdfDetectStore.FILE_NAME)

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun fiche() = TicketFiche(
        date = LocalDate.of(2026, 12, 10),
        lieu = "Esso La Ciotat",
        ttc = 8.58,
        tvaParTaux = listOf(TicketsTva(20.0, 1.40)),
    )

    @Test
    fun fichierAbsent_retourneMapVide() {
        assertTrue(NdfDetectStore.readFile(file).isEmpty())
    }

    @Test
    fun proposition_allerRetour_conserveScoreEtFiche() {
        NdfDetectStore.put(file, "2026-12-10_ESSO.jpg", EtatNdf(StatutNdf.PROPOSITION, 11, fiche()))

        val etat = NdfDetectStore.readFile(file)["2026-12-10_ESSO.jpg"]!!
        assertEquals(StatutNdf.PROPOSITION, etat.statut)
        assertEquals(11, etat.score)
        assertEquals("Esso La Ciotat", etat.fiche?.lieu)
        assertEquals(8.58, etat.fiche!!.ttc!!, 1e-9)
        assertEquals(listOf(TicketsTva(20.0, 1.40)), etat.fiche!!.tvaParTaux)
    }

    @Test
    fun refus_sansFiche_estPersiste() {
        NdfDetectStore.put(file, "photo.jpg", EtatNdf(StatutNdf.REFUS))
        val etat = NdfDetectStore.readFile(file)["photo.jpg"]!!
        assertEquals(StatutNdf.REFUS, etat.statut)
        assertNull(etat.fiche)
    }

    @Test
    fun ecritureAtomique_laisseUnBakEtPasDeTmp() {
        NdfDetectStore.put(file, "a.jpg", EtatNdf(StatutNdf.PROPOSITION, 6))
        NdfDetectStore.put(file, "b.jpg", EtatNdf(StatutNdf.PROPOSITION, 7))

        assertTrue(File(dir, "${NdfDetectStore.FILE_NAME}.bak").isFile)
        assertFalse(File(dir, "${NdfDetectStore.FILE_NAME}.tmp").exists())
        assertEquals(2, NdfDetectStore.readFile(file).size)
    }

    @Test
    fun remove_neToucheQueLaCle() {
        NdfDetectStore.put(file, "a.jpg", EtatNdf(StatutNdf.PROPOSITION, 6))
        NdfDetectStore.put(file, "b.jpg", EtatNdf(StatutNdf.REFUS))

        assertTrue(NdfDetectStore.remove(file, "a.jpg"))
        assertFalse(NdfDetectStore.remove(file, "a.jpg"))
        assertEquals(setOf("b.jpg"), NdfDetectStore.readFile(file).keys)
    }

    @Test
    fun renameKey_suitLeFichier() {
        NdfDetectStore.put(file, "2026-12-10_ESSO.jpg", EtatNdf(StatutNdf.PROPOSITION, 9, fiche()))

        assertTrue(NdfDetectStore.renameKey(file, "2026-12-10_ESSO.jpg", "2026-12-10_ESSO-LC.jpg"))
        val all = NdfDetectStore.readFile(file)
        assertFalse(all.containsKey("2026-12-10_ESSO.jpg"))
        assertEquals(9, all["2026-12-10_ESSO-LC.jpg"]!!.score)
        // renommage d'une clé absente : rien à faire
        assertFalse(NdfDetectStore.renameKey(file, "inconnue.jpg", "autre.jpg"))
    }

    @Test
    fun fichierIllisible_estConserveEtMapVide() {
        file.writeText("{ pas du json")

        assertTrue(NdfDetectStore.readFile(file).isEmpty())
        val corrupts = dir.listFiles().orEmpty().filter { it.name.startsWith("${NdfDetectStore.FILE_NAME}.corrupt-") }
        assertEquals(1, corrupts.size)
        // le fichier en place n'est jamais supprimé par la lecture
        assertTrue(file.isFile)
    }

    @Test
    fun entreeIllisible_estIgnoreeSansPerdreLesAutres() {
        NdfDetectStore.put(file, "ok.jpg", EtatNdf(StatutNdf.PROPOSITION, 8))
        val racine = org.json.JSONObject(file.readText())
        racine.getJSONObject("detections").put("casse.jpg", "pas un objet")
        file.writeText(racine.toString())

        val all = NdfDetectStore.readFile(file)
        assertEquals(setOf("ok.jpg"), all.keys)
    }

    @Test
    fun clear_videLeFichier() {
        NdfDetectStore.put(file, "a.jpg", EtatNdf(StatutNdf.PROPOSITION, 6))
        NdfDetectStore.clear(file)
        assertTrue(NdfDetectStore.readFile(file).isEmpty())
    }
}
