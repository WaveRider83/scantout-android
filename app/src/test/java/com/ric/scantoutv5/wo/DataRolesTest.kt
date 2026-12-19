package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Une base qui ne dit pas son nom : la table des machines s'appelle « IB » et sa colonne « Serial
 * No. ». C'est la FORME des valeurs qui doit la désigner, pas un intitulé codé en dur. Fixtures
 * inventées, aucune donnée réelle.
 */
class DataRolesTest {

    private fun champ(id: String, label: String, key: Boolean = false) =
        FieldDef(id = id, label = label, type = FieldType.TEXT, key = key)

    private val ib = TableDef(
        id = "t_ib", label = "IB", fields = listOf(
            champ("f_sn", "Serial No.", key = true),
            champ("f_mod", "Modality"),
            champ("f_prod", "Product"),
            champ("f_date", "Install Date"),
            champ("f_cust", "Customer"),
            champ("f_ver", "Current Version"),
            champ("f_cp", "Post No"),
        )
    )
    private val captures = TableDef(
        id = "t_cap", label = "Captures OCR",
        fields = listOf(champ("f_txt", "Texte OCR"), champ("f_grp", "Groupe")),
    )

    private val tables = listOf(ib, captures)

    private val rows: (String) -> List<Map<String, String>> = { id ->
        when (id) {
            "t_ib" -> listOf(
                mapOf("f_sn" to "SNAAAA0000001", "f_mod" to "USS - AGENT A", "f_prod" to "MODELE1",
                    "f_date" to "2023-12-20", "f_cust" to "CLIENT A", "f_ver" to "1.00.00.0000",
                    "f_cp" to "34500"),
                mapOf("f_sn" to "SNAAAA0000002", "f_mod" to "USS - AGENT B", "f_prod" to "MODELE2",
                    "f_date" to "2024-02-22", "f_cust" to "CLIENT B", "f_ver" to "1.00.00.0001",
                    "f_cp" to "06600"),
                mapOf("f_sn" to "SNBBBB0000003", "f_mod" to "USS - AGENT A", "f_prod" to "MODELE3",
                    "f_date" to "2022-12-20", "f_cust" to "CLIENT C", "f_ver" to "1.00.00.0002",
                    "f_cp" to "13001"),
            )
            "t_cap" -> listOf(
                mapOf("f_txt" to "texte lu", "f_grp" to "groupe A"),
                mapOf("f_txt" to "autre texte", "f_grp" to "groupe B"),
                mapOf("f_txt" to "encore", "f_grp" to "groupe C"),
            )
            else -> emptyList()
        }
    }

    @Test
    fun `la table des machines est reconnue a la forme de ses numeros`() {
        val m = DataRoles.machineTable(tables, rows)
        assertNotNull(m)
        assertEquals("t_ib", m!!.tableId)
        assertEquals("f_sn", m.fieldId)
        assertTrue(m.raison.contains("100 %"))
    }

    @Test
    fun `une colonne de dates n'est pas un numero de serie`() {
        val dates = DataRoles.rank(DataRoles.Role.MACHINE_SN, listOf(ib), rows)
        assertTrue(dates.none { it.fieldId == "f_date" })
        assertTrue(dates.none { it.fieldId == "f_cp" })
    }

    @Test
    fun `le technicien se lit dans la colonne des intervenants`() {
        val t = DataRoles.best(DataRoles.Role.TECHNICIEN, listOf(ib), rows)
        assertNotNull(t)
        assertEquals("f_mod", t!!.fieldId)
    }

    @Test
    fun `une version logicielle n'est pas un technicien`() {
        val t = DataRoles.rank(DataRoles.Role.TECHNICIEN, listOf(ib), rows)
        assertTrue(t.none { it.fieldId == "f_ver" })
    }

    @Test
    fun `les dates sont trouvees par leur forme`() {
        val d = DataRoles.best(DataRoles.Role.DATE, listOf(ib), rows)
        assertNotNull(d)
        assertEquals("f_date", d!!.fieldId)
    }
}
