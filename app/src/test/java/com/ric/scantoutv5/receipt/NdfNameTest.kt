package com.ric.scantoutv5.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Verrouille le nommage NDF `AAAA-MM-JJ_LIEU` ([NdfName]) : dates multi-formats, lieu de la
 * bande d'en-tête, proposition (jamais imposée) et contrôle « hors format ». Kotlin pur, JVM.
 */
class NdfNameTest {

    // ------------------------------------------------------------------ dates

    @Test
    fun `date JJ slash MM slash AAAA`() {
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate("TICKET DU 04/11/2026"))
    }

    @Test
    fun `date JJ point MM point AAAA`() {
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate("04.11.2026"))
    }

    @Test
    fun `date JJ-MM-AA a deux chiffres passe en 20xx`() {
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate("4.11.26"))
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate("04-11-26"))
    }

    @Test
    fun `date ISO AAAA-MM-JJ est lue dans le bon ordre`() {
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate("2026-11-04"))
    }

    @Test
    fun `date impossible est rejetee`() {
        assertNull(NdfName.parseDate("31/02/2026"))
        assertNull(NdfName.parseDate("45/13/2026"))
        assertNull(NdfName.parseDate("pas de date ici"))
        assertNull(NdfName.parseDate(null))
        assertNull(NdfName.parseDate("   "))
    }

    @Test
    fun `premiere date valide du texte gagne`() {
        val texte = "TICKET\n31/02/2026\n12/03/2025\n04/11/2026"
        assertEquals(LocalDate.of(2025, 3, 12), NdfName.parseDate(texte))
    }

    @Test
    fun `annee hors bornes 2000-2100 rejetee`() {
        assertNull(NdfName.parseDate("1234-56-78"))
    }

    // ------------------------------------------------------------------ slug

    @Test
    fun `slug retire accents et ponctuation`() {
        assertEquals("SITE-ALPHA", NdfName.slug("Site Alpha"))
        assertEquals("Q-PARK", NdfName.slug("Q-PARK"))
        assertEquals("ESSO", NdfName.slug("  ESSO  "))
    }

    // ------------------------------------------------------------ proposition

    @Test
    fun `proposition station service depuis la table des lieux`() {
        // La table ne fournit plus de nom de ville : le nom retombe sur le mot-clé de l'enseigne.
        val texte = "ESSO LA CIOTAT\n13600 LA CIOTAT\n04/11/2026 12:32\nTOTAL TTC 8,58\nTVA 20% 1,40"
        assertEquals("2026-11-04_ESSO", NdfName.proposer(texte))
    }

    @Test
    fun `proposition prend le nom normalise de la table quand il existe`() {
        val texte = "FIN DE STATIONNEMENT\n2026-11-04\nTOTAL 1,50"
        assertEquals("2026-11-04_HORODATEUR", NdfName.proposer(texte))
    }

    @Test
    fun `sans mot-cle de la table, premier token de l'en-tete`() {
        val texte = "BOULANGERIE MARTIN\n04/11/2026\nTOTAL 3,20"
        assertEquals("2026-11-04_BOULANGERIE", NdfName.proposer(texte))
    }

    @Test
    fun `les libelles generiques d'en-tete sont ignores`() {
        // « TICKET » ne nomme aucun lieu : on ne propose pas 2026-11-04_TICKET.
        assertNull(NdfName.proposer("TICKET\n04/11/2026\nTOTAL 3,20"))
    }

    @Test
    fun `date de la capture utilisee quand l'OCR n'en porte pas`() {
        val nom = NdfName.proposer("ESSO LA CIOTAT", LocalDate.of(2026, 12, 1))
        assertEquals("2026-12-01_ESSO", nom)
    }

    @Test
    fun `aucune proposition quand la date ou le lieu manque`() {
        assertNull(NdfName.proposer(null, null))
        assertNull(NdfName.proposer("", LocalDate.of(2026, 12, 1)))
        assertNull(NdfName.proposer("04/11/2026"))
    }

    @Test
    fun `la ville de la fiche est prioritaire sur le lieu d'en-tete`() {
        val texte = "ESSO LA CIOTAT\n13600 LA CIOTAT\n04/11/2026 12:32\nTOTAL TTC 8,58"
        assertEquals("2026-11-04_LA-CIOTAT", NdfName.proposer(texte, ville = "La Ciotat"))
        // Ville vide ou illisible (que de la ponctuation) : repli sur le lieu d'en-tête.
        assertEquals("2026-11-04_ESSO", NdfName.proposer(texte, ville = "   "))
        assertEquals("2026-11-04_ESSO", NdfName.proposer(texte, ville = "--"))
    }

    @Test
    fun `ville de repli avec date photo quand l'OCR n'a pas de date`() {
        val texte = "ESSO LA CIOTAT\nTOTAL TTC 8,58"
        assertEquals("2026-12-01_LA-CIOTAT",
            NdfName.proposer(texte, LocalDate.of(2026, 12, 1), ville = "La Ciotat"))
    }

    // ------------------------------------------------------------------ contrôle

    @Test
    fun `nom au format accepte`() {
        assertTrue(NdfName.estNomNdf("2026-11-04_ESSO"))
        assertTrue(NdfName.estNomNdf("2026-11-04_ESSO.jpg"))
        assertTrue(NdfName.estNomNdf("2026-11-04_CHU"))
        assertTrue(NdfName.estNomNdf("2026-11-04_ESSO_2")) // suffixe de collision
        assertTrue(NdfName.estNomNdf("2026-11-04_esso"))   // casse libre, structure correcte
    }

    @Test
    fun `nom hors format rejete`() {
        assertFalse(NdfName.estNomNdf("2026-11-4_ESSO"))    // zéro manquant
        assertFalse(NdfName.estNomNdf("26-11-04_ESSO"))
        assertFalse(NdfName.estNomNdf("2026-02-30_ESSO"))   // date impossible
        assertFalse(NdfName.estNomNdf("2026-11-04_"))
        assertFalse(NdfName.estNomNdf("scan_1234"))
        assertFalse(NdfName.estNomNdf("Groupe_20261104-1232.jpg"))
        assertFalse(NdfName.estNomNdf(""))
    }

    @Test
    fun `controle du groupe liste les noms hors format, trie et en lecture seule`() {
        val noms = listOf("2026-11-04_ESSO.jpg", "scan_1.jpg", "2026-11-04_CHU.jpg", "IMG_42.jpg")
        assertEquals(listOf("IMG_42.jpg", "scan_1.jpg"), NdfName.horsFormat(noms))
        // l'entrée n'est pas modifiée
        assertEquals(4, noms.size)
    }

    // -------------------------------------------- dates OCR mal lues (retour S25, 21/12/2026)

    private val JOUR = LocalDate.of(2026, 12, 21)

    @Test
    fun `date d'expiration de la carte ignoree - ESSO La Ciotat`() {
        val texte = """
            STATION ESSO des FRERES LUMIERES
            13600 LA CIOTAT
            Date d'expiration: 31/03/28
            08-12-2026 14:16:12
        """.trimIndent()
        assertEquals(LocalDate.of(2026, 12, 8), NdfName.parseDate(texte, JOUR))
        assertEquals(LocalTime.of(14, 16), ReceiptParser.dateHeureTicket(texte, JOUR)?.heure)
    }

    @Test
    fun `O majuscule relu zero et heure en forme de date ignoree - Monaco`() {
        val texte = "MONACO PARKINGS\nLE O6-11-26 A 14-04-14\nTOTAL 12,00"
        assertEquals(LocalDate.of(2026, 11, 6), NdfName.parseDate(texte, JOUR))
        // « A 14-04-14 » est une heure (14:04:14), jamais une date ; « 2014-04-14 » est hors fenêtre.
        assertNull(NdfName.parseDate("A 14-04-14", JOUR))
        assertNull(NdfName.parseDate("14-04-14", JOUR))
    }

    @Test
    fun `Z majuscule relu deux - parking du 3 decembre`() {
        val texte = "PARKING\nEntrée: 03.12.20Z6 08:28:13"
        assertEquals(LocalDate.of(2026, 12, 3), NdfName.parseDate(texte, JOUR))
    }

    @Test
    fun `ligne suivante d'une mention d'expiration ignoree aussi`() {
        val texte = "TICKET\nDATE D'EXPIRATION\n31/03/28\n12/12/2026 09:10"
        assertEquals(LocalDate.of(2026, 12, 12), NdfName.parseDate(texte, JOUR))
    }

    @Test
    fun `dates futures et hors fenetre rejetees, ligne de contexte prioritaire`() {
        assertNull(NdfName.parseDate("31/12/2027", JOUR)) // au-delà d'aujourd'hui + 1 jour
        assertNull(NdfName.parseDate("2014-04-14", JOUR)) // hors fenêtre d'année
        val texte = "31/05/2026\nDATE: 04/11/2026"
        assertEquals(LocalDate.of(2026, 11, 4), NdfName.parseDate(texte, JOUR))
    }

    @Test
    fun `la normalisation OCR ne touche pas les mots`() {
        assertNull(NdfName.parseDate("LE BOITE 12\nTOTAL 5,00", JOUR))
        // Un vrai jeton de date reste lu.
        assertEquals(LocalDate.of(2026, 11, 6), NdfName.parseDate("LE O6-11-26", JOUR))
    }

    // ----------------------------------------------- nom auto (bouton de renommage)

    @Test
    fun `nom auto parking CHU`() {
        val texte = "Nimes CHU P7\nENTREE LE 18/12/26 A 08:43\nTICKET ID :57942"
        assertEquals("2026-12-18_CHU", NdfName.nomAuto(texte, LocalDate.of(2026, 12, 21), aujourdhui = JOUR))
    }

    @Test
    fun `nom auto McDonald's evite le bruit OCR et prend la ville`() {
        val avecVille = "SAT 158\nMcDonald's\n69000 LYON\nTOTAL 9,90\n04/12/2026 12:30"
        assertEquals("2026-12-04_LYON", NdfName.nomAuto(avecVille, aujourdhui = JOUR))
        val sansVille = "SAT 158\nMcDonald's\nTOTAL 9,90\n04/12/2026 12:30"
        assertEquals("2026-12-04_MCDONALD", NdfName.nomAuto(sansVille, aujourdhui = JOUR))
    }

    @Test
    fun `nom auto ESSO La Ciotat, date OCR sinon date photo`() {
        val texte = "ESSO LA CIOTAT\n13600 LA CIOTAT\n08-12-2026 14:16:12\nTOTAL 8,58"
        assertEquals("2026-12-08_LA-CIOTAT", NdfName.nomAuto(texte, aujourdhui = JOUR))
        val sansDate = "ESSO LA CIOTAT\n13600 LA CIOTAT\nTOTAL 8,58"
        assertEquals(
            "2026-12-21_LA-CIOTAT",
            NdfName.nomAuto(sansDate, LocalDate.of(2026, 12, 21), aujourdhui = JOUR),
        )
    }

    @Test
    fun `nom auto sans OCR ou sans date renvoie null`() {
        assertNull(NdfName.nomAuto(null, null, aujourdhui = JOUR))
        assertNull(NdfName.nomAuto("", LocalDate.of(2026, 12, 21), aujourdhui = JOUR))
        assertNull(NdfName.nomAuto(null, LocalDate.of(2026, 12, 21), aujourdhui = JOUR))
    }

    @Test
    fun `nom auto retombe sur le type de la fiche quand rien n'est lisible`() {
        val fiche = TicketFiche(type = "Parking")
        assertEquals(
            "2026-12-04_PARKING",
            NdfName.nomAuto("TOTAL 4,40\n04/12/2026 09:33", fiche = fiche, aujourdhui = JOUR),
        )
    }

    @Test
    fun `realignement d'un nom NDF mal date, idempotent et jamais sur un nom manuel`() {
        val esso = "STATION ESSO\n13600 LA CIOTAT\nDate d'expiration: 31/03/28\n08-12-2026 14:16:12"
        assertEquals(
            "2026-12-08_LA-CIOTAT",
            NdfName.propositionCorrigee("2028-03-31_LA-CIOTAT.jpg", esso, JOUR, "La Ciotat", JOUR),
        )
        assertNull(NdfName.propositionCorrigee("2026-12-08_LA-CIOTAT", esso, JOUR, "La Ciotat", JOUR))
        assertNull(NdfName.propositionCorrigee("2026-12-08_LA-CIOTAT_2", esso, JOUR, "La Ciotat", JOUR))
        assertNull(NdfName.propositionCorrigee("Facture EDF", esso, JOUR, "La Ciotat", JOUR))
        assertNull(NdfName.propositionCorrigee("2028-03-31_LA-CIOTAT", null, null, "La Ciotat", JOUR))
    }
}
