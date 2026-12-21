package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rendu HTML du partage (carte NDF 11) : tests JVM, sans Android — même doctrine que le reste
 * du package `receipt`.
 */
class RecapHtmlTest {

    private fun fiche(
        date: LocalDate? = LocalDate.of(2026, 12, 8),
        heure: LocalTime? = LocalTime.of(12, 45),
        lieu: String? = "ESSO",
        ttc: Double? = 42.5,
        tva: List<TicketsTva> = listOf(TicketsTva(20.0, 7.08), TicketsTva(5.5, 0.42)),
    ) = TicketFiche(date = date, heure = heure, lieu = lieu, ville = "Ville", type = "Carburant",
        ttc = ttc, tvaParTaux = tva, carte = true, refExterne = "T-001")

    @Test
    fun echapper_neutraliseLesBalisesEtAttributs() {
        assertEquals("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;",
            RecapHtml.echapper("<script>alert('x')</script>"))
        assertEquals("a &amp; b &quot;c&quot;", RecapHtml.echapper("a & b \"c\""))
        // Le & doit être échappé en premier, sinon « &lt; » deviendrait « &amp;lt; ».
        assertEquals("&amp;lt;", RecapHtml.echapper("&lt;"))
    }

    @Test
    fun montantEtTaux_suiventLaLocaleFrancaise() {
        assertEquals("12,40 €", RecapHtml.montant(12.4))
        assertEquals("—", RecapHtml.montant(null))
        assertEquals("—", RecapHtml.montant(Double.NaN))
        assertEquals("20 %", RecapHtml.pourcent(20.0))
        assertEquals("5,5 %", RecapHtml.pourcent(5.5))
    }

    @Test
    fun rendu_inclutImageMontantTvaEtNotes() {
        val html = RecapHtml.render(
            titre = "Décembre",
            sections = listOf(
                HtmlSection(
                    titre = null,
                    notes = null,
                    captures = listOf(
                        HtmlCapture(
                            nom = "2026-12-08_ESSO.jpg",
                            imageDataUri = "data:image/jpeg;base64,AAAA",
                            fiche = fiche(),
                            notes = listOf(TicketChamp("Projet", "Client A"), TicketChamp(null, "à refacturer")),
                            ocr = "ESSO GROUPE\nTOTAL 42,50",
                        )
                    )
                )
            ),
            genereLe = "Généré le 11/12/2026 à 01:30",
        )
        assertTrue(html.startsWith("<!doctype html>"))
        assertTrue(html.contains("data:image/jpeg;base64,AAAA"))
        assertTrue(html.contains("42,50 €"))
        assertTrue(html.contains("TVA 20 %"))
        assertTrue(html.contains("7,08 €"))
        assertTrue(html.contains("TVA 5,5 %"))
        assertTrue(html.contains("Projet : Client A"))
        assertTrue(html.contains("à refacturer"))
        assertTrue(html.contains("Décembre 2026"))
        // Le texte OCR est là, sans libellé à effacer avant de coller, et copiable d'un appui.
        assertTrue(html.contains("ESSO GROUPE"))
        assertTrue(html.contains("sCopier"))
        assertTrue(html.contains("class=\"ocr\""))
        assertTrue(html.contains("Généré le 11/12/2026 à 01:30"))
        // Aucune ressource externe : le document doit rester autonome.
        assertFalse(html.contains("http://"))
        assertFalse(html.contains("https://"))
        assertFalse(html.contains("<script src"))
        // La visionneuse est un script inclus, pas une ressource distante.
        assertTrue(html.contains("<script>"))
    }

    @Test
    fun totaux_sommentLesFichesSansDedoubler() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(
                HtmlSection("Groupe A", "notes de groupe", listOf(
                    HtmlCapture("a.jpg", fiche = fiche(ttc = 10.0, tva = listOf(TicketsTva(20.0, 1.67)))),
                    HtmlCapture("b.jpg", fiche = fiche(ttc = 5.5, tva = listOf(TicketsTva(20.0, 0.92)))),
                ))
            ),
            genereLe = "g",
        )
        assertTrue(html.contains("<td>Tickets</td><td>2</td>"))
        assertTrue(html.contains("<td>TTC</td><td>15,50 €</td>"))
        assertTrue(html.contains("<td>TVA 20 %</td><td>2,59 €</td>"))
        assertTrue(html.contains("notes de groupe"))
    }

    @Test
    fun lesNotesDeGroupeSontAfficheesMemeSansTitreDeSection() {
        val html = RecapHtml.renderCapture(
            titre = "t",
            sections = listOf(HtmlSection(null, "à refacturer au client", listOf(HtmlCapture("a.jpg")))),
            genereLe = "g",
        )
        assertTrue(html.contains("à refacturer au client"))
    }

    @Test
    fun ocrHostile_estEchappe() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("c.jpg", ocr = "<img src=x onerror=alert(1)>")
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("&lt;img src=x onerror=alert(1)&gt;"))
        assertFalse(html.contains("<img src=x"))
    }

    @Test
    fun sansFiche_pasDeBlocTvaNiDeTotauxInventes() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("sans_ocr.jpg")))),
            genereLe = "g",
        )
        assertTrue(html.contains("sans_ocr.jpg"))
        assertFalse(html.contains("class=\"totaux\""))
        assertFalse(html.contains("TVA"))
        assertFalse(html.contains("class=\"ocr\""))
    }

    @Test
    fun chaqueImagePorteUnLienDeTelechargementSansDupliquerSonPoids() {
        val uri = "data:image/jpeg;base64,AAAA"
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("a.jpg", imageDataUri = uri)))),
            genereLe = "g",
        )
        // Un lien par image, et un seul : le data URI n'est écrit qu'une fois (src de l'image).
        assertEquals(1, html.split("sEnr(this)").size - 1)
        assertEquals(1, html.split(uri).size - 1)
    }

    @Test
    fun carte_limageEtLeLienDansUnMemeMedia_infosEnDeuxiemeColonne() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", imageDataUri = "data:image/jpeg;base64,AAAA", fiche = fiche()),
            ))),
            genereLe = "g",
        )
        // Structure : .carte > .media > img, puis .media > a.dl, puis .infos (2e colonne).
        val iCarte = html.indexOf("<article class=\"carte\">")
        val iMedia = html.indexOf("<div class=\"media\">", iCarte)
        val iImg = html.indexOf("<img class=\"zoomable\"", iMedia)
        val iDl = html.indexOf("<a class=\"dl\"", iImg)
        val iInfos = html.indexOf("<div class=\"infos\">", iDl)
        assertTrue(iCarte in 0 until iMedia)
        assertTrue(iMedia in 0 until iImg)
        assertTrue(iImg in 0 until iDl)
        assertTrue(iDl in 0 until iInfos)
        // Le lien est fermé et .media refermé avant .infos (pas de 3e colonne dans .carte).
        val entreDlEtInfos = html.substring(iDl, iInfos)
        assertTrue(entreDlEtInfos.contains("</a>"))
        assertTrue(entreDlEtInfos.contains("</div>"))
        // Le CSS place .media en colonne et le lien aligné à gauche (pas pleine largeur).
        assertTrue(html.contains(".carte .media {"))
        assertTrue(html.contains(".carte .media img { width: 100%;"))
        assertTrue(html.contains(".carte .media .dl { align-self: flex-start; }"))
        assertTrue(html.contains("align-self: flex-start;"))
    }

    @Test
    fun renderCapture_gardeLeLienSousLImageDansLaColonne() {
        val html = RecapHtml.renderCapture(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", imageDataUri = "data:image/jpeg;base64,AAAA"),
            ))),
            genereLe = "g",
        )
        assertFalse(html.contains("<div class=\"media\">"))
        val iImg = html.indexOf("<img class=\"zoomable\"")
        val iDl = html.indexOf("<a class=\"dl\"", iImg)
        assertTrue(iImg >= 0 && iDl > iImg)
    }

    @Test
    fun laBarreProposeLeTelechargementDeToutesLesImagesDuGroupe() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", imageDataUri = "data:image/jpeg;base64,AA"),
                HtmlCapture("b.jpg", imageDataUri = "data:image/jpeg;base64,BB"),
                HtmlCapture("texte_seul.jpg"),
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("sTout(this)"))
        assertTrue(html.contains("Télécharger les 2 image(s) (ZIP)"))
        assertTrue(html.contains("data-zip=\"x\""))
    }

    @Test
    fun leScriptConstruitUnSeulZipSansBoucleDeTelechargement() {
        val html = RecapHtml.render(
            titre = "Décembre 2026",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("2026-12-18_CHU.jpg", imageDataUri = "data:image/jpeg;base64,AA"),
                HtmlCapture("2026-12-19_ESSO.jpg", imageDataUri = "data:image/jpeg;base64,BB"),
            ))),
            genereLe = "g",
        )
        // Plus de téléchargement image par image (boucle setTimeout de 600 ms).
        assertFalse(html.contains("setTimeout(suivant, 600)"))
        assertFalse(html.contains("en téléchargement…"))
        // Builder ZIP en JS pur : store, CRC32, UTF-8 bit 11, en-tête local, entrée centrale, EOCD.
        assertTrue(html.contains("function zipStore"))
        assertTrue(html.contains("function crc32"))
        assertTrue(html.contains("0x04034b50"))
        assertTrue(html.contains("0x02014b50"))
        assertTrue(html.contains("0x06054b50"))
        assertTrue(html.contains("0x0800"))
        // Date/heure DOS valides dans les en-têtes (0 = 1980-00-00 invalide).
        assertTrue(html.contains("dosDate"))
        assertTrue(html.contains("dosTime"))
        assertTrue(html.contains("data-zip=\"D_cembre_2026\""))
    }

    @Test
    fun renderCapture_proposeAussiLeZip() {
        val html = RecapHtml.renderCapture(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", imageDataUri = "data:image/jpeg;base64,AA"),
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("Télécharger les 1 image(s) (ZIP)"))
        assertTrue(html.contains("function zipStore"))
    }

    @Test
    fun nomArchive_nettoieLeTitreEtGardeLeRepli() {
        assertEquals("ndf_decembre", RecapHtml.nomArchive("ndf decembre"))
        assertEquals("D_cembre_2026", RecapHtml.nomArchive("Décembre 2026"))
        assertEquals("captures", RecapHtml.nomArchive("   "))
        assertEquals("a.b-c_1", RecapHtml.nomArchive("a.b-c_1"))
    }

    @Test
    fun sansImagePasDeBarreDeTelechargement() {
        val html = RecapHtml.render(
            titre = "x",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("sans.jpg")))),
            genereLe = "g",
        )
        assertFalse(html.contains("class=\"dlbar\""))
    }

    // ------------------------------------------------------- ordre chronologique

    @Test
    fun grouperParMois_moisCroissants_etSansDateEnDernier() {
        val captures = listOf(
            HtmlCapture("dec.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(9, 0))),
            HtmlCapture("nov.jpg", fiche = fiche(date = LocalDate.of(2026, 11, 4), heure = LocalTime.of(12, 0))),
            HtmlCapture("sans.jpg", dateCapture = LocalDate.of(2026, 10, 1)),
            HtmlCapture("jan.jpg", fiche = fiche(date = LocalDate.of(2027, 1, 15), heure = LocalTime.of(8, 0))),
        )
        val mois = RecapHtml.grouperParMois(captures)
        assertEquals(listOf("Novembre 2026", "Décembre 2026", "Janvier 2027", "Sans date"), mois.map { it.libelle })
        assertEquals("nov.jpg", mois[0].captures.single().nom)
        assertEquals("dec.jpg", mois[1].captures.single().nom)
        assertEquals("jan.jpg", mois[2].captures.single().nom)
        assertEquals("sans.jpg", mois[3].captures.single().nom)
    }

    @Test
    fun grouperParMois_entreesCroissantesDansLeMois() {
        val captures = listOf(
            HtmlCapture("soir.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(19, 30))),
            HtmlCapture("matin.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(7, 45))),
            HtmlCapture("veille.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 7), heure = LocalTime.of(22, 0))),
        )
        val mois = RecapHtml.grouperParMois(captures)
        assertEquals(listOf("veille.jpg", "matin.jpg", "soir.jpg"), mois.single().captures.map { it.nom })
    }

    @Test
    fun grouperParMois_sansFiche_trieParDateDeCapture() {
        val captures = listOf(
            HtmlCapture("recent.jpg", dateCapture = LocalDate.of(2026, 12, 20)),
            HtmlCapture("ancien.jpg", dateCapture = LocalDate.of(2026, 12, 1)),
            HtmlCapture("inconnu.jpg"),
        )
        val mois = RecapHtml.grouperParMois(captures)
        assertEquals(listOf("Sans date"), mois.map { it.libelle })
        assertEquals(listOf("ancien.jpg", "recent.jpg", "inconnu.jpg"), mois.single().captures.map { it.nom })
    }

    @Test
    fun render_moisCroissantsDansLeDocument() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("dec.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8))),
                HtmlCapture("nov.jpg", fiche = fiche(date = LocalDate.of(2026, 11, 4))),
                HtmlCapture("sans.jpg"),
            ))),
            genereLe = "g",
        )
        val iNov = html.indexOf("Novembre 2026")
        val iDec = html.indexOf("Décembre 2026")
        val iSans = html.indexOf("Sans date")
        assertTrue(iNov in 0 until iDec)
        assertTrue(iDec in 0 until iSans)
        assertTrue(html.indexOf("nov.jpg") < html.indexOf("dec.jpg"))
    }

    @Test
    fun render_sansFiche_trieChronologiquementSansTitresDeMois() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("recent.jpg", dateCapture = LocalDate.of(2026, 12, 20)),
                HtmlCapture("ancien.jpg", dateCapture = LocalDate.of(2026, 12, 1)),
            ))),
            genereLe = "g",
        )
        assertTrue(html.indexOf("ancien.jpg") < html.indexOf("recent.jpg"))
        assertFalse(html.contains("Sans date"))
    }
}
