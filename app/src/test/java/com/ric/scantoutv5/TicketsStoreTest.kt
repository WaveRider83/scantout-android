package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.StatutFiche
import com.ric.scantoutv5.receipt.TicketChamp
import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.TicketsTva
import com.ric.scantoutv5.receipt.totauxTickets
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime

/**
 * Verrouille le store NDF : contrat atomique (bak → tmp → rename), tolérance à la corruption,
 * hooks renommage/suppression au niveau du cœur [TicketsStore.readFile]/[TicketsStore.writeFile],
 * et les totaux purs.
 *
 * Le cœur travaille sur un [File], sans `Context` : ces tests tournent en JVM pure.
 */
class TicketsStoreTest {

    private val dir: File = Files.createTempDirectory("tickets-store-test").toFile()
    private val file = File(dir, TicketsStore.FILE_NAME)

    @After
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun fiche(lieu: String = "Esso La Ciotat", ttc: Double? = 42.10, carte: Boolean? = true) = TicketFiche(
        date = LocalDate.of(2026, 12, 10),
        heure = LocalTime.of(14, 32),
        lieu = lieu,
        ville = "La Ciotat",
        type = "Carburant",
        ttc = ttc,
        tvaParTaux = listOf(TicketsTva(20.0, 7.02), TicketsTva(5.5, 0.0)),
        carte = carte,
        refExterne = "TX-9912",
        noteAnomalie = "TVA 5,5 incohérente",
        champs = listOf(TicketChamp("immatriculation", "AB-123-CD"), TicketChamp(null, "péage A50")),
        link = "reserve://future",
    )

    // ---- lecture / écriture ---------------------------------------------------------------

    @Test
    fun fichierAbsent_retourneMapVide() {
        assertTrue(TicketsStore.readFile(file).isEmpty())
    }

    @Test
    fun allerRetour_conserveTousLesChamps() {
        val f = fiche()
        TicketsStore.writeFile(file, mapOf("2026-12-10_ESSO LA CIOTAT.jpg" to f))
        val relu = TicketsStore.readFile(file)
        assertEquals(setOf("2026-12-10_ESSO LA CIOTAT.jpg"), relu.keys)
        assertEquals(f, relu["2026-12-10_ESSO LA CIOTAT.jpg"])
    }

    @Test
    fun champsVides_ne_sont_pas_ecrits_mais_relus_a_null() {
        val minimal = TicketFiche(ttc = 10.0)
        TicketsStore.writeFile(file, mapOf("a.jpg" to minimal))
        val raw = JSONObject(file.readText()).getJSONObject("tickets").getJSONObject("a.jpg")
        assertFalse(raw.has("lieu"))
        assertFalse(raw.has("carte"))
        assertFalse(raw.has("champs"))
        val relu = TicketsStore.readFile(file)["a.jpg"]!!
        assertNull(relu.lieu)
        assertNull(relu.carte)
        assertTrue(relu.champs.isEmpty())
    }

    @Test
    fun carteFalse_est_persistee_distinctement_de_null() {
        TicketsStore.writeFile(file, mapOf("esp.jpg" to fiche(carte = false), "inc.jpg" to fiche(carte = null)))
        val relu = TicketsStore.readFile(file)
        assertEquals(false, relu["esp.jpg"]!!.carte)
        assertNull(relu["inc.jpg"]!!.carte)
    }

    // ---- contrat atomique ----------------------------------------------------------------

    @Test
    fun ecrasement_laisseUnBakAvecEtatPrecedent() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche(lieu = "Avant")))
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche(lieu = "Après"), "b.jpg" to fiche()))
        val bak = File(dir, "${TicketsStore.FILE_NAME}.bak")
        assertTrue("le .bak doit exister", bak.isFile)
        val ancien = JSONObject(bak.readText()).getJSONObject("tickets")
        assertEquals(setOf("a.jpg"), ancien.keys().asSequence().toSet())
        assertEquals("Avant", ancien.getJSONObject("a.jpg").getString("lieu"))
        // l'état courant, lui, est bien le nouveau
        assertEquals(setOf("a.jpg", "b.jpg"), TicketsStore.readFile(file).keys)
    }

    @Test
    fun ecriture_ne_laissePasDeTmpResiduel() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche()))
        assertFalse(File(dir, "${TicketsStore.FILE_NAME}.tmp").exists())
    }

    @Test
    fun fichierIllisible_estConserveEnCorruptEtLectureVide() {
        file.writeText("{ ceci n'est pas du JSON")
        val relu = TicketsStore.readFile(file)
        assertTrue(relu.isEmpty())
        val corrupts = dir.listFiles { f -> f.name.startsWith("${TicketsStore.FILE_NAME}.corrupt-") }.orEmpty()
        assertEquals("le fichier illisible doit être copié, jamais perdu", 1, corrupts.size)
        assertEquals("{ ceci n'est pas du JSON", corrupts[0].readText())
    }

    @Test
    fun ficheIllisible_estIgnoree_sansPerdreLesAutres() {
        file.writeText(
            """
            {"version":1,"tickets":{
              "bon.jpg":{"lieu":"Esso","ttc":12.5},
              "casse.jpg":{"date":"pas-une-date","ttc":"oups"},
              "tvaCasse.jpg":{"tvaParTaux":[{"montant":3.0},{"taux":20,"montant":1.0}]}
            }}
            """.trimIndent()
        )
        val relu = TicketsStore.readFile(file)
        assertEquals(setOf("bon.jpg", "casse.jpg", "tvaCasse.jpg"), relu.keys)
        assertEquals("Esso", relu["bon.jpg"]!!.lieu)
        assertNull("date invalide ignorée", relu["casse.jpg"]!!.date)
        assertEquals("une ligne TVA sans taux est ignorée", 1, relu["tvaCasse.jpg"]!!.tvaParTaux.size)
    }

    @Test
    fun racineSansTickets_retourneVide() {
        file.writeText("""{"version":1}""")
        assertTrue(TicketsStore.readFile(file).isEmpty())
    }

    // ---- hooks : renommage / suppression -------------------------------------------------

    @Test
    fun renameKey_deplaceLaFicheEtLibereLAncienneCle() {
        TicketsStore.writeFile(file, mapOf("2026-12-10_ESSO.jpg" to fiche(), "autre.jpg" to fiche(lieu = "Parking")))
        assertTrue(TicketsStore.renameKey(file, "2026-12-10_ESSO.jpg", "2026-12-10_ESSO LA CIOTAT.jpg"))
        val relu = TicketsStore.readFile(file)
        assertFalse(relu.containsKey("2026-12-10_ESSO.jpg"))
        assertEquals("Esso La Ciotat", relu["2026-12-10_ESSO LA CIOTAT.jpg"]!!.lieu)
        assertEquals(setOf("2026-12-10_ESSO LA CIOTAT.jpg", "autre.jpg"), relu.keys)
    }

    @Test
    fun renameKey_sansFiche_estUnNoop() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche()))
        assertFalse(TicketsStore.renameKey(file, "inconnu.jpg", "b.jpg"))
        assertEquals(setOf("a.jpg"), TicketsStore.readFile(file).keys)
    }

    @Test
    fun renameKey_memeNom_estUnNoop() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche()))
        assertFalse(TicketsStore.renameKey(file, "a.jpg", "a.jpg"))
    }

    @Test
    fun remove_neSupprimeQueLaCleVisee() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche(), "b.jpg" to fiche()))
        assertTrue(TicketsStore.remove(file, "a.jpg"))
        assertFalse(TicketsStore.remove(file, "a.jpg"))
        assertEquals(setOf("b.jpg"), TicketsStore.readFile(file).keys)
    }

    // ---- totaux purs ---------------------------------------------------------------------

    @Test
    fun totaux_sommentTtcTvaParTauxEtPaiement() {
        val t = totauxTickets(
            listOf(
                TicketFiche(ttc = 10.0, carte = true, tvaParTaux = listOf(TicketsTva(20.0, 1.67))),
                TicketFiche(ttc = 5.5, carte = false, tvaParTaux = listOf(TicketsTva(10.0, 0.5), TicketsTva(20.0, 0.33))),
                TicketFiche(ttc = null, carte = true, tvaParTaux = listOf(TicketsTva(20.0))), // TVA sans montant
            )
        )
        assertEquals(3, t.nb)
        assertEquals(15.5, t.ttc, 1e-9)
        assertEquals(2.5, t.tva, 1e-9)
        assertEquals(2.0, t.tvaParTaux.getValue(20.0), 1e-9)
        assertEquals(0.5, t.tvaParTaux.getValue(10.0), 1e-9)
        assertEquals(10.0, t.carte, 1e-9)
        assertEquals(5.5, t.horsCarte, 1e-9)
        assertEquals(1, t.sansMontant)
    }

    @Test
    fun totaux_arrondissentAuCentime() {
        val t = totauxTickets(List(3) { TicketFiche(ttc = 0.1, tvaParTaux = listOf(TicketsTva(20.0, 0.1))) })
        assertEquals(0.3, t.ttc, 1e-9)
        assertEquals(0.3, t.tva, 1e-9)
    }

    @Test
    fun totaux_listeVide_estNeutre() {
        val t = totauxTickets(emptyList())
        assertEquals(0, t.nb)
        assertEquals(0.0, t.ttc, 1e-9)
        assertEquals(0.0, t.tva, 1e-9)
        assertTrue(t.tvaParTaux.isEmpty())
        assertEquals(0, t.sansMontant)
    }

    // ---- tolérance aux nombres non finis (revue round 1) ---------------------------------

    @Test
    fun champNumeriqueCorrompu_devientNull_etLeStoreResteEcrivable() {
        file.writeText(
            """{"version":1,"tickets":{"casse.jpg":{"ttc":"oups","tvaParTaux":[{"taux":"x","montant":"y"},{"taux":20,"montant":1.5}]}}}"""
        )
        val relu = TicketsStore.readFile(file)
        assertNull("ttc non numérique → null", relu["casse.jpg"]!!.ttc)
        assertEquals("ligne TVA au taux non numérique ignorée", 1, relu["casse.jpg"]!!.tvaParTaux.size)
        assertEquals(20.0, relu["casse.jpg"]!!.tvaParTaux[0].taux, 1e-9)

        // Le défaut corrigé : une fiche corrompue bloquait tout put ultérieur (JSONException).
        TicketsStore.put(file, "sain.jpg", fiche(lieu = "Sain"))
        val apres = TicketsStore.readFile(file)
        assertTrue("un put postérieur à une fiche corrompue doit passer", apres.containsKey("sain.jpg"))
        assertEquals(setOf("casse.jpg", "sain.jpg"), apres.keys)
    }

    @Test
    fun nanProgrammatique_nestPasEcrit_etNeCassePasLEcriture() {
        // Une fiche construite en code avec NaN ne doit ni lever ni écrire un nombre interdit.
        TicketsStore.writeFile(file, mapOf("x.jpg" to TicketFiche(ttc = Double.NaN)))
        val raw = JSONObject(file.readText()).getJSONObject("tickets").getJSONObject("x.jpg")
        assertFalse("NaN ne doit pas être écrit", raw.has("ttc"))
        assertNull(TicketsStore.readFile(file)["x.jpg"]!!.ttc)
    }

    @Test
    fun totaux_ignorentLesValeursNonFinies() {
        val t = totauxTickets(
            listOf(
                TicketFiche(ttc = Double.NaN, carte = true),
                TicketFiche(ttc = 5.0, tvaParTaux = listOf(TicketsTva(20.0, Double.NaN), TicketsTva(Double.NaN, 1.0))),
            )
        )
        assertEquals(2, t.nb)
        assertEquals(5.0, t.ttc, 1e-9)
        assertEquals(0.0, t.tva, 1e-9)
        assertEquals("le NaN TTC compte comme sans montant", 1, t.sansMontant)
    }

    // ---- hook « Effacer l'historique » (revue round 1) -----------------------------------

    @Test
    fun deleteAll_purgeAussiLesFiches() {
        // arborescence factice identique à filesDir : scans/, scans_opt/, tickets.json
        val scans = File(dir, "scans").apply { mkdirs() }
        File(scans, "a.jpg").writeText("img")
        val opt = File(dir, "scans_opt").apply { mkdirs() }
        File(opt, "a.jpg").writeText("img")
        TicketsStore.writeFile(File(dir, TicketsStore.FILE_NAME), mapOf("a.jpg" to fiche()))

        CapturesStore.deleteAll(dir)

        assertEquals("les scans sont supprimés", 0, scans.listFiles()!!.size)
        assertEquals("les dérivés sont supprimés", 0, opt.listFiles()!!.size)
        assertTrue(
            "les fiches doivent être purgées avec l'historique",
            TicketsStore.readFile(File(dir, TicketsStore.FILE_NAME)).isEmpty(),
        )
    }

    // ---- statut « en cours » → « dispo » (création automatique, décision Ric 10/12) ---------

    @Test
    fun statutEnCours_persiste_etDispoResteImplicite() {
        val enCours = fiche().copy(statut = StatutFiche.EN_COURS)
        TicketsStore.writeFile(file, mapOf("enCours.jpg" to enCours, "dispo.jpg" to fiche()))
        val raw = JSONObject(file.readText()).getJSONObject("tickets")
        assertEquals("EN_COURS", raw.getJSONObject("enCours.jpg").getString("statut"))
        assertFalse("le statut par défaut n'est pas écrit", raw.getJSONObject("dispo.jpg").has("statut"))
        val relu = TicketsStore.readFile(file)
        assertEquals(StatutFiche.EN_COURS, relu["enCours.jpg"]!!.statut)
        assertEquals(StatutFiche.DISPO, relu["dispo.jpg"]!!.statut)
        assertEquals("le reste de la fiche survit au statut", enCours, relu["enCours.jpg"])
    }

    @Test
    fun fichierSansStatut_ouStatutInconnu_reluCommeDispo() {
        // Fichier écrit avant l'arrivée du statut, puis valeur inconnue (version future) : on ne
        // transforme jamais une fiche lisible en brouillon.
        file.writeText(
            """{"version":1,"tickets":{"ancien.jpg":{"lieu":"Esso","ttc":12.5},"futur.jpg":{"statut":"ARCHIVE"}}}""".trimIndent()
        )
        val relu = TicketsStore.readFile(file)
        assertEquals(StatutFiche.DISPO, relu["ancien.jpg"]!!.statut)
        assertEquals(StatutFiche.DISPO, relu["futur.jpg"]!!.statut)
    }

    @Test
    fun marquerDispo_passeUneFicheEnCoursADispo() {
        TicketsStore.writeFile(file, mapOf("a.jpg" to fiche().copy(statut = StatutFiche.EN_COURS), "b.jpg" to fiche()))
        assertTrue(TicketsStore.marquerDispo(file, "a.jpg"))
        val relu = TicketsStore.readFile(file)
        assertEquals(StatutFiche.DISPO, relu["a.jpg"]!!.statut)
        assertEquals("les autres fiches ne bougent pas", StatutFiche.DISPO, relu["b.jpg"]!!.statut)
        // Idempotent : re-marquer une fiche déjà dispo renvoie true sans rien casser.
        assertTrue(TicketsStore.marquerDispo(file, "a.jpg"))
    }

    @Test
    fun marquerDispo_sansFiche_nEcritRien() {
        assertFalse(TicketsStore.marquerDispo(file, "inconnu.jpg"))
        assertFalse("aucun fichier ne doit être créé pour un marquage sans fiche", file.exists())
    }
}
