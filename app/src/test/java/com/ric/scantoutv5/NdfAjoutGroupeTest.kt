package com.ric.scantoutv5

import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.StatutFiche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Verrouille l'ajout d'une capture dans un groupe NDF (décision Ric 21/12/2026) :
 * - la coche NDF vaut demande explicite d'analyse : `analyseAutoAutorisee(estNdf = true, OFF)` = true,
 *   hors NDF le gate OFF est inchangé ;
 * - `planNdf` (cœur du chemin NDF) : sans fiche ⇒ fiche `EN_COURS` + nom `AAAA-MM-JJ_VILLE`
 *   (date du ticket sinon date photo, refAuto) même si le classifieur dit « pas un ticket » ;
 *   refusée (`REFUS`) ou fiche existante ⇒ inchangée ; hors NDF ⇒ rien de plus qu'aujourd'hui ;
 * - `GroupsStore.addPageCore` (cœur de `addPage`) : déclenche l'analyse **après** la persistance
 *   pour un groupe NDF ou hérité, jamais hors NDF — point unique de tous les chemins d'ajout.
 *
 * JVM pure : aucun Android, aucune I/O.
 */
class NdfAjoutGroupeTest {

    /** Ticket parking « CHU P7 » réel (classifieur négatif, date du ticket lisible). */
    private val parking = listOf(
        "Nimes CHU P7",
        "ENTREE LE 18/12/26 A 08:43",
        "EQUIPEMENT: E2P7 N:2",
        "TICKET ID :57942",
    ).joinToString("\n")

    private val parkingSansDate = "Nimes CHU P7\nEQUIPEMENT: E2P7 N:2\nTICKET ID :57942"

    /** Facture : classifieur positif, hors groupe NDF elle crée sa fiche sans être renommée. */
    private val facture = "FACTURE N° 2026-041\nDate 12/03/2026\nTOTAL TTC 120,00"

    private fun groupe(
        id: String,
        pages: List<String> = emptyList(),
        parentId: String? = null,
        ndf: Boolean = false,
    ) = CaptureGroup(id = id, name = "G-$id", createdAt = 1L, pages = pages, parentId = parentId, ndf = ndf)

    // ------------------------------------------------------------------ gate

    @Test
    fun gateOff_groupeNdf_autorise_analyse_horsNdf_coupe() {
        assertTrue(NdfAuto.analyseAutoAutorisee(estNdf = true, docDetectMode = Settings.DOC_DETECT_OFF))
        assertFalse(NdfAuto.analyseAutoAutorisee(estNdf = false, docDetectMode = Settings.DOC_DETECT_OFF))
        assertTrue(NdfAuto.analyseAutoAutorisee(estNdf = false, docDetectMode = Settings.DOC_DETECT_OPENCV))
        assertTrue(NdfAuto.analyseAutoAutorisee(estNdf = true, docDetectMode = Settings.DOC_DETECT_MLKIT))
        // Variante de compatibilité hors NDF : inchangée.
        assertFalse(NdfAuto.analyseAutoAutorisee(Settings.DOC_DETECT_OFF))
    }

    // ------------------------------------------------------------ planNdf

    @Test
    fun ajoutGroupeNdf_sansFiche_creeFicheEnCoursEtNomAutoNdf() {
        val plan = NdfAuto.planNdf(
            captureName = "scan_1766000000.jpg",
            texte = parking,
            datePhoto = LocalDate.of(2026, 12, 21),
            estNdf = true,
            ficheExistante = false,
            refuse = false,
            refAuto = { d, _ -> if (d != null) "WO-2026-12" else null },
        )
        assertNotNull(plan)
        val fiche = plan!!.fiche
        assertEquals(StatutFiche.EN_COURS, fiche.statut)
        // Date du ticket prioritaire sur la date photo (21/12).
        assertEquals(LocalDate.of(2026, 12, 18), fiche.date)
        assertEquals("WO-2026-12", fiche.refExterne)
        assertEquals("2026-12-18_CHU", plan.nomBase)
        assertTrue(NdfName.estNomNdf("${plan.nomBase}.jpg"))
    }

    @Test
    fun ajoutGroupeNdf_ticketSansDate_repliDatePhotoPourFicheEtNom() {
        val plan = NdfAuto.planNdf(
            captureName = "scan_1766000001.jpg",
            texte = parkingSansDate,
            datePhoto = LocalDate.of(2026, 12, 21),
            estNdf = true,
            ficheExistante = false,
            refuse = false,
            refAuto = { _, _ -> null },
        )
        assertNotNull(plan)
        assertEquals(LocalDate.of(2026, 12, 21), plan!!.fiche.date)
        assertEquals("2026-12-21_CHU", plan.nomBase)
    }

    @Test
    fun ajoutGroupeNdf_ocrVide_ficheVideAccepteeAvecDatePhoto() {
        // Échec OCR dans un groupe NDF : fiche vide acceptée (pas de nom sans lieu).
        val plan = NdfAuto.planNdf(
            captureName = "scan_1766000002.jpg",
            texte = "",
            datePhoto = LocalDate.of(2026, 12, 21),
            estNdf = true,
            ficheExistante = false,
            refuse = false,
            refAuto = { _, _ -> null },
        )
        assertNotNull(plan)
        assertEquals(StatutFiche.EN_COURS, plan!!.fiche.statut)
        assertEquals(LocalDate.of(2026, 12, 21), plan.fiche.date)
        assertNull(plan.nomBase)
    }

    @Test
    fun ajoutGroupeNdf_refuseeOuFicheExistante_inchangee() {
        assertNull(
            NdfAuto.planNdf(
                captureName = "scan_3.jpg", texte = parking, datePhoto = LocalDate.of(2026, 12, 21),
                estNdf = true, ficheExistante = false, refuse = true, refAuto = { _, _ -> null },
            ),
        )
        assertNull(
            NdfAuto.planNdf(
                captureName = "scan_3.jpg", texte = parking, datePhoto = LocalDate.of(2026, 12, 21),
                estNdf = true, ficheExistante = true, refuse = false, refAuto = { _, _ -> null },
            ),
        )
    }

    @Test
    fun horsGroupeNdf_rienDePlus_etJamaisDeRenommageNdf() {
        // Classifieur négatif hors groupe NDF : aucune fiche, aucun nom.
        assertNull(
            NdfAuto.planNdf(
                captureName = "scan_4.jpg", texte = parking, datePhoto = LocalDate.of(2026, 12, 21),
                estNdf = false, ficheExistante = false, refuse = false, refAuto = { _, _ -> null },
            ),
        )
        // Classifieur positif hors groupe NDF : fiche comme aujourd'hui, pas de renommage NDF.
        val plan = NdfAuto.planNdf(
            captureName = "scan_5.jpg", texte = facture, datePhoto = LocalDate.of(2026, 12, 21),
            estNdf = false, ficheExistante = false, refuse = false, refAuto = { _, _ -> null },
        )
        assertNotNull(plan)
        assertEquals(StatutFiche.EN_COURS, plan!!.fiche.statut)
        assertNull(plan.nomBase)
    }

    @Test
    fun nomManuel_jamaisRenommeAuRattrapage_maisNouvelleCaptureRenommee() {
        val date = LocalDate.of(2026, 12, 21)
        // Rattrapage (nomsAutoSeuls = true) : un nom manuel reste intact.
        assertNull(NdfAuto.nomAutoNdf("Facture EDF.jpg", parking, date, null, emptySet(), nomsAutoSeuls = true))
        // Nouvelle capture dans le groupe NDF (nomsAutoSeuls = false) : nom auto NDF posé.
        assertEquals(
            "2026-12-18_CHU",
            NdfAuto.nomAutoNdf("Facture EDF.jpg", parking, date, null, emptySet(), nomsAutoSeuls = false),
        )
        // Nom déjà au format : jamais retouché.
        assertNull(
            NdfAuto.nomAutoNdf("2026-12-18_CHU.jpg", parking, date, null, emptySet(), nomsAutoSeuls = false),
        )
        // Collision : suffixe _2.
        assertEquals(
            "2026-12-18_CHU_2",
            NdfAuto.nomAutoNdf("scan_6.jpg", parking, date, null, setOf("2026-12-18_CHU"), nomsAutoSeuls = false),
        )
    }

    // ------------------------------------------------------- addPageCore

    @Test
    fun addPage_groupeNdf_declencheAnalyseApresPersistance() {
        val groups = listOf(
            groupe("ndf", ndf = true),
            groupe("autre", pages = listOf("scan_1.jpg")),
        )
        val events = mutableListOf<String>()
        var persisted: List<CaptureGroup> = emptyList()
        val declenches = mutableListOf<Pair<String, String>>()
        GroupsStore.addPageCore(
            groups = groups,
            groupId = "ndf",
            fileName = "scan_1.jpg",
            persist = { cleaned ->
                events += "persist"
                persisted = cleaned
            },
            declencherNdf = { gid, name ->
                events += "ndf"
                declenches += gid to name
            },
        )
        // La persistance a lieu AVANT le déclenchement (le job NDF relit groups.json).
        assertEquals(listOf("persist", "ndf"), events)
        assertEquals(listOf("ndf" to "scan_1.jpg"), declenches)
        // Une page n'appartient qu'à un seul groupe : retirée de l'autre, ajoutée au groupe NDF.
        assertTrue("scan_1.jpg" in persisted.first { it.id == "ndf" }.pages)
        assertFalse("scan_1.jpg" in persisted.first { it.id == "autre" }.pages)
    }

    @Test
    fun addPage_sousGroupeNdfHerite_declencheAnalyse() {
        val groups = listOf(groupe("parent", ndf = true), groupe("enfant", parentId = "parent"))
        val declenches = mutableListOf<Pair<String, String>>()
        GroupsStore.addPageCore(
            groups = groups,
            groupId = "enfant",
            fileName = "scan_2.jpg",
            persist = {},
            declencherNdf = { gid, name -> declenches += gid to name },
        )
        assertEquals(listOf("enfant" to "scan_2.jpg"), declenches)
    }

    @Test
    fun addPage_horsGroupeNdf_neDeclencheRien() {
        val groups = listOf(groupe("autre"))
        var appele = false
        GroupsStore.addPageCore(
            groups = groups,
            groupId = "autre",
            fileName = "scan_3.jpg",
            persist = {},
            declencherNdf = { _, _ -> appele = true },
        )
        assertFalse(appele)
    }
}
