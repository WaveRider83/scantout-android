package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Verrouille les ajouts du retour Ric du 21/12/2026 sur le récap HTML :
 * - rendu « capture » trié par date réelle lue sur le ticket (fiche), date capture en repli ;
 * - dateLabel de cellule = date du ticket si elle existe ;
 * - case « Validée » par capture dans les DEUX rendus + persistance localStorage ;
 * - statut de fiche (EN_COURS / DISPO) et champs du groupe dans le rendu NDF.
 * JVM pure : aucun Android.
 */
class RecapHtmlTriTest {

    private fun fiche(
        date: LocalDate? = LocalDate.of(2026, 11, 19),
        heure: LocalTime? = LocalTime.of(8, 43),
        lieu: String? = "CHU P7",
        ttc: Double? = 5.0,
        statut: StatutFiche = StatutFiche.EN_COURS,
    ) = TicketFiche(
        date = date, heure = heure, lieu = lieu, ville = "CHU", type = "Parking",
        ttc = ttc, tvaParTaux = listOf(TicketsTva(20.0, 0.83)), carte = true,
        refExterne = "T-001", statut = statut,
    )

    @Test
    fun trierChronologiquement_dateReelleDuTicketPuisDateCaptureEnRepli() {
        val captures = listOf(
            HtmlCapture("sans_fiche_dec.jpg", dateCapture = LocalDate.of(2026, 12, 5)),
            HtmlCapture("ticket_dec.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 18))),
            HtmlCapture("ticket_nov.jpg", fiche = fiche(date = LocalDate.of(2026, 11, 19))),
            HtmlCapture("sans_fiche_janv.jpg", dateCapture = LocalDate.of(2027, 1, 2)),
        )
        // Datées d'abord (croissant), sans date de fiche ensuite (triées par date de capture).
        assertEquals(
            listOf("ticket_nov.jpg", "ticket_dec.jpg", "sans_fiche_dec.jpg", "sans_fiche_janv.jpg"),
            RecapHtml.trierChronologiquement(captures).map { it.nom },
        )
    }

    @Test
    fun trierChronologiquement_heureDedansLeMemeJour_etSansHeureEnFin() {
        val captures = listOf(
            HtmlCapture("soir.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(19, 0))),
            HtmlCapture("sans_heure.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = null)),
            HtmlCapture("matin.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 8), heure = LocalTime.of(7, 30))),
        )
        assertEquals(
            listOf("matin.jpg", "soir.jpg", "sans_heure.jpg"),
            RecapHtml.trierChronologiquement(captures).map { it.nom },
        )
    }

    @Test
    fun renderCapture_trieParDateDuTicketEtNonParOrdreDesFichiers() {
        val html = RecapHtml.renderCapture(
            titre = "NDF",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("z_ticket_dec.jpg", fiche = fiche(date = LocalDate.of(2026, 12, 18))),
                HtmlCapture("a_ticket_nov.jpg", fiche = fiche(date = LocalDate.of(2026, 11, 19))),
            ))),
            genereLe = "g",
        )
        assertTrue(html.indexOf("a_ticket_nov.jpg") < html.indexOf("z_ticket_dec.jpg"))
    }

    @Test
    fun renderCapture_dateLabel_afficheLaDateDuTicketPasLaDateCapture() {
        val html = RecapHtml.renderCapture(
            titre = "NDF",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture(
                    nom = "scan.jpg",
                    fiche = fiche(date = LocalDate.of(2026, 11, 19)),
                    dateCapture = LocalDate.of(2026, 12, 10),
                    dateLabel = "10/12/2026",
                ),
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("<span>19/11/2026</span>"))
        assertFalse(html.contains("10/12/2026"))
    }

    @Test
    fun renderCapture_sansFiche_gardeLaDateCaptureEnRepli() {
        val html = RecapHtml.renderCapture(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("scan.jpg", dateCapture = LocalDate.of(2026, 12, 10), dateLabel = "10/12/2026"),
            ))),
            genereLe = "g",
        )
        assertTrue(html.contains("<span>10/12/2026</span>"))
    }

    @Test
    fun checkboxValidee_presenteUneFoisParCaptureDansLesDeuxRendus() {
        val captures = listOf(
            HtmlCapture("a.jpg", fiche = fiche()),
            HtmlCapture("b.jpg"),
        )
        val sections = listOf(HtmlSection("NDF", "notes", captures))
        listOf(
            RecapHtml.render("Décembre", sections, "g"),
            RecapHtml.renderCapture("Décembre", sections, "g"),
        ).forEach { html ->
            assertEquals(2, html.split("type=\"checkbox\"").size - 1)
            assertTrue(html.contains("Validée"))
            assertTrue(html.contains("class=\"validbox\""))
            assertTrue(html.contains("data-cle=\"valid_Décembre|a.jpg\""))
            assertTrue(html.contains("data-cle=\"valid_Décembre|b.jpg\""))
            assertTrue(html.contains("onchange=\"sValid(this)\""))
        }
    }

    @Test
    fun script_valide_utiliseLocalStorageAvecTryCatch() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(HtmlCapture("a.jpg")))),
            genereLe = "g",
        )
        assertTrue(html.contains("localStorage.setItem"))
        assertTrue(html.contains("localStorage.getItem"))
        assertTrue(html.contains("input.validbox"))
        assertTrue(html.contains("restaureValid"))
        assertTrue(html.contains("try { localStorage"))
        // Aucune ressource externe.
        assertFalse(html.contains("http://"))
        assertFalse(html.contains("https://"))
    }

    @Test
    fun render_afficheLeStatutDeLaFiche() {
        val htmlEnCours = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", fiche = fiche(statut = StatutFiche.EN_COURS)),
            ))),
            genereLe = "g",
        )
        assertTrue(htmlEnCours.contains("<td>Statut</td><td>EN_COURS</td>"))

        val htmlDispo = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(null, null, listOf(
                HtmlCapture("a.jpg", fiche = fiche(statut = StatutFiche.DISPO)),
            ))),
            genereLe = "g",
        )
        assertTrue(htmlDispo.contains("<td>Statut</td><td>DISPO</td>"))
    }

    @Test
    fun render_afficheLesChampsDeLaFicheDuGroupe() {
        val html = RecapHtml.render(
            titre = "t",
            sections = listOf(HtmlSection(
                titre = "NDF",
                notes = null,
                captures = listOf(HtmlCapture("a.jpg", fiche = fiche())),
                champs = listOf("Client" to "Client A", "Vide" to ""),
            )),
            genereLe = "g",
        )
        assertTrue(html.contains("class=\"groupe-fiche\""))
        assertTrue(html.contains("<b>Client</b><span>Client A</span>"))
        assertFalse(html.contains("<b>Vide</b>"))
    }
}
