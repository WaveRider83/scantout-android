package com.ric.scantoutv5

import java.text.Normalizer

/**
 * Retrouver un SN à partir des AUTRES informations d'une page, quand l'OCR ne le lit pas.
 *
 * C'est l'inverse de la lecture directe : ici on ne cherche pas un numéro dans du texte, on
 * cherche la MACHINE dans la base à partir de ce qu'on sait d'elle — un modèle, un client, une
 * ville, un matricule. Le SN est alors la valeur de la clé de la ligne trouvée.
 *
 * Prudence : ce chemin peut se tromper de machine. Il ne rend donc un résultat que si le meilleur
 * candidat est NETTEMENT devant (au moins deux indices concordants, et strictement mieux que le
 * suivant). Tout le reste est renvoyé comme ambigu, à l'utilisateur de trancher.
 *
 * Objet pur, testable en JVM.
 */
object SnLookup {

    sealed interface Result {
        data class Found(val sn: String, val score: Int, val on: Int) : Result
        data class Ambiguous(val candidates: List<String>) : Result
        data object None : Result
    }

    /** Nombre minimum d'indices concordants pour retenir une machine. */
    const val MIN_SCORE = 2

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * Un indice concorde si la valeur de la ligne CONTIENT l'indice ou l'inverse — un modèle écrit
     * « MACHINE-X 400 » doit matcher l'indice « machine x ». Les valeurs trop courtes sont
     * ignorées : « a » ou « pm » matcheraient n'importe quoi.
     */
    private fun matches(rowValue: String?, hint: String): Boolean {
        val v = norm(rowValue ?: return false)
        val h = norm(hint)
        if (h.length < 3 || v.length < 3) return false
        return v == h || v.contains(h) || h.contains(v)
    }

    /**
     * Recherche à partir d'un texte libre — le nom du groupe, ses notes — quand on ne sait pas
     * à quelle colonne chaque information correspond. On compte les mots significatifs de la
     * fiche qui apparaissent dans la ligne, toutes colonnes confondues.
     */
    fun findByTexts(
        rows: List<Map<String, String>>,
        keyField: String,
        texts: List<String>,
    ): Result {
        val words = texts.flatMap { t ->
            norm(t).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
        }.distinct()
        if (words.isEmpty()) return Result.None

        val scored = rows.mapNotNull { row ->
            val sn = row[keyField]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val haystack = row.values.joinToString(" ") { norm(it) }
            val score = words.count { haystack.contains(it) }
            sn to score
        }.filter { it.second > 0 }

        if (scored.isEmpty()) return Result.None
        val best = scored.maxOf { it.second }
        if (best < MIN_SCORE) return Result.None
        val distinct = scored.filter { it.second == best }.map { it.first }.distinct()
        return if (distinct.size == 1) Result.Found(distinct.first(), best, words.size)
        else Result.Ambiguous(distinct.take(5))
    }

    /**
     * [rows] : les lignes de la table ; [keyField] : la colonne qui porte le SN ;
     * [hints] : ce qu'on sait de la machine (champ -> valeur).
     */
    fun find(
        rows: List<Map<String, String>>,
        keyField: String,
        hints: Map<String, String>,
    ): Result {
        val usable = hints.filter { it.value.trim().length >= 3 }
        if (usable.isEmpty()) return Result.None

        val scored = rows.mapNotNull { row ->
            val sn = row[keyField]?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val score = usable.count { (k, v) -> matches(row[k], v) }
            sn to score
        }.filter { it.second > 0 }

        if (scored.isEmpty()) return Result.None
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }
        if (best < MIN_SCORE) return Result.None
        // Deux machines à égalité : ce n'est pas une réponse, c'est une question.
        val distinct = top.map { it.first }.distinct()
        return when {
            distinct.size == 1 -> Result.Found(distinct.first(), best, usable.size)
            else -> Result.Ambiguous(distinct.take(5))
        }
    }
}
