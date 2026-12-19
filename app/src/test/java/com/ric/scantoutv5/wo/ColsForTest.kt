package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Les colonnes de la fiche machine sont retrouvées par leur INTITULÉ, sur la table réellement
 * présente : aucun identifiant de champ n'est écrit dans le code. Une base recréée change les
 * identifiants, jamais les intitulés.
 */
class ColsForTest {

    private fun champ(id: String, label: String, key: Boolean = false) =
        FieldDef(id = id, label = label, type = FieldType.TEXT, key = key)

    private fun table(vararg champs: FieldDef) = TableDef(id = "t_x", label = "Machines", fields = champs.toList())

    @Test
    fun `des intitules anglais donnent les bons roles`() {
        val c = FichesMachines.colsFor(table(
            champ("a1", "Serial No.", key = true),
            champ("b2", "Customer"),
            champ("c3", "telephone"),
            champ("d4", "mail"),
            champ("e5", "Wty Start"),
            champ("f6", "Wty End"),
            champ("g7", "Post No"),
            champ("h8", "City"),
        ))
        assertEquals("a1", c[FichesMachines.Col.SN])
        assertEquals("b2", c[FichesMachines.Col.NAME])
        assertEquals("c3", c[FichesMachines.Col.PHONE])
        assertEquals("d4", c[FichesMachines.Col.EMAIL])
        assertEquals("e5", c[FichesMachines.Col.WSTART])
        assertEquals("f6", c[FichesMachines.Col.WEND])
        assertEquals("g7", c[FichesMachines.Col.POSTNO])
        assertEquals("h8", c[FichesMachines.Col.CITY])
    }

    @Test
    fun `des intitules francais donnent les bons roles, accents compris`() {
        val c = FichesMachines.colsFor(table(
            champ("x1", "N° de série", key = true),
            champ("x2", "Client"),
            champ("x3", "Téléphone"),
            champ("x4", "Contrat"),
            champ("x5", "Ville"),
            champ("x6", "Code postal"),
            champ("x7", "Adresse"),
        ))
        assertEquals("x1", c[FichesMachines.Col.SN])
        assertEquals("x2", c[FichesMachines.Col.NAME])
        assertEquals("x3", c[FichesMachines.Col.PHONE])
        assertEquals("x4", c[FichesMachines.Col.CONTRACT])
        assertEquals("x6", c[FichesMachines.Col.CP])
        assertEquals("x5", c[FichesMachines.Col.CITY])
        assertEquals("x7", c[FichesMachines.Col.ADDRLINE])
    }

    @Test
    fun `un champ ne prend qu'un seul role et une colonne absente reste vide`() {
        val c = FichesMachines.colsFor(table(
            champ("s1", "Serial No.", key = true),
            champ("n1", "Customer name"),
        ))
        // Deux rôles différents ne peuvent pas retomber sur le même champ.
        assertEquals("n1", c[FichesMachines.Col.NAME])
        // Rien à voir avec une adresse : la colonne reste vide plutôt que d'être mal remplie.
        assertEquals("", c[FichesMachines.Col.CITY])
        assertEquals(false, c.has(FichesMachines.Col.VAT))
    }
}
