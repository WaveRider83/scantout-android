package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Export local — arborescence exportée = miroir de l'arbre des groupes, **feuilles vides comprises**
 * (décision Ric 18/12/2026 : « un groupe = un dossier, même vide »).
 *
 * Logique pure, aucun Android : `planExportTree` doit lister TOUS les groupes (avec ou sans
 * capture) dans l'ordre parents d'abord, frères par date de création.
 */
class ExportPlanTreeTest {

    private fun group(
        id: String,
        name: String,
        parent: String? = null,
        pages: List<String> = emptyList(),
        createdAt: Long = 0L,
        notes: String = "",
    ) = CaptureGroup(id = id, name = name, createdAt = createdAt, pages = pages, parentId = parent, notes = notes)

    @Test
    fun un_groupe_vide_donne_quand_meme_un_dossier() {
        val plans = planExportTree(listOf(group("a", "SITE ALPHA")))
        assertEquals(listOf("a"), plans.map { it.id })
        assertEquals(listOf(listOf("SITE ALPHA")), plans.map { it.crumbs })
        assertTrue(plans.first().isEmpty)
    }

    @Test
    fun un_parent_vide_et_son_enfant_non_vide_sont_tous_deux_dans_le_plan() {
        val plans = planExportTree(
            listOf(
                group("p", "Secteur", pages = emptyList()),
                group("c", "Client A", parent = "p", pages = listOf("scan_1.jpg")),
            )
        )
        assertEquals(listOf("p", "c"), plans.map { it.id })
        assertEquals(listOf(listOf("Secteur"), listOf("Secteur", "Client A")), plans.map { it.crumbs })
        assertTrue(plans[0].isEmpty)
        assertEquals(listOf("scan_1.jpg"), plans[1].pages)
    }

    @Test
    fun une_feuille_vide_sous_un_parent_rempli_est_presente() {
        val plans = planExportTree(
            listOf(
                group("p", "Secteur", pages = listOf("scan_1.jpg")),
                group("a", "Vide", parent = "p"),
                group("b", "Plein", parent = "p", pages = listOf("scan_2.jpg")),
            )
        )
        assertEquals(listOf("p", "a", "b"), plans.map { it.id })
        assertEquals(listOf("Secteur", "Vide"), plans[1].crumbs)
        assertTrue(plans[1].isEmpty)
        assertEquals(1, plans[2].pages.size)
    }

    @Test
    fun profondeur_illimitee_avec_chaines_de_parents_vides() {
        val plans = planExportTree(
            listOf(
                group("1", "A", pages = listOf("x.jpg")),
                group("2", "B", parent = "1"),
                group("3", "C", parent = "2"),
                group("4", "D", parent = "3"),
            )
        )
        assertEquals(listOf("1", "2", "3", "4"), plans.map { it.id })
        assertEquals(listOf("A", "B", "C", "D"), plans[3].crumbs)
        assertEquals(3, plans.count { it.isEmpty })
    }

    @Test
    fun freres_tries_par_date_de_creation() {
        val plans = planExportTree(
            listOf(
                group("late", "Tardif", createdAt = 3_000L),
                group("early", "Precoce", createdAt = 1_000L),
                group("mid", "Milieu", createdAt = 2_000L),
            )
        )
        assertEquals(listOf("early", "mid", "late"), plans.map { it.id })
    }

    @Test
    fun notes_blanches_ne_deviennent_pas_une_chaine_vide() {
        val plans = planExportTree(
            listOf(
                group("a", "A", notes = "   \n  "),
                group("b", "B", notes = "  a rappeler  "),
            )
        )
        assertNull(plans[0].notes)
        assertEquals("a rappeler", plans[1].notes)
    }

    @Test
    fun un_groupe_sans_capture_coute_un_seul_cran_de_progression() {
        val vide = planExportTree(listOf(group("a", "A"))).first()
        val plein = planExportTree(listOf(group("b", "B", pages = listOf("1.jpg", "2.jpg")))).first()
        assertEquals(1, exportPlanWeight(vide))
        assertEquals(8, exportPlanWeight(plein))
    }

    // ---- portée d'une synchro / d'une archive ----

    @Test
    fun le_sous_arbre_d_un_groupe_prend_ses_descendants_et_rien_d_autre() {
        val plans = planExportTree(
            listOf(
                group("a", "A", createdAt = 1),
                group("b", "B", parent = "a", createdAt = 2),
                group("c", "C", parent = "b", createdAt = 3),
                group("d", "D", parent = "a", createdAt = 4),
                group("e", "E", createdAt = 5),
            ),
        )
        assertEquals(listOf("a", "b", "c", "d"), subtreePlans(plans, "a").map { it.id })
        assertEquals(listOf("b", "c"), subtreePlans(plans, "b").map { it.id })
    }

    @Test
    fun une_feuille_ne_contient_qu_elle_meme() {
        val plans = planExportTree(listOf(group("a", "A"), group("b", "B", parent = "a")))
        assertEquals(listOf("b"), subtreePlans(plans, "b").map { it.id })
    }

    @Test
    fun un_identifiant_perime_ne_rend_aucun_groupe() {
        val plans = planExportTree(listOf(group("a", "A")))
        assertTrue(subtreePlans(plans, "inconnu").isEmpty())
    }

    // ---- sélection de plusieurs groupes (partage / archive) ----

    @Test
    fun une_selection_de_deux_groupes_ne_prend_que_leurs_sous_arbres() {
        val plans = planExportTree(
            listOf(
                group("a", "A", createdAt = 1),
                group("b", "B", parent = "a", createdAt = 2),
                group("c", "C", parent = "a", createdAt = 3),
                group("d", "D", createdAt = 4),
            ),
        )
        assertEquals(listOf("b"), plansFor(plans, listOf("b")).map { it.id })
        assertEquals(listOf("a", "b", "c"), plansFor(plans, listOf("a")).map { it.id })
    }

    @Test
    fun un_groupe_coche_avec_son_ancetre_ne_produit_pas_de_doublon() {
        val plans = planExportTree(
            listOf(
                group("a", "A", createdAt = 1),
                group("b", "B", parent = "a", createdAt = 2),
                group("c", "C", parent = "b", createdAt = 3),
            ),
        )
        val ids = plansFor(plans, listOf("a", "c")).map { it.id }
        assertEquals(listOf("a", "b", "c"), ids)
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun deux_racines_distinctes_sont_reunies_dans_l_ordre_du_plan() {
        val plans = planExportTree(
            listOf(
                group("a", "A", createdAt = 1),
                group("z", "Z", createdAt = 2),
                group("b", "B", parent = "a", createdAt = 3),
            ),
        )
        // « a » n'est pas coché : il n'apparaît pas comme dossier, seulement comme préfixe du
        // chemin de « b » (les dossiers d'archive sont déduits des chemins).
        assertEquals(listOf("b", "z"), plansFor(plans, listOf("z", "b")).map { it.id })
    }

    // ---- archive : le groupe coché est la racine, ses parents n'existent pas ----

    @Test
    fun un_seul_groupe_donne_son_contenu_a_la_racine_sans_dossier_a_son_nom() {
        val plans = planExportTree(
            listOf(
                group("s", "secteur A", createdAt = 1),
                group("a", "client", parent = "s", createdAt = 2),
                group("c", "etablissement", parent = "a", createdAt = 3),
                group("g", "secteur B", parent = "c", createdAt = 4),
            ),
        )
        val rel = plansRelatifs(plans, listOf("g"))
        // Ni « secteur A », ni « secteur B » : l'archive s'appelle déjà comme le groupe.
        assertEquals(listOf(emptyList<String>()), rel.map { it.crumbs })
        assertEquals(listOf("g"), rel.map { it.id })
    }

    @Test
    fun les_descendants_gardent_leur_chemin_relatif_au_groupe_coche() {
        val plans = planExportTree(
            listOf(
                group("r", "Racine", createdAt = 1),
                group("p", "Parent", parent = "r", createdAt = 2),
                group("g", "Groupe", parent = "p", createdAt = 3),
                group("e", "Enfant", parent = "g", createdAt = 4),
            ),
        )
        val rel = plansRelatifs(plans, listOf("g"))
        // Le sous-groupe garde son nom, sans le groupe coché au-dessus ni les ancêtres.
        assertEquals(listOf(emptyList<String>(), listOf("Enfant")), rel.map { it.crumbs })
        assertTrue(rel.none { it.crumbs.contains("Racine") || it.crumbs.contains("Groupe") })
    }

    @Test
    fun cocher_deux_groupes_garde_leurs_noms_a_chacun_sans_leurs_parents() {
        val plans = planExportTree(
            listOf(
                group("r", "Racine", createdAt = 1),
                group("x", "X", parent = "r", createdAt = 2),
                group("y", "Y", parent = "r", createdAt = 3),
            ),
        )
        val rel = plansRelatifs(plans, listOf("x", "y"))
        assertEquals(listOf(listOf("X"), listOf("Y")), rel.map { it.crumbs })
    }

    @Test
    fun cocher_un_parent_et_son_enfant_ne_double_pas_le_chemin() {
        val plans = planExportTree(
            listOf(
                group("r", "Racine", createdAt = 1),
                group("x", "X", parent = "r", createdAt = 2),
                group("y", "Y", parent = "x", createdAt = 3),
            ),
        )
        val rel = plansRelatifs(plans, listOf("x", "y"))
        assertEquals(listOf(listOf("X"), listOf("X", "Y")), rel.map { it.crumbs })
        assertEquals(listOf("x", "y"), rel.map { it.id })
    }

    @Test
    fun un_sous_arbre_borne_le_chemin_et_ne_confond_pas_deux_freres_de_meme_nom() {
        // Deux « B » sous deux parents différents : le sous-arbre d'un seul ne doit pas emporter
        // l'autre. Le fil d'Ariane (et non le nom) décide.
        val plans = planExportTree(
            listOf(
                group("a1", "A", createdAt = 1),
                group("a2", "Z", createdAt = 2),
                group("b1", "B", parent = "a1", createdAt = 3),
                group("b2", "B", parent = "a2", createdAt = 4),
            ),
        )
        assertEquals(listOf("b1"), subtreePlans(plans, "b1").map { it.id })
        assertEquals(listOf("Z", "B"), subtreePlans(plans, "a2").map { it.name })
    }
}
