package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/**
 * Bibliothèque des rapports d'intervention WOFR : persistance JSON et liaison par date.
 * Données synthétiques : aucun contenu client réel dans le dépôt public.
 */
class WoStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val r1 = WoRapport("WOFR-00012345", "2026-12-18", "WOFR-00012345_2026-12-18.pdf", "123456")
    private val r2 = WoRapport("WOFR-00012346", "2026-12-19", "WOFR-00012346_2026-12-19.pdf", "123457")

    @Test
    fun ecriture_et_relecture_json() {
        val f = tmp.newFile("wo_reports.json")
        WoStore.writeFile(f, listOf(r1, r2))
        val relus = WoStore.readFile(f)
        assertEquals(listOf(r1, r2), relus)

        val vide = tmp.newFile("vide.json")
        assertTrue(WoStore.readFile(vide).isEmpty())
        assertTrue(WoStore.readFile(tmp.root.resolve("absent.json")).isEmpty())
    }

    @Test
    fun rapport_sans_date_ni_rapport_relu_tel_quel() {
        val f = tmp.newFile("wo_reports.json")
        val sans = WoRapport("WOFR-00012345")
        WoStore.writeFile(f, listOf(sans))
        assertEquals(listOf(sans), WoStore.readFile(f))
    }

    @Test
    fun json_corrompu_renvoie_vide_sans_lever() {
        val f = tmp.newFile("wo_reports.json")
        f.writeText("{pas du json")
        assertTrue(WoStore.readFile(f).isEmpty())
    }

    @Test
    fun heure_relue_dans_le_json_et_rapports_sans_heure_inchanges() {
        val f = tmp.newFile("wo_reports.json")
        val avecHeure = WoRapport("WOFR-00012345", "2026-12-18", "a.pdf", "123456", null, null, null, null, "11:40")
        WoStore.writeFile(f, listOf(avecHeure))
        assertEquals(listOf(avecHeure), WoStore.readFile(f))
    }

    @Test
    fun choix_du_rapport_pour_fiche_par_heure_puis_par_proximite_de_date() {
        val jour = LocalDate.of(2026, 12, 18)
        val matin = WoRapport("WOFR-00012345", "2026-12-18", "a.pdf", "1", null, null, null, null, "08:30")
        val midi = WoRapport("WOFR-00012346", "2026-12-18", "b.pdf", "2", null, null, null, null, "11:40")
        val list = listOf(matin, midi)
        // Même jour : l'heure de début la plus proche de l'heure du ticket.
        assertEquals("WOFR-00012346", WoStore.choisirPourFiche(list, jour, java.time.LocalTime.of(12, 10))?.wo)
        assertEquals("WOFR-00012345", WoStore.choisirPourFiche(list, jour, java.time.LocalTime.of(8, 0))?.wo)
        // Sans heure de ticket : premier par n° WO.
        assertEquals("WOFR-00012345", WoStore.choisirPourFiche(list, jour, null)?.wo)
        // Aucun rapport ce jour-là : le plus proche en date (à distance égale le plus récent).
        val voisins = listOf(
            WoRapport("WOFR-00012350", "2026-12-25"),
            WoRapport("WOFR-00012351", "2026-12-17"),
        )
        assertEquals("WOFR-00012351", WoStore.choisirPourFiche(voisins, jour, java.time.LocalTime.of(12, 0))?.wo)
        val egal = listOf(
            WoRapport("WOFR-00012352", "2026-12-17"),
            WoRapport("WOFR-00012353", "2026-12-19"),
        )
        assertEquals("WOFR-00012353", WoStore.choisirPourFiche(egal, jour, null)?.wo)
        // Au-delà de la fenêtre : aucun lien automatique.
        assertNull(WoStore.choisirPourFiche(listOf(WoRapport("WOFR-00012360", "2027-01-10")), jour, null))
        // Date inconnue : rien.
        assertNull(WoStore.choisirPourFiche(list, null, java.time.LocalTime.NOON))
    }

    @Test
    fun du_jour_ne_retient_que_la_date_demandee() {
        val tous = listOf(r1, r2)
        assertEquals(listOf(r1), WoStore.duJour(tous, LocalDate.of(2026, 12, 18)))
        assertTrue(WoStore.duJour(tous, LocalDate.of(2026, 12, 20)).isEmpty())
        assertTrue(WoStore.duJour(tous, null).isEmpty())
    }

    @Test
    fun ref_unique_seulement_si_un_seul_rapport_ce_jour() {
        val seul = listOf(r1)
        assertEquals("WOFR-00012345", WoStore.refUnique(seul, LocalDate.of(2026, 12, 18)))
        assertNull(WoStore.refUnique(seul, LocalDate.of(2026, 12, 19)))
        assertNull(WoStore.refUnique(seul, null))

        val deuxMemeJour = listOf(r1, r1.copy(wo = "WOFR-00012347", rapport = "123458"))
        assertNull(WoStore.refUnique(deuxMemeJour, LocalDate.of(2026, 12, 18)))
    }

    @Test
    fun candidats_du_jour_tries_par_numero_wo() {
        val r3 = r1.copy(wo = "WOFR-00012347", rapport = "123458", pdf = "WOFR-00012347_2026-12-18.pdf")
        val deux = listOf(r3, r1, r2)
        val candidats = WoStore.candidats(deux, LocalDate.of(2026, 12, 18))
        assertEquals(listOf("WOFR-00012345", "WOFR-00012347"), candidats.map { it.wo })
        assertNull(WoStore.refUnique(deux, LocalDate.of(2026, 12, 18)))
        assertTrue(WoStore.candidats(deux, LocalDate.of(2026, 12, 20)).isEmpty())
        assertTrue(WoStore.candidats(deux, null).isEmpty())
    }

    @Test
    fun rapport_pour_ref_retrouve_le_rapport_de_l_index_par_numero_wo() {
        val r3 = r1.copy(wo = "WOFR-00012347", rapport = "123458")
        val tous = listOf(r2, r3, r1)
        assertEquals("WOFR-00012345", WoStore.rapportPourRef(tous, "WOFR-00012345")?.wo)
        // casse et espaces ignorés
        assertEquals("WOFR-00012347", WoStore.rapportPourRef(tous, "  wofr-00012347 ")?.wo)
        // absent de l'index ou champ vide : aucune ligne PDF
        assertNull(WoStore.rapportPourRef(tous, "WOFR-99999999"))
        assertNull(WoStore.rapportPourRef(tous, null))
        assertNull(WoStore.rapportPourRef(tous, "   "))
        assertNull(WoStore.rapportPourRef(emptyList(), "WOFR-00012345"))
    }

    @Test
    fun ref_auto_ou_vide_reliee_mais_jamais_une_saisie_manuelle() {
        // champ vide : la résolution auto peut remplir
        assertTrue(WoStore.peutEcraserRef(null, false))
        assertTrue(WoStore.peutEcraserRef("  ", false))
        // valeur posée par l'app : elle suit la date/heure de la fiche
        assertTrue(WoStore.peutEcraserRef("WOFR-00012345", true))
        // référence saisie à la main : jamais écrasée
        assertFalse(WoStore.peutEcraserRef("WOFR-00012345", false))
        // auto avec champ vide : remplissable
        assertTrue(WoStore.peutEcraserRef(null, true))
    }

    @Test
    fun fiches_a_clotter_compte_les_fiches_sans_ref_avec_plusieurs_wo() {
        val r3 = r1.copy(wo = "WOFR-00012347", rapport = "123458", pdf = "WOFR-00012347_2026-12-18.pdf")
        val rapports = listOf(r1, r3, r2)
        val fiches = mapOf(
            "a.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 18)),
            "b.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 18), refExterne = "WOFR-00012345"),
            "c.jpg" to com.ric.scantoutv5.receipt.TicketFiche(date = LocalDate.of(2026, 12, 19)),
        )
        assertEquals(1, WoStore.fichesAClotter(fiches, rapports) { _, f -> f.date })
    }

    @Test
    fun champs_sn_source_taille_et_mtime_persistes_et_relus() {
        val f = tmp.newFile("wo_reports.json")
        val r = r1.copy(sn = "X11AB2CD34E", src = WoStore.SRC_DOSSIER, pdf = "sous/WOFR-00012345.pdf", taille = 1234L, mtime = 999L)
        WoStore.writeFile(f, listOf(r))
        assertEquals(listOf(r), WoStore.readFile(f))
    }

    @Test
    fun lecture_retrocompatible_des_anciens_enregistrements_sans_sn_ni_src_ni_taille() {
        val f = tmp.newFile("wo_reports.json")
        f.writeText(
            """{"version":1,"rapports":[{"wo":"WOFR-00012345","date":"2026-12-18","pdf":"WOFR-00012345_2026-12-18.pdf","rapport":"123456"}]}"""
        )
        val lus = WoStore.readFile(f)
        assertEquals(listOf(r1), lus)
        assertNull(lus[0].sn)
        assertNull(lus[0].src)
        assertNull(lus[0].taille)
        assertNull(lus[0].mtime)
        assertFalse(lus[0].depuisDossier)
    }

    @Test
    fun suppression_d_une_entree_ne_supprime_jamais_le_fichier_source() {
        val pdf = tmp.newFile("source.pdf").apply { writeText("%PDF-1.4") }
        val f = tmp.newFile("wo_reports.json")
        val r = r1.copy(pdf = "sous/source.pdf", src = WoStore.SRC_DOSSIER)
        WoStore.writeFile(f, listOf(r))
        val reste = WoStore.retirer(f, r.wo)
        assertTrue(reste.isEmpty())
        assertTrue(WoStore.readFile(f).isEmpty())
        assertTrue("le PDF source doit survivre", pdf.exists() && pdf.length() > 0L)
    }

    @Test
    fun rattachement_par_sn_sans_casse_ni_espaces() {
        val a = r1.copy(sn = "X11AB2CD34E", date = "2026-12-18")
        val b = r2.copy(sn = "x11ab2cd34e", date = "2026-02-01")
        val c = r2.copy(wo = "WOFR-00012348", sn = "Z22QW3ER45T", date = "2026-12-18")
        val tous = listOf(a, b, c)
        assertEquals(listOf("WOFR-00012345", "WOFR-00012346"), WoStore.rapportsPourSn(tous, " X11AB2CD34E ").map { it.wo })
        assertTrue(WoStore.rapportsPourSn(tous, "SANS-MATCH").isEmpty())
        assertNull(WoStore.choisirPourSn(tous, null, LocalDate.of(2026, 12, 18)))
    }

    @Test
    fun plusieurs_rapports_meme_sn_plus_proche_de_la_date_puis_le_plus_recent() {
        val ancien = r1.copy(wo = "WOFR-00012345", date = "2026-02-01", sn = "X11AB2CD34E")
        val proche = r2.copy(wo = "WOFR-00012346", date = "2026-12-18", sn = "X11AB2CD34E")
        val autres = r2.copy(wo = "WOFR-00012349", date = "2026-12-18", sn = "Z22QW3ER45T")
        val tous = listOf(ancien, proche, autres)
        assertEquals("WOFR-00012346", WoStore.choisirPourSn(tous, "X11AB2CD34E", LocalDate.of(2026, 12, 20))?.wo)
        assertEquals("WOFR-00012345", WoStore.choisirPourSn(tous, "X11AB2CD34E", LocalDate.of(2026, 2, 3))?.wo)
        // distance égale (10 jours de part et d'autre) → l'intervention la plus récente gagne
        val gauche = r1.copy(wo = "WOFR-00012345", date = "2026-12-05", sn = "X11AB2CD34E")
        val droite = r2.copy(wo = "WOFR-00012346", date = "2026-12-25", sn = "X11AB2CD34E")
        assertEquals("WOFR-00012346", WoStore.choisirPourSn(listOf(gauche, droite), "X11AB2CD34E", LocalDate.of(2026, 12, 15))?.wo)
        // sans date de groupe : l'intervention la plus récente
        assertEquals("WOFR-00012346", WoStore.choisirPourSn(listOf(ancien, proche), "X11AB2CD34E", null)?.wo)
    }

    @Test
    fun resolution_groupe_respecte_lien_persiste_retrait_et_auto() {
        val d1 = r1.copy(wo = "WOFR-00012345", date = "2026-12-10", sn = "X11AB2CD34E")
        val d2 = r2.copy(wo = "WOFR-00012346", date = "2026-12-20", sn = "X11AB2CD34E")
        val tous = listOf(d1, d2)

        // Lien manuel/auto existant : il fige le choix, même si un autre rapport est plus proche.
        val fige = WoStore.resoudre(tous, WoLinkStore.Link("WOFR-00012345", auto = true), "X11AB2CD34E", LocalDate.of(2026, 12, 20))
        assertEquals("WOFR-00012345", fige.rapport?.wo)
        assertFalse(fige.auto)

        // Retrait explicite (wo vide) : plus aucun rapport, jamais re-résolu.
        val retire = WoStore.resoudre(tous, WoLinkStore.Link("", auto = false), "X11AB2CD34E", LocalDate.of(2026, 12, 20))
        assertNull(retire.rapport)
        assertFalse(retire.auto)

        // Aucun lien : résolution auto par SN + date, à persister.
        val auto = WoStore.resoudre(tous, null, "X11AB2CD34E", LocalDate.of(2026, 12, 20))
        assertEquals("WOFR-00012346", auto.rapport?.wo)
        assertTrue(auto.auto)

        // Lien manuel vers un rapport disparu de l'index : on ne remplace pas en douce.
        val orphelin = WoStore.resoudre(tous, WoLinkStore.Link("WOFR-99999999", auto = false), "X11AB2CD34E", LocalDate.of(2026, 12, 20))
        assertNull(orphelin.rapport)
        assertFalse(orphelin.auto)
    }

    @Test
    fun groupe_sans_sn_rapport_unique_du_jour_rattache_automatiquement() {
        val jour = LocalDate.of(2026, 12, 18)
        val seul = r1.copy(wo = "WOFR-00012345", date = "2026-12-18", sn = null)
        val autre = r2.copy(wo = "WOFR-00012346", date = "2026-12-18", sn = null)
        val autreJour = r2.copy(wo = "WOFR-00012346", date = "2026-02-01", sn = "Z22QW3ER45T")

        // SN absent (non lu, groupe non lié) : le seul rapport WOFR du jour est retenu, auto.
        val auto = WoStore.resoudre(listOf(seul), null, null, jour)
        assertEquals("WOFR-00012345", auto.rapport?.wo)
        assertTrue(auto.auto)

        // Plusieurs rapports le même jour : aucun choix automatique.
        val plusieurs = WoStore.resoudre(listOf(seul, autre), null, null, jour)
        assertNull(plusieurs.rapport)

        // SN connu sans rapport correspondant : repli sur le rapport unique du jour.
        val repli = WoStore.resoudre(listOf(seul, autreJour), null, "SANS-MATCH", jour)
        assertEquals("WOFR-00012345", repli.rapport?.wo)
        assertTrue(repli.auto)

        // Un rapport qui matche le SN reste prioritaire sur le repli par date.
        val parSn = WoStore.resoudre(listOf(seul, autreJour), null, "Z22QW3ER45T", jour)
        assertEquals("WOFR-00012346", parSn.rapport?.wo)

        // Sans date de groupe ni SN : rien.
        assertNull(WoStore.resoudre(listOf(seul), null, null, null).rapport)
    }

    @Test
    fun lien_groupe_persiste_et_retrait_explicite() {
        val f = tmp.newFile("group_wo.json")
        var m: MutableMap<String, WoLinkStore.Link> = WoLinkStore.load(f)
        m["g1"] = WoLinkStore.Link("WOFR-00012345", auto = true)
        WoLinkStore.save(f, m)
        assertEquals("WOFR-00012345", WoLinkStore.load(f)["g1"]?.wo)
        assertEquals(true, WoLinkStore.load(f)["g1"]?.auto)
        // Retrait = entrée conservée avec wo vide (reconnue à la relecture)
        m = WoLinkStore.load(f)
        m["g1"] = WoLinkStore.Link("", auto = false)
        WoLinkStore.save(f, m)
        val relu = WoLinkStore.load(f)
        assertTrue(relu.containsKey("g1"))
        assertEquals("", relu["g1"]?.wo)
        // Fichier absent / corrompu : carte vide, jamais d'exception
        assertTrue(WoLinkStore.load(tmp.root.resolve("absent.json")).isEmpty())
        val casse = tmp.newFile("casse.json").apply { writeText("{pas du json") }
        assertTrue(WoLinkStore.load(casse).isEmpty())
    }

    @Test
    fun nom_du_pdf_worf_depuis_la_source() {
        val dossier = r1.copy(src = WoStore.SRC_DOSSIER, pdf = "2026/sous/WOFR-00012345_2026-12-18.pdf")
        assertEquals("WOFR-00012345_2026-12-18.pdf", WoStore.nomPdf(dossier))
        val app = r1.copy(pdf = "WOFR-00012345_2026-12-18.pdf")
        assertEquals("WOFR-00012345_2026-12-18.pdf", WoStore.nomPdf(app))
        assertEquals("WOFR-00012345.pdf", WoStore.nomPdf(WoRapport("WOFR-00012345")))
    }
}
