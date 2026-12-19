package com.ric.scantoutv5.wo

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * C4 — verdict de la sonde de modification.
 *
 * Le but de ces tests : qu'une sonde ne puisse jamais inventer un changement (rechargement
 * inutile, réseau, écrasement de saisies) ni en manquer un (base qui reste périmée alors que
 * le classeur a été modifié ailleurs).
 */
class SyncProbeTest {

    @Test
    fun `premier releve memorise sans recharger`() {
        // Aucune marque precedente : le fichier vient d'etre importe, on ne recharge pas.
        assertEquals(SyncProbe.OK, SyncProbe.decide(0L, 0L, 1_700_000_000_000L, 4_096L))
    }

    @Test
    fun `date differente signale un changement`() {
        assertEquals(
            SyncProbe.CHANGED,
            SyncProbe.decide(1_700_000_000_000L, 4_096L, 1_700_000_600_000L, 4_096L),
        )
    }

    @Test
    fun `taille differente signale un changement meme a date egale`() {
        // Certains fournisseurs (SharePoint) recopient la date sur le fichier telecharge :
        // la taille est alors le seul temoin fiable.
        assertEquals(
            SyncProbe.CHANGED,
            SyncProbe.decide(1_700_000_000_000L, 4_096L, 1_700_000_000_000L, 4_800L),
        )
    }

    @Test
    fun `rien de comparable reste inchange`() {
        assertEquals(
            SyncProbe.OK,
            SyncProbe.decide(1_700_000_000_000L, 4_096L, 1_700_000_000_000L, 4_096L),
        )
    }

    @Test
    fun `metadonnees absentes ne concluent pas`() {
        // Ni date ni taille : on ne peut pas savoir, donc on ne decide rien d'automatique.
        assertEquals(SyncProbe.UNKNOWN, SyncProbe.decide(1_700_000_000_000L, 4_096L, 0L, 0L))
    }

    @Test
    fun `une seule des deux metadonnees suffit quand elle differe`() {
        // Taille connue et identique, date inconnue : pas de changement demontrable.
        assertEquals(SyncProbe.OK, SyncProbe.decide(0L, 4_096L, 0L, 4_096L))
        // Taille connue et differente, date inconnue : changement demontre.
        assertEquals(SyncProbe.CHANGED, SyncProbe.decide(0L, 4_096L, 0L, 9_000L))
    }
}
