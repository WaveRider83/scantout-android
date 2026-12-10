package com.ric.scantoutv5.receipt

import org.json.JSONArray
import org.json.JSONObject

/**
 * Notes dynamiques d'une capture : helpers **purs** (aucun import Android/AndroidX) partagés par
 * le stockage (avec l'OCR de la capture), les deux points d'édition (fiche capture et fiche NDF)
 * et tous les exports (texte, PDF, récap OneDrive, HTML à venir).
 *
 * Une note est une liste de [TicketChamp] (nom facultatif, valeur libre) : même modèle que la
 * fiche NDF, une seule source de vérité, donc aucune conversion entre les deux écrans.
 *
 * Doctrine du package `receipt` : Kotlin pur (verrouillé par ReceiptParserTest).
 */
object NotesCapture {

    /**
     * Une ligne lisible : `Nom : valeur`, `valeur` si le nom est vide, `Nom :` si seule la valeur
     * manque. Une ligne entièrement vide rend `""` (elle est filtrée par [lignes]).
     */
    fun ligne(c: TicketChamp): String {
        val nom = c.nom?.trim().orEmpty()
        val valeur = c.valeur.trim()
        return when {
            nom.isEmpty() && valeur.isEmpty() -> ""
            nom.isEmpty() -> valeur
            valeur.isEmpty() -> "$nom :"
            else -> "$nom : $valeur"
        }
    }

    /** Lignes exploitables (non vides), dans l'ordre de saisie. */
    fun lignes(champs: List<TicketChamp>): List<String> = champs.map(::ligne).filter { it.isNotEmpty() }

    /**
     * Texte d'une note pour un export : `null` si la note est vide — un export n'affiche jamais
     * un bloc « Notes » vide.
     */
    fun texte(champs: List<TicketChamp>): String? =
        lignes(champs).joinToString("\n").takeIf { it.isNotBlank() }

    /** `true` si au moins une ligne porte du contenu (badge de vignette, présence de note). */
    fun aDuContenu(champs: List<TicketChamp>): Boolean = champs.any { ligne(it).isNotEmpty() }

    /** Sérialisation JSON d'une note (toujours un tableau, vide si aucune ligne exploitable). */
    fun toJson(champs: List<TicketChamp>): JSONArray = JSONArray().apply {
        champs.forEach { c ->
            val nom = c.nom?.takeIf { it.isNotBlank() }
            // Une ligne vide n'est pas une donnée : elle disparaît à l'écriture.
            if (nom == null && c.valeur.isBlank()) return@forEach
            put(JSONObject().apply {
                nom?.let { put("nom", it) }
                put("valeur", c.valeur)
            })
        }
    }

    /**
     * Lecture tolérante : une entrée illisible est ignorée, le reste de la note est conservé.
     * Accepte aussi une note écrite comme un simple tableau de chaînes (valeur seule).
     */
    fun parse(arr: JSONArray?): List<TicketChamp> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            when (val o = arr.opt(i)) {
                null, JSONObject.NULL -> null
                is JSONObject -> TicketChamp(
                    nom = o.optString("nom", "").ifBlank { null },
                    valeur = o.optString("valeur", ""),
                ).takeIf { it.nom != null || it.valeur.isNotBlank() }
                is String -> TicketChamp(nom = null, valeur = o).takeIf { it.valeur.isNotBlank() }
                else -> null
            }
        }
    }
}
