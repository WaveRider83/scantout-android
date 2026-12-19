package com.ric.scantoutv5

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * La règle qui autorise l'écriture d'un sous-numéro (sonde, accessoire…) dans la base est un
 * RÉGLAGE, pas une constante du code : elle vit dans le modèle de fiche et doit survivre à un
 * enregistrement/relecture. Sans règle, rien n'est proposé.
 */
class FicheSubRuleTest {

    private fun model(sub: FicheModelStore.SubRule?) = FicheModelStore.Model(
        "m1", "Fiche groupe", FicheModelStore.KIND_GROUP,
        listOf(FicheModelStore.Field("sn", "SN", FicheModelStore.KIND_BASE)),
        sub = sub,
    )

    @Test
    fun `le remplissage champ par champ est conserve dans le modele`() {
        val f = File.createTempFile("models", ".json").apply { deleteOnExit() }
        val rule = FicheModelStore.SubRule(
            "t_x",
            linkedMapOf(
                "Code(s) produit (GTIN)" to FicheModelStore.SRC_GTIN,
                "SN sonde" to FicheModelStore.SRC_SN,
                "SN wo" to FicheModelStore.SRC_MACHINE,
                "Modèle" to FicheModelStore.SRC_MODEL,
            ),
        )
        FicheModelStore.save(f, listOf(model(rule)))
        val back = FicheModelStore.load(f)["m1"] ?: error("modèle perdu")
        assertEquals(rule.fill, back.sub?.fill)
        assertEquals("SN sonde", back.sub?.fieldOf(FicheModelStore.SRC_SN))
        assertEquals("SN wo", back.sub?.machineField)
    }

    @Test
    fun `une ancienne regle id machine est relue comme un remplissage`() {
        val f = File.createTempFile("models", ".json").apply { deleteOnExit() }
        f.writeText(
            """{"m1":{"name":"G","kind":"groupe","fields":[],"sub":{"table":"t_x","id":"GTIN","machine":"SN","ref":"Réf"}}}""",
        )
        val sub = FicheModelStore.load(f)["m1"]?.sub ?: error("règle perdue")
        assertEquals("GTIN", sub.idField)
        assertEquals("SN", sub.machineField)
        assertEquals("Réf", sub.fieldOf(FicheModelStore.SRC_REF))
    }

    @Test
    fun `une regle sans machine est ignoree`() {
        val f = File.createTempFile("models", ".json").apply { deleteOnExit() }
        f.writeText("""{"m1":{"name":"G","kind":"groupe","fields":[],"sub":{"table":"t_x","id":""}}}""")
        assertNull(FicheModelStore.load(f)["m1"]?.sub)
        f.writeText(
            """{"m1":{"name":"G","kind":"groupe","fields":[],"sub":{"table":"t_x","fill":{"GTIN":"gtin"}}}}""",
        )
        assertNull(FicheModelStore.load(f)["m1"]?.sub)
    }

    @Test
    fun `le GTIN de l'etiquette identifie la sonde, sinon son propre numero`() {
        // Fixtures neutres : GTIN fictif à clé de contrôle valide, numéro de série inventé.
        val qr = "010123456789012821SNTESTFIXTURE01 SN SNTESTFIXTURE01"
        assertEquals("01234567890128", SubStore.identOf("SNTESTFIXTURE01", qr))
        assertEquals("SNTESTFIXTURE01", SubStore.identOf("SNTESTFIXTURE01", null))
        // Un numéro de série lisible ne doit pas être pris pour un GTIN.
        assertEquals("SNTESTFIXTURE01", SubStore.identOf("SNTESTFIXTURE01", "SN SNTESTFIXTURE01"))
        // Clé de contrôle fausse : ce n'est pas un GTIN.
        assertEquals("SNTESTFIXTURE01", SubStore.identOf("SNTESTFIXTURE01", "0101234567890123"))
    }

    @Test
    fun `le numero de serie de la sonde vient du 21 du QR`() {
        val qr = "SNTESTFIXTURE01 2025-02-14 REFT-0000AAA/WR 010123456789012821SNTESTFIXTURE01"
        assertEquals("SNTESTFIXTURE01", SubStore.snOf("SNTESTFIXTURE01", qr))
        // Lu ailleurs, sans le numéro dans son texte : l'identifiant 21 le porte.
        assertEquals("SNTESTFIXTURE01", SubStore.snOf("AUTRE", qr))
        // Un 21 suivi de chiffres seulement ne fait pas un numéro de série.
        assertEquals("AUTRE", SubStore.snOf("AUTRE", "0121234567890128"))
    }

    @Test
    fun `sans regle aucun enregistrement n'est propose ni ecrit`() {
        val f = File.createTempFile("models", ".json").apply { deleteOnExit() }
        FicheModelStore.save(f, listOf(model(null)))
        assertNull(FicheModelStore.load(f)["m1"]?.sub)
    }

    @Test
    fun `l'etiquette donne reference et date, le modele vient du voisin`() {
        val qr = "SNTESTFIXTURE01 2025-02-14 REFT-0000AAA/WR 010123456789012821SNTESTFIXTURE01"
        assertEquals("REFT-0000AAA/WR", SubStore.refOf(qr))
        assertEquals("14/02/2025", SubStore.dateOf(qr))
        assertNull(SubStore.dateOf("SNTESTFIXTURE01"))
        // Un écran de réglages n'est pas un modèle ; un jeton court en est un.
        assertEquals("MODELE-1A", SubStore.modelOf(listOf("Version 1.00.00a.0000", "MODELE-1A")))
        assertNull(SubStore.modelOf(listOf("Version 1.00.00a.0000", "File d'attente Envoyer")))
    }
}
