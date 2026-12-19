package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Modèles de fiche : réutilisables par plusieurs machines, deux modèles de base non supprimables,
 * champs ajoutés à tout moment en piochant dans les sources existantes.
 */
class FicheModelStoreTest {

    private fun tmp(): File = File.createTempFile("fiche_models", ".json").also { it.delete() }

    @Test
    fun `les deux modeles de base existent toujours`() {
        val f = tmp()
        try {
            val m = FicheModelStore.load(f)
            assertNotNull(m[FicheModelStore.DEFAULT_GROUP_ID])
            assertNotNull(m[FicheModelStore.DEFAULT_CAPTURE_ID])
            assertEquals(FicheModelStore.KIND_GROUP, m[FicheModelStore.DEFAULT_GROUP_ID]!!.kind)
            assertEquals(FicheModelStore.KIND_CAPTURE, m[FicheModelStore.DEFAULT_CAPTURE_ID]!!.kind)
        } finally { f.delete() }
    }

    @Test
    fun `un modele supprime ne fait pas disparaitre les modeles de base`() {
        val f = tmp()
        try {
            val m = FicheModelStore.load(f)
            m.remove(FicheModelStore.DEFAULT_GROUP_ID)
            FicheModelStore.save(f, m.values)
            assertNotNull(FicheModelStore.load(f)[FicheModelStore.DEFAULT_GROUP_ID])
        } finally { f.delete() }
    }

    @Test
    fun `un champ ajoute se relit`() {
        val f = tmp()
        try {
            val m = FicheModelStore.load(f)
            val base = m[FicheModelStore.DEFAULT_CAPTURE_ID]!!
            val next = base.copy(fields = base.fields + FicheModelStore.Field("modele", "Modèle", FicheModelStore.KIND_BASE))
            m[base.id] = next
            FicheModelStore.save(f, m.values)
            val relu = FicheModelStore.load(f)[base.id]!!
            assertTrue(relu.fields.any { it.source == "modele" })
        } finally { f.delete() }
    }

    @Test
    fun `un champ deja present n'est pas ajoute deux fois`() {
        val f = tmp()
        try {
            val m = FicheModelStore.load(f)
            val base = m[FicheModelStore.DEFAULT_CAPTURE_ID]!!
            val avec = base.copy(fields = base.fields + FicheModelStore.Field("modele", "Modèle", FicheModelStore.KIND_BASE))
            m[base.id] = avec
            FicheModelStore.save(f, m.values)
            val relu = FicheModelStore.load(f)[base.id]!!
            // même source, même nature : déjà là
            assertEquals(1, relu.fields.count { it.source == "modele" })
        } finally { f.delete() }
    }

    @Test
    fun `un fichier casse retombe sur les modeles de base`() {
        val f = tmp()
        try {
            f.writeText("{cassé")
            val m = FicheModelStore.load(f)
            assertTrue(m.containsKey(FicheModelStore.DEFAULT_GROUP_ID))
            assertTrue(m.containsKey(FicheModelStore.DEFAULT_CAPTURE_ID))
        } finally { f.delete() }
    }

    @Test
    fun `un modele est reutilisable par plusieurs machines`() {
        // Le modèle ne contient aucune référence à un groupe : sa clé est son propre identifiant.
        val f = tmp()
        try {
            val m = FicheModelStore.load(f)
            val perso = FicheModelStore.Model("mx", "Machine atelier", FicheModelStore.KIND_GROUP, emptyList())
            m[perso.id] = perso
            FicheModelStore.save(f, m.values)
            val relu = FicheModelStore.load(f)["mx"]!!
            assertEquals("Machine atelier", relu.name)
            // deux groupes peuvent le désigner : rien dans le modèle ne le lie à un seul
            assertFalse(relu.toString().contains("group_id"))
        } finally { f.delete() }
    }
}
