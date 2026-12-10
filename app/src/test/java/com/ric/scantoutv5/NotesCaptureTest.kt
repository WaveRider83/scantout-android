package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.NotesCapture
import com.ric.scantoutv5.receipt.TicketChamp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Notes dynamiques stockées **avec l'OCR de la capture** (`ocr_selection.json`, clé `#note`).
 *
 * Ces tests exercent le vrai code de persistance (primitives `File` de [CaptureNotes]) sans
 * `Context`, comme `TicketsStoreTest` / `OcrSelectionStoreTextsTest` : la note doit survivre aux
 * écritures de texte OCR, au renommage et à la suppression de la capture.
 */
class NotesCaptureTest {

    private fun tmpDir(): File = Files.createTempDirectory("notes-capture-test").toFile()

    private fun file(dir: File): File = File(dir, "ocr_selection.json")

    // ---------------------------------------------------------------- mise en forme (pure)

    @Test
    fun ligne_nomEtValeur() {
        assertEquals("Chantier : Nord", NotesCapture.ligne(TicketChamp(nom = "Chantier", valeur = "Nord")))
        assertEquals("Chantier :", NotesCapture.ligne(TicketChamp(nom = "Chantier", valeur = "  ")))
        assertEquals("Nord", NotesCapture.ligne(TicketChamp(nom = null, valeur = " Nord ")))
        assertEquals("", NotesCapture.ligne(TicketChamp(nom = null, valeur = "")))
        assertEquals("", NotesCapture.ligne(TicketChamp(nom = "  ", valeur = "")))
    }

    @Test
    fun lignes_ignoreLesLignesVides_etTexteNullSiNoteVide() {
        val champs = listOf(
            TicketChamp(nom = "Repas", valeur = "2 pers."),
            TicketChamp(nom = null, valeur = ""),
            TicketChamp(nom = null, valeur = "à refacturer"),
        )
        assertEquals(listOf("Repas : 2 pers.", "à refacturer"), NotesCapture.lignes(champs))
        assertEquals("Repas : 2 pers.\nà refacturer", NotesCapture.texte(champs))
        // Une note vide ne produit jamais de bloc « Notes » dans un export.
        assertNull(NotesCapture.texte(emptyList()))
        assertNull(NotesCapture.texte(listOf(TicketChamp(nom = null, valeur = "   "))))
        assertFalse(NotesCapture.aDuContenu(listOf(TicketChamp(nom = null, valeur = ""))))
        assertTrue(NotesCapture.aDuContenu(champs))
    }

    @Test
    fun parse_tolerant_etAllerRetourJson() {
        val champs = listOf(TicketChamp(nom = "Projet", valeur = "A12"), TicketChamp(nom = null, valeur = "note libre"))
        val arr = NotesCapture.toJson(champs)
        assertEquals(2, arr.length())
        assertEquals(champs, NotesCapture.parse(arr))
        // Les lignes vides ne sont pas écrites.
        assertEquals(0, NotesCapture.toJson(listOf(TicketChamp(nom = "", valeur = ""))).length())
        // Lecture tolérante : chaînes simples, entrées non objets, JSON nul.
        val mixte = JSONArray().apply {
            put(JSONObject().put("valeur", "v1"))
            put("v2")
            put(JSONObject.NULL)
            put(42)
        }
        assertEquals(listOf(TicketChamp(null, "v1"), TicketChamp(null, "v2")), NotesCapture.parse(mixte))
        assertEquals(emptyList<TicketChamp>(), NotesCapture.parse(null))
    }

    // ---------------------------------------------------------------- persistance (fichier)

    @Test
    fun write_puisRead_etFichierAbsent() {
        val dir = tmpDir()
        val f = file(dir)
        assertEquals(emptyList<TicketChamp>(), CaptureNotes.read(f, "a.jpg"))

        val champs = listOf(TicketChamp(nom = "Chantier", valeur = "Nord"))
        CaptureNotes.write(f, "a.jpg", champs)
        assertEquals(champs, CaptureNotes.read(f, "a.jpg"))
        // Une autre capture n'est pas affectée.
        assertEquals(emptyList<TicketChamp>(), CaptureNotes.read(f, "b.jpg"))
    }

    @Test
    fun write_neTouchePasAuxAutresClesDeLaCapture() {
        val dir = tmpDir()
        val f = file(dir)
        // État simulé d'une capture avec texte validé, rotation, recadrage et zones.
        val initial = JSONObject()
            .put("a.jpg#text", "TOTAL 12,50")
            .put("a.jpg#rot", 90)
            .put("a.jpg#crop", "0.1,0.1,0.9,0.9")
            .put("a.jpg", JSONArray().put("TOTAL 12,50"))
            .put("b.jpg#text", "autre")
        f.writeText(initial.toString())

        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp("Repas", "12,50")))

        val relu = JSONObject(f.readText())
        assertEquals("TOTAL 12,50", relu.getString("a.jpg#text"))
        assertEquals(90, relu.getInt("a.jpg#rot"))
        assertEquals("0.1,0.1,0.9,0.9", relu.getString("a.jpg#crop"))
        assertEquals(1, relu.getJSONArray("a.jpg").length())
        assertEquals("autre", relu.getString("b.jpg#text"))
        assertEquals("Repas : 12,50", NotesCapture.texte(CaptureNotes.read(f, "a.jpg")))
    }

    @Test
    fun noteVide_retireLaCle_aucuneNoteFantome() {
        val dir = tmpDir()
        val f = file(dir)
        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp("X", "1")))
        assertTrue(JSONObject(f.readText()).has("a.jpg#note"))

        // Ligne vidée à la main = note inexistante : la clé disparaît du fichier.
        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp(null, "  ")))
        assertFalse(JSONObject(f.readText()).has("a.jpg#note"))
        assertEquals(emptyList<TicketChamp>(), CaptureNotes.read(f, "a.jpg"))
    }

    @Test
    fun readAll_uneSeulePasse() {
        val dir = tmpDir()
        val f = file(dir)
        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp(null, "n1")))
        CaptureNotes.write(f, "b.jpg", listOf(TicketChamp("Nom", "n2")))
        CaptureNotes.write(f, "c.jpg", emptyList())

        val toutes = CaptureNotes.readAll(f)
        assertEquals(setOf("a.jpg", "b.jpg"), toutes.keys)
        assertEquals(listOf(TicketChamp(null, "n1")), toutes["a.jpg"])
        assertEquals(listOf(TicketChamp("Nom", "n2")), toutes["b.jpg"])
    }

    @Test
    fun ecritureAtomique_bakEtPasDeTmpResiduel() {
        val dir = tmpDir()
        val f = file(dir)
        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp(null, "v1")))
        CaptureNotes.write(f, "a.jpg", listOf(TicketChamp(null, "v2")))

        // L'état précédent est conservé : un crash pendant l'écriture reste remontable.
        val bak = File(dir, "ocr_selection.json.bak")
        assertTrue("sauvegarde .bak absente", bak.isFile)
        assertTrue(bak.readText().contains("v1"))
        // Le fichier temporaire est renommé, jamais laissé derrière lui.
        assertFalse(File(dir, "ocr_selection.json.tmp").exists())
        assertTrue(f.readText().contains("v2"))
    }

    @Test
    fun fichierCorrompu_neLevePas_etResteIntact() {
        val dir = tmpDir()
        val f = file(dir)
        f.writeText("{pas du json")
        assertEquals(emptyList<TicketChamp>(), CaptureNotes.read(f, "a.jpg"))
        assertEquals(emptyMap<String, List<TicketChamp>>(), CaptureNotes.readAll(f))
        // Un fichier illisible n'est pas écrasé par une lecture.
        assertEquals("{pas du json", f.readText())
    }

    // ---------------------------------------------------------------- contrat des suffixes

    @Test
    fun suffixes_declarentLaNote_pourSuppressionEtRenommage() {
        // `#note` doit être dans la liste UNIQUE des suffixes : sinon une note survivrait au
        // renommage (clé orpheline) ou à la suppression de la capture.
        assertTrue(OcrSelectionStore.SUFFIXES.contains(CaptureNotes.SUFFIX))
        assertTrue(OcrSelectionStore.SUFFIXES.containsAll(listOf("", "#text", "#rot", "#crop")))
    }

    @Test
    fun textsOf_nUtilisePasLaNote_commeOcr() {
        // Une capture qui n'a QU'une note ne doit pas apparaître comme une capture OCRisée.
        val obj = JSONObject()
            .put("a.jpg#note", JSONArray().put(JSONObject().put("valeur", "note seule")))
            .put("b.jpg#text", "TOTAL 3,00")
            .put("b.jpg#note", JSONArray().put(JSONObject().put("valeur", "note")))
        val textes = OcrSelectionStore.textsOf(obj)
        assertEquals(setOf("b.jpg"), textes.keys)
        assertEquals("TOTAL 3,00", textes["b.jpg"])
    }
}
