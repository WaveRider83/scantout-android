package com.ric.scantoutv5.wo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import android.util.Log
import java.text.Normalizer

data class EntrepriseMatch(
    val nom: String,
    val siren: String,
    val siret: String,
    val tva: String?,
    val address: String = "",
)

/**
 * Recherche d'entreprise via l'API publique et gratuite recherche-entreprises (État français,
 * no auth). Utilisée pour retrouver SIREN/SIRET/TVA à partir du nom (+ CP de l'adresse).
 * Données publiques d'entreprises (registre national) — pas de données personnelles du client.
 */
object EntrepriseApi {

    private fun norm(s: String): String =
        Normalizer.normalize(s.uppercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^A-Z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private val ADDR_STOP = setOf(
        "RUE", "AVENUE", "BOULEVARD", "CHEMIN", "ROUTE", "IMPASSE", "ALLEE", "AVENUE",
        "BD", "AV", "CHE", "ALL", "ZA", "ZA-", "ZI", "PARC", "ZONE", "BATIMENT", "BAT",
    )

    /** Adresse normalisée pour matching : retourne les tokens utiles (CP + mots significatifs). */
    private fun addressTokens(address: String): Set<String> =
        norm(address).split(' ')
            .filter { it.length in 2..40 && it !in ADDR_STOP }
            .toSet()

    suspend fun search(name: String, address: String? = null): EntrepriseMatch? = withContext(Dispatchers.IO) {
        searchScored(name, address).firstOrNull()?.first
    }

    /** Tous les résultats triés par score (meilleur en tête) — pour la sélection interactive. */
    suspend fun searchAll(name: String, address: String? = null): List<EntrepriseMatch> = withContext(Dispatchers.IO) {
        searchScored(name, address).map { it.first }
    }

    private fun matchOf(r: JSONObject): EntrepriseMatch {
        val siege = r.optJSONObject("siege")
        val addr = listOfNotNull(
            siege?.optString("adresse_ligne_1")?.takeIf { it.isNotBlank() },
            siege?.optString("adresse_ligne_2")?.takeIf { it.isNotBlank() },
            listOfNotNull(siege?.optString("code_postal")?.takeIf { it.isNotBlank() }, siege?.optString("libelle_commune")?.takeIf { it.isNotBlank() })
                .joinToString(" ").takeIf { it.isNotBlank() },
        ).joinToString(", ")
        val siren = r.optString("siren")
        return EntrepriseMatch(
            nom = r.optString("nom_raison_sociale").ifBlank { r.optString("nom_complet") },
            siren = siren,
            siret = siege?.optString("siret").orEmpty(),
            tva = tvaFrFromSiren(siren),
            address = addr,
        )
    }

    private suspend fun searchScored(name: String, address: String?): List<Pair<EntrepriseMatch, Int>> {
        try {
            // Requête plein-texte sur le NOM uniquement + code postal en paramètre (l'adresse
            // complète dans q tue les résultats). Fallbacks : nom sans tokens courts, terme le plus long.
            val cp = address?.let { Regex("\\b(\\d{5})\\b").find(it)?.value }
            val q = name.trim().split(' ', '\t', '\n').filter { it.isNotBlank() }.joinToString(" ").take(250)
            if (q.isBlank()) return@searchScored emptyList()
            val nameTokens = q.split(' ')
            val queries = buildList {
                add(q)
                val noShort = nameTokens.filter { it.length > 2 }.joinToString(" ")
                if (noShort != q) add(noShort)
                val longest = nameTokens.maxByOrNull { it.length }
                if (longest != null && longest.length > 3 && longest != noShort) add(longest)
            }
            var results: org.json.JSONArray? = null
            Log.d("SearchAPI", "search(q='$q', cp=$cp) queries=$queries")
            for (attempt in queries) {
                for (withCp in listOf(cp, null)) {
                    val url = "https://recherche-entreprises.api.gouv.fr/search?q=" +
                        URLEncoder.encode(attempt, "UTF-8") + "&per_page=5" +
                        (withCp?.let { "&code_postal=$it" } ?: "")
                    try {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8000
                            readTimeout = 8000
                            setRequestProperty("Accept", "application/json")
                        }
                        val body = conn.inputStream.bufferedReader().readText()
                        conn.disconnect()
                        val r = JSONObject(body).optJSONArray("results")
                        Log.d("SearchAPI", "attempt='$attempt' cp=$withCp n=${r?.length() ?: -1}")
                        if (r != null && r.length() > 0) { results = r; break }
                    } catch (e: Exception) {
                        Log.w("SearchAPI", "attempt='$attempt' cp=$withCp KO: ${e.message}")
                    }
                }
                if (results != null) break
            }
            if (results == null) return@searchScored emptyList()
            val nq = norm(name)
            val terms = nq.split(' ').filter { it.length > 2 }.toSet()
            val addrToks = address?.takeIf { it.isNotBlank() }?.let { addressTokens(it) } ?: emptySet()
            val scored = mutableListOf<Pair<JSONObject, Int>>()
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                if (r.optString("etat_administratif") == "C") continue // cessée
                val n = norm(r.optString("nom_raison_sociale").ifBlank { r.optString("nom_complet") })
                val nameHit = terms.count { n.contains(it) }
                var score = nameHit * 3
                if (n == nq) score += 10
                val siege = r.optJSONObject("siege")
                if (addrToks.isNotEmpty() && siege != null) {
                    val adresse = norm(listOfNotNull(
                        siege.optString("adresse_ligne_1"),
                        siege.optString("adresse_ligne_2"),
                        siege.optString("code_postal"),
                        siege.optString("libelle_commune"),
                    ).filter { it.isNotBlank() }.joinToString(" "))
                    val addrScore = addrToks.count { adresse.contains(it) }
                    score += addrScore * 2
                    if (cp != null && siege.optString("code_postal") == cp) score += 6
                    if (nameHit == 0 && addrScore < 3) continue // au moins un vrai signal nom ou adresse
                } else if (nameHit == 0) {
                    continue
                }
                if (score > 0) scored.add(r to score)
            }
            scored.sortByDescending { it.second }
            return scored.map { matchOf(it.first) to it.second }
        } catch (e: Exception) {
            Log.e("SearchAPI", "search failed: ${e.javaClass.simpleName}: ${e.message}")
            return emptyList()
        }
    }

    /** Recherche par SIREN/SIRET (chiffres uniquement) ou par nom — choisit automatiquement. */
    suspend fun searchAuto(query: String): EntrepriseMatch? {
        val q = query.trim()
        if (q.isBlank()) return null
        val digits = q.filter { it.isDigit() }
        if (digits.length == q.replace(" ", "").length && digits.length in 9..14) {
            return searchBySiren(digits)
        }
        return search(q)
    }

    private suspend fun searchBySiren(digits: String): EntrepriseMatch? = withContext(Dispatchers.IO) {
        try {
            val siren9 = digits.take(9)
            val url = "https://recherche-entreprises.api.gouv.fr/search?q=$digits&per_page=5"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
            }
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val results = JSONObject(body).optJSONArray("results") ?: return@withContext null
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val siren = r.optString("siren")
                val siret = r.optJSONObject("siege")?.optString("siret").orEmpty()
                if (siren == siren9 || siret == digits || siren == digits) {
                    return@withContext matchOf(r)
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
