package com.ric.scantoutv5

import com.ric.scantoutv5.wo.FicheMachine
import org.junit.Assert.*
import org.junit.Test

/** Valeurs d'une fiche : correspondance source → base, et mise en tête du champ principal. */
class FicheValuesTest {

    private val machine = FicheMachine(
        name = "Client A", address = "1 rue B", phone = "0102030405",
        vat = "FR123", siren = "111", siret = "222", contract = "MAINT",
        modele = "MACHINE-X", sn = "TEST123456789",
        extra = mapOf("matricule" to "MAT-9"),
    )

    @Test
    fun `les sources de la base sont resolues`() {
        assertEquals("TEST123456789", FicheValues.valueOf(machine, "sn"))
        assertEquals("MACHINE-X", FicheValues.valueOf(machine, "modele"))
        assertEquals("Client A", FicheValues.valueOf(machine, "client_nom"))
        assertEquals("MAT-9", FicheValues.valueOf(machine, "matricule"))
        assertEquals("FR123", FicheValues.valueOf(machine, "tva"))
    }

    @Test
    fun `une machine absente ne donne aucune valeur`() {
        assertNull(FicheValues.valueOf(null, "sn"))
        assertNull(FicheValues.valueOf(null, "modele"))
    }

    @Test
    fun `une valeur vide n'est pas une valeur trouvee`() {
        val vide = machine.copy(modele = "  ")
        assertNull(FicheValues.valueOf(vide, "modele"))
    }

    @Test
    fun `le champ principal passe en tete et signale s'il est trouve`() {
        val model = FicheModelStore.Model(
            "m1", "Test", FicheModelStore.KIND_GROUP,
            listOf(
                FicheModelStore.Field("client_nom", "Client", FicheModelStore.KIND_BASE),
                FicheModelStore.Field("modele", "Modèle", FicheModelStore.KIND_BASE),
                FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE),
            ),
            primary = "sn",
        )
        val v = FicheValues.resolve(model, machine)
        assertEquals("sn", v.first().source)
        assertTrue(v.first().found)
        assertTrue(FicheValues.primaryFound(model, machine))
    }

    @Test
    fun `un champ principal absent de la base est signale introuvable`() {
        val model = FicheModelStore.Model(
            "m2", "Test", FicheModelStore.KIND_GROUP,
            listOf(FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE)),
            primary = "sn",
        )
        assertFalse(FicheValues.primaryFound(model, null))
        val v = FicheValues.resolve(model, null)
        assertEquals("sn", v.first().source)
        assertFalse(v.first().found)
    }

    @Test
    fun `une note n'est jamais signalee manquante`() {
        val model = FicheModelStore.Model(
            "m3", "Test", FicheModelStore.KIND_CAPTURE,
            listOf(FicheModelStore.Field("note", "Note", FicheModelStore.KIND_NOTE)),
            primary = "note",
        )
        val v = FicheValues.resolve(model, null)
        assertTrue(v.first().found)
    }

    @Test
    fun `les champs de garantie suivent les noms du modele`() {
        val m = machine.copy(wStart = "2026-01-01", wEnd = "2029-01-01")
        assertEquals("2026-01-01", FicheValues.valueOf(m, "wty_start"))
        assertEquals("2029-01-01", FicheValues.valueOf(m, "wty_end"))
        // Anciens noms conserves pour les modeles deja enregistres.
        assertEquals("2026-01-01", FicheValues.valueOf(m, "wstart"))
    }

    @Test
    fun `un champ d'une autre table est resolu par le sn de la fiche`() {
        val tables = listOf(
            com.ric.scantoutv5.wo.TableDef(
                "t_wo", "wo",
                listOf(
                    com.ric.scantoutv5.wo.FieldDef("f_ser", "Serial No.", key = true),
                    com.ric.scantoutv5.wo.FieldDef("f_pm", "PM 2026"),
                ),
            )
        )
        val rows = mapOf(
            "t_wo" to listOf(
                com.ric.scantoutv5.wo.BaseRow(
                    "r1",
                    mapOf("f_ser" to "X11AB2CD34E", "f_pm" to "12/2026"),
                    0L, 0L,
                )
            )
        )
        val model = FicheModelStore.Model(
            "m4", "Test", FicheModelStore.KIND_GROUP,
            listOf(
                FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE),
                FicheModelStore.Field("f_pm", "PM 2026", FicheModelStore.KIND_BASE, table = "wo"),
            ),
            primary = "sn",
        )
        val v = FicheValues.resolve(model, null, "X11AB2CD34E", tables, rows)
        val pm = v.first { it.source == "f_pm" }
        assertEquals("12/2026", pm.text)
        assertTrue(pm.found)
    }

    @Test
    fun `sans sn de fiche un champ d'une autre table reste vide`() {
        val tables = listOf(
            com.ric.scantoutv5.wo.TableDef("t_wo", "wo", listOf(com.ric.scantoutv5.wo.FieldDef("f_pm", "PM 2026")))
        )
        val rows = mapOf("t_wo" to listOf(com.ric.scantoutv5.wo.BaseRow("r1", mapOf("f_pm" to "12/2026"), 0L, 0L)))
        val model = FicheModelStore.Model(
            "m5", "Test", FicheModelStore.KIND_GROUP,
            listOf(FicheModelStore.Field("f_pm", "PM 2026", FicheModelStore.KIND_BASE, table = "wo")),
            primary = "f_pm",
        )
        val v = FicheValues.resolve(model, null, null, tables, rows)
        assertNull(v.first().text)
        assertFalse(v.first().found)
    }

    @Test
    fun `un champ d'une autre table se resout aussi par l'id de la table`() {
        val tables = listOf(
            com.ric.scantoutv5.wo.TableDef("t_wo", "SEF", listOf(com.ric.scantoutv5.wo.FieldDef("f_pm", "PM 2026")))
        )
        val rows = mapOf("t_wo" to listOf(com.ric.scantoutv5.wo.BaseRow("r1", mapOf("f_pm" to "12/2026", "f_ser" to "Z22QW3ER45T"), 0L, 0L)))
        val model = FicheModelStore.Model(
            "m6", "Test", FicheModelStore.KIND_GROUP,
            listOf(FicheModelStore.Field("f_pm", "PM 2026", FicheModelStore.KIND_BASE, table = "t_wo")),
            primary = "f_pm",
        )
        assertEquals("12/2026", FicheValues.resolve(model, null, "Z22QW3ER45T", tables, rows).first().text)
    }
}
