package com.ric.scantoutv5.receipt

/**
 * Table éditable `mot-clé → (catégorie, nom normalisé[, ville])`.
 *
 * C'est une **donnée**, pas du code : enrichir la reconnaissance d'un enseigne = ajouter une ligne
 * ici. Le mot-clé est comparé en **mot entier** ([ReceiptParser] ajoute `\b`), sur la ligne OCR
 * normalisée (accents retirés, majuscules) — sinon « AUTOROUTE » matcherait n'importe quelle
 * mention d'autoroute dans un ticket de station-service.
 *
 * @param motCle mot-clé recherché en mot entier (tel qu'il apparaît sur un ticket, apostrophes et
 *   traits d'union conservés : `MCDONALD`, `Q-PARK`).
 * @param categorie catégorie attribuée au ticket quand ce mot-clé gagne le scoring.
 * @param nom nom normalisé du lieu tel qu'affiché (« CHU Nîmes »). `null` = enseigne générique
 *   (une station Total de n'importe quelle ville) : la catégorie est fiable, le libellé non.
 * @param ville ville associée au libellé normalisé, quand elle est certaine (aucun ticket CHU ne
 *   porte de code postal). `null` = à déduire de la ligne « code postal + ville ».
 */
data class Lieu(
    val motCle: String,
    val categorie: Categorie,
    val nom: String? = null,
    val ville: String? = null,
)

object LieuxTable {

    /** Ordre = ordre de priorité en cas d'égalité de score (le premier gagne). */
    val entrees: List<Lieu> = listOf(
        // Carburant — une station sur autoroute reste du carburant (bonus de catégorie dans le parser).
        Lieu("ESSO", Categorie.STATION_SERVICE, "La Ciotat"),
        // « TOTAL » seul n'est PAS un mot-clé : c'est le mot de la ligne de total de n'importe quel
        // ticket, et son bonus carburant (+6) ferait passer tout ticket pour une station-service.
        // On ne garde que les formes qui ne peuvent pas être un libellé de total.
        Lieu("TOTALENERGIES", Categorie.STATION_SERVICE),
        Lieu("TOTAL ENERGIES", Categorie.STATION_SERVICE),
        Lieu("TOTAL ACCESS", Categorie.STATION_SERVICE),
        Lieu("STATION TOTAL", Categorie.STATION_SERVICE),
        Lieu("SHELL", Categorie.STATION_SERVICE),
        Lieu("BP", Categorie.STATION_SERVICE),
        Lieu("AVIA", Categorie.STATION_SERVICE),
        // Stationnement.
        Lieu("CHU", Categorie.PARKING, "CHU Nîmes", "Nîmes"),
        Lieu("HOPITAL", Categorie.PARKING),
        Lieu("PARC DE STATIONNEMENT", Categorie.PARKING),
        Lieu("FIN DE STATIONNEMENT", Categorie.PARKING, "Horodateur"),
        Lieu("EFFIA", Categorie.PARKING),
        Lieu("INDIGO", Categorie.PARKING),
        Lieu("Q-PARK", Categorie.PARKING),
        // Péage.
        Lieu("VINCI", Categorie.PEAGE),
        Lieu("SANEF", Categorie.PEAGE),
        Lieu("APRR", Categorie.PEAGE),
        Lieu("AUTOROUTE", Categorie.PEAGE),
        // Transport.
        Lieu("SNCF", Categorie.TRANSPORT),
        Lieu("RATP", Categorie.TRANSPORT),
        Lieu("UBER", Categorie.TRANSPORT),
        // Repas.
        Lieu("MCDONALD", Categorie.REPAS),
        Lieu("BURGER KING", Categorie.REPAS),
        Lieu("KFC", Categorie.REPAS),
        Lieu("SUBWAY", Categorie.REPAS),
        Lieu("PAUL", Categorie.REPAS),
        Lieu("BRIOCHE DOREE", Categorie.REPAS),
        // Hébergement.
        Lieu("HOTEL", Categorie.HEBERGEMENT),
        Lieu("IBIS", Categorie.HEBERGEMENT),
        Lieu("NOVOTEL", Categorie.HEBERGEMENT),
        // Divers.
        Lieu("FOURNITURES", Categorie.FOURNITURES),
    )
}
