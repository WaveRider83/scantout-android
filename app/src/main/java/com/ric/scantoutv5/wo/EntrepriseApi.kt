package com.ric.scantoutv5.wo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

data class EntrepriseMatch(
    val nom: String,
    val siren: String,
    val siret: String,
    val tva: String?,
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

    suspend fun search(name: String, address: String? = null): EntrepriseMatch? = withContext(Dispatchers.IO) {
        try {
            val q = buildString {
                append(name.trim())
                val cp = address?.let { Regex("\\b(\\d{5})\\b").find(it)?.value }
                if (cp != null) append(' ').append(cp)
            }
            if (q.isBlank()) return@withContext null
            val url = "https://recherche-entreprises.api.gouv.fr/search?q=" +
                URLEncoder.encode(q, "UTF-8") + "&per_page=5"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
            }
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val results = JSONObject(body).optJSONArray("results") ?: return@withContext null
            val nq = norm(name)
            val terms = nq.split(' ').filter { it.length > 2 }.toSet()
            var best: JSONObject? = null
            var bestScore = 0
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                if (r.optString("etat_administratif") == "C") continue // cessée
                val n = norm(r.optString("nom_raison_sociale").ifBlank { r.optString("nom_complet") })
                var score = terms.count { n.contains(it) }
                if (n == nq) score += 10
                if (score > bestScore) { bestScore = score; best = r }
            }
            val r = best ?: return@withContext null
            if (bestScore == 0) return@withContext null
            val siren = r.optString("siren")
            val siret = r.optJSONObject("siege")?.optString("siret").orEmpty()
            EntrepriseMatch(
                nom = r.optString("nom_raison_sociale").ifBlank { r.optString("nom_complet") },
                siren = siren,
                siret = siret,
                tva = tvaFrFromSiren(siren),
            )
        } catch (e: Exception) {
            null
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
                    return@withContext EntrepriseMatch(
                        nom = r.optString("nom_raison_sociale").ifBlank { r.optString("nom_complet") },
                        siren = siren,
                        siret = siret,
                        tva = tvaFrFromSiren(siren),
                    )
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
