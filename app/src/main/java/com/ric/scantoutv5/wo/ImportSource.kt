package com.ric.scantoutv5.wo

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest

/** Échecs explicites du chargement par lien de partage (messages affichés tels quels). */
enum class LinkFailure(val message: String) {
    PROTECTED("Lien protégé : ouvre le partage à « toute personne disposant du lien », ou choisis le fichier local / OneDrive."),
    NOT_XLSX("Ce lien ne renvoie pas un .xlsx."),
    TOO_LARGE("Fichier trop volumineux (20 Mo maximum)."),
    NETWORK("Réseau indisponible ou trop lent. Vérifie la connexion et réessaie.");

    companion object {
        /** Libellé de repli, sans jamais exposer l'URL. */
        fun byName(name: String?) = entries.firstOrNull { it.name == name } ?: NETWORK
    }
}

/**
 * Normalisation d'un lien de partage + classification des réponses. Pur : testé en JVM.
 * Aucune I/O ici (cf. [LinkFetcher]).
 */
object ImportSource {
    private val GOOGLE_SHEETS = Regex("""^https?://docs\.google\.com/spreadsheets/d/([A-Za-z0-9_-]+)""")

    /** Retourne l'URL à télécharger, ou null si ce n'est pas un lien http(s). */
    fun normalizeShareUrl(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) return null
        // Google Sheets : l'URL d'édition renvoie du HTML, l'export renvoie le classeur.
        GOOGLE_SHEETS.find(s)?.let { m ->
            return "https://docs.google.com/spreadsheets/d/${m.groupValues[1]}/export?format=xlsx"
        }
        // SharePoint : sans download=1, la réponse est une page de visionneuse HTML.
        if (s.contains("sharepoint.com", ignoreCase = true) && s.contains(":x:", ignoreCase = true)) {
            return withParam(s, "download", "1")
        }
        // 1drv.ms / onedrive.live.com : laissés tels quels, les redirections font le travail.
        return s
    }

    /** Ajoute ou remplace un paramètre de requête sans toucher au fragment. */
    fun withParam(url: String, name: String, value: String): String {
        val hashIdx = url.indexOf('#')
        val base = if (hashIdx >= 0) url.substring(0, hashIdx) else url
        val hash = if (hashIdx >= 0) url.substring(hashIdx) else ""
        val qIdx = base.indexOf('?')
        val head = if (qIdx >= 0) base.substring(0, qIdx) else base
        val query = if (qIdx >= 0) base.substring(qIdx + 1) else ""
        val parts = if (query.isEmpty()) mutableListOf() else query.split('&').toMutableList()
        val idx = parts.indexOfFirst { it.substringBefore('=').equals(name, ignoreCase = true) }
        if (idx >= 0) parts[idx] = "$name=$value" else parts.add("$name=$value")
        return head + "?" + parts.joinToString("&") + hash
    }

    /** Un fichier .xlsx est un ZIP : magic `PK\x03\x04`. */
    fun isXlsxZip(head: ByteArray): Boolean =
        head.size >= 4 &&
            head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
            head[2] == 0x03.toByte() && head[3] == 0x04.toByte()

    fun hostOf(url: String?): String =
        runCatching { URI(url ?: "").host?.lowercase().orEmpty() }.getOrDefault("")

    /**
     * Décide du message d'erreur à partir de la réponse HTTP et du corps.
     * null = réponse exploitable. [isZip] = magic vérifié sur le corps téléchargé.
     */
    fun classifyFetchFailure(code: Int, finalUrl: String?, contentType: String?, isZip: Boolean): LinkFailure? {
        val host = hostOf(finalUrl)
        val authWall = host.contains("login.microsoftonline.com") || host.contains("accounts.google.com") ||
            host.contains("login.live.com") || host.contains("login.microsoft") ||
            host.contains("sharepoint.com") && (finalUrl?.contains("/_forms/", ignoreCase = true) == true)
        if (authWall) return LinkFailure.PROTECTED
        if (code == 401 || code == 403) return LinkFailure.PROTECTED
        if (code !in 200..299) return LinkFailure.NETWORK
        if (isZip) return null
        val ct = contentType?.lowercase().orEmpty()
        val cloud = host.contains("sharepoint.com") || host.contains("onedrive") || host.contains("1drv.ms") ||
            host.contains("docs.google.com") || host.contains("drive.google.com")
        return if (cloud && (ct.contains("text/html") || ct.isEmpty())) LinkFailure.PROTECTED else LinkFailure.NOT_XLSX
    }

    /** Nom de fichier de cache stable (le contenu est retéléchargé, jamais la référence). */
    fun cacheFileName(url: String): String {
        val md = MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
        return "import_link_" + md.take(10).joinToString("") { "%02x".format(it) } + ".xlsx"
    }

    fun displayNameFromUrl(url: String): String {
        val withoutQuery = url.substringBefore('?').substringBefore('#')
        val last = withoutQuery.trimEnd('/').substringAfterLast('/')
        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        return if (decoded.endsWith(".xlsx", true) || decoded.endsWith(".csv", true) || decoded.endsWith(".tsv", true)) {
            decoded
        } else "classeur partagé.xlsx"
    }
}

/** Téléchargement borné d'un lien de partage vers `cacheDir`. I/O uniquement. */
object LinkFetcher {
    private const val MAX_BYTES = 20 * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 20_000

    sealed class Result {
        data class Ok(val file: File, val displayName: String, val finalUrl: String) : Result()
        data class Fail(val failure: LinkFailure) : Result()
    }

    fun fetch(ctx: Context, rawUrl: String): Result {
        val url = ImportSource.normalizeShareUrl(rawUrl) ?: return Result.Fail(LinkFailure.NETWORK)
        val conn = try {
            (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "Scantout/1.0 (Android)")
                setRequestProperty(
                    "Accept",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/octet-stream,*/*",
                )
            }
        } catch (e: Exception) {
            return Result.Fail(LinkFailure.NETWORK)
        }
        return try {
            val started = System.currentTimeMillis()
            val code = conn.responseCode
            val finalUrl = conn.url?.toString()
            val contentType = conn.contentType
            if (code !in 200..299) {
                return Result.Fail(ImportSource.classifyFetchFailure(code, finalUrl, contentType, false) ?: LinkFailure.NETWORK)
            }
            val bytes = conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (true) {
                    // Borne globale : un hôte muet peut consommer connect + lecture sans jamais finir.
                    if (System.currentTimeMillis() - started > READ_TIMEOUT_MS) {
                        return Result.Fail(LinkFailure.NETWORK)
                    }
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                    if (buf.size() > MAX_BYTES) return Result.Fail(LinkFailure.TOO_LARGE)
                }
                buf.toByteArray()
            }
            val isZip = ImportSource.isXlsxZip(bytes)
            ImportSource.classifyFetchFailure(code, finalUrl, contentType, isZip)?.let { return Result.Fail(it) }
            val file = File(ctx.cacheDir, ImportSource.cacheFileName(url))
            file.writeBytes(bytes)
            Result.Ok(file, ImportSource.displayNameFromUrl(finalUrl ?: url), finalUrl ?: url)
        } catch (e: Exception) {
            Result.Fail(LinkFailure.NETWORK)
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}
