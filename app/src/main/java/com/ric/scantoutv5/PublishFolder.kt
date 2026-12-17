package com.ric.scantoutv5

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Logique PURE de la section « Synchro » des Réglages (ex-écran « Dossier de publication », C9).
 *
 * Aucun import Android : tout est vérifiable en JVM (PublishFolderTest). Le rendu Compose
 * (PublishFolderScreen.kt → PublishFolderSection) ne fait que brancher le SAF et l'affichage
 * sur ces décisions.
 *
 * Rappel de la contrainte : sous scoped storage (targetSdk 35) l'écriture dans un dossier
 * arbitraire de /storage/emulated/0 est interdite sans MANAGE_EXTERNAL_STORAGE. Le SAF reste
 * donc la seule voie d'écriture : ce module décrit/valide une URI SAF, il ne la remplace pas.
 */

/** État affiché du dossier de publication. */
enum class PublishFolderState { NON_DEFINI, DEFINI, ACCES_PERDU }

/**
 * Référence logique d'un dossier SAF, reconstruite depuis l'URI.
 *
 * @param authority autorité du provider (ex. com.android.externalstorage.documents)
 * @param volume volume ou racine opaque quand le document id en porte un (ex. "primary")
 * @param segments segments de chemin décodés, du plus haut au plus bas (vide = racine logique)
 */
data class PublishFolderRef(
    val authority: String,
    val volume: String?,
    val segments: List<String>,
)

object PublishFolder {

    /** URI de repli quand aucun dossier n'est défini : « Documents » du stockage interne. */
    const val FALLBACK_INITIAL_DOCUMENT_URI: String =
        "content://com.android.externalstorage.documents/document/primary%3ADocuments"

    /** État du dossier. [writeGranted] = la permission d'écriture persistée est réellement détenue
     * (vérifié côté Android par le ContentResolver, jamais supposé).
     *
     * Une URI présente sans droit d'écriture persisté n'est PAS « défini » : le dossier existe,
     * mais écrire dedans échouerait en silence → « accès perdu — à revalider ».
     */
    fun stateOf(uri: String?, writeGranted: Boolean): PublishFolderState = when {
        uri.isNullOrBlank() -> PublishFolderState.NON_DEFINI
        writeGranted -> PublishFolderState.DEFINI
        else -> PublishFolderState.ACCES_PERDU
    }

    /**
     * Résolution du dossier de publication EFFECTIF — une seule source de vérité.
     *
     * [publishFolderUri] (`publish_folder_uri`, clé neuve) gagne dès qu'elle est renseignée ;
     * [legacyTreeUri] (`onedrive_tree_uri`) ne sert que de repli, pour ne pas perdre le réglage
     * d'une installation existante au premier lancement après mise à jour.
     * Les deux absentes (ou vides) ⇒ non configuré.
     *
     * PURE : aucune lecture/écriture de préférence ici (règle R2 — seul Ric choisit).
     */
    fun resolveUri(publishFolderUri: String?, legacyTreeUri: String?): String? = when {
        !publishFolderUri.isNullOrBlank() -> publishFolderUri
        !legacyTreeUri.isNullOrBlank() -> legacyTreeUri
        else -> null
    }

    /**
     * Résolution à plusieurs niveaux, pour la migration `t_58fd9e4b` : renvoie la PREMIÈRE valeur
     * non vide dans l'ordre fourni. Utilisée pour faire gagner `publish_folder_uri`, puis
     * `onedrive_tree_uri` (ancienne clé de l'export), puis `out_dir_uri` (ancienne cible des bons
     * de travail) — cette dernière n'est plus JAMAIS écrite, seulement lue pendant une version.
     * PURE : aucune lecture/écriture de préférence ici (règle R2 — seul Ric choisit).
     */
    fun resolveEffective(vararg candidates: String?): String? =
        candidates.firstOrNull { !it.isNullOrBlank() }

    /** Clé courante de la cible de publication (écrite par la sélection de Ric). */
    const val KEY_PUBLISH_FOLDER: String = "publish_folder_uri"

    /** Ancienne clé de l'export (avant « Export local ») — repli en lecture uniquement. */
    const val KEY_ONEDRIVE_URI: String = "onedrive_tree_uri"

    /** Ancienne cible des bons de travail (fiche WO) — repli en lecture uniquement. */
    const val KEY_OUT_DIR: String = "out_dir_uri"

    /**
     * TOUTES les clés qui portent la cible, dans l'ordre de résolution.
     *
     * La lecture ([resolveFromPrefs]) et l'oubli (`Settings.setPublishTarget(context, null)`)
     * passent par cette seule liste : un niveau ne peut donc pas être lu sans être effacé au
     * moment de l'oubli (défaut trouvé en revue round 1 : `out_dir_uri` survivait à « Oublier »
     * et redevenait la cible effective dans la fiche WO et dans l'export).
     */
    val TARGET_KEYS: List<String> = listOf(KEY_PUBLISH_FOLDER, KEY_ONEDRIVE_URI, KEY_OUT_DIR)

    /** Résout la cible effective depuis un lecteur de préférences, dans l'ordre de [TARGET_KEYS]. */
    fun resolveFromPrefs(read: (String) -> String?): String? =
        resolveEffective(*TARGET_KEYS.map(read).toTypedArray())

    /** Libellé d'état, tel qu'affiché (source unique pour l'écran et les tests). */
    fun stateLabel(state: PublishFolderState): String = when (state) {
        PublishFolderState.NON_DEFINI -> "Non défini"
        PublishFolderState.DEFINI -> "Défini"
        PublishFolderState.ACCES_PERDU -> "Accès perdu — à revalider"
    }

    /** Nom lisible du dossier = dernier segment de chemin, sinon le volume, sinon le provider. */
    fun displayName(uri: String?): String? {
        val ref = parse(uri) ?: return null
        val visible = visibleSegments(ref.segments)
        return visible.lastOrNull()
            ?: providerLabel(ref.authority, ref.volume)
            ?: ref.authority
    }

    /**
     * Chemin replié : le provider (ou le volume) puis au plus [maxSegments] derniers segments,
     * séparés par « / », préfixés de « … / » quand le début est masqué.
     *
     * ex. primary:Documents/Clients/2026/Scans → « Stockage interne / Clients / 2026 / Scans »
     */
    fun foldedPath(uri: String?, maxSegments: Int = 2): String? {
        val ref = parse(uri) ?: return null
        val head = providerLabel(ref.authority, ref.volume)
        val visible = visibleSegments(ref.segments)
        val truncated = visible.size > maxSegments
        val shown = if (truncated) visible.takeLast(maxSegments) else visible
        val body = shown.joinToString(" / ")
        return when {
            head == null && body.isEmpty() -> ref.authority
            head == null -> if (truncated) "… / $body" else body
            body.isEmpty() -> head
            truncated -> "$head / … / $body"
            else -> "$head / $body"
        }
    }

    /**
     * Dossier parent DANS la même arborescence, ou null à la racine logique.
     * Refus explicite de remonter au-dessus de la racine (on ne sort jamais du volume/provider) :
     * au-delà, DocumentsUI refuserait la pré-position et l'intention retomberait ailleurs.
     */
    fun parentOf(ref: PublishFolderRef): PublishFolderRef? =
        if (ref.segments.isEmpty()) null else ref.copy(segments = ref.segments.dropLast(1))

    /**
     * URI de pré-positionnement pour EXTRA_INITIAL_URI (ACTION_OPEN_DOCUMENT_TREE).
     *
     * `tree/…` → `document/…` (forme attendue par DocumentsUI pour un dossier initial).
     * Retourne null si le dossier est absent ou n'est que la racine d'un volume : dans ces deux
     * cas l'appelant utilise [FALLBACK_INITIAL_DOCUMENT_URI] plutôt que de viser la racine.
     */
    fun initialDocumentUri(uri: String?): String? {
        val ref = parse(uri) ?: return null
        if (ref.segments.isEmpty()) return null
        return uri!!.replaceFirst("/tree/", "/document/").replaceFirst("/children/", "/document/")
    }

    /** Analyse d'une URI SAF (`content://<authority>/(tree|document|children)/<docId>`). */
    fun parse(uri: String?): PublishFolderRef? {
        if (uri.isNullOrBlank()) return null
        val afterScheme = uri.substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        val authority = afterScheme.substringBefore('/')
        if (authority.isEmpty()) return null
        val rest = afterScheme.substringAfter('/', "")
        if (rest.isEmpty()) return null
        val docIdRaw = rest
            .removePrefix("tree/")
            .removePrefix("document/")
            .removePrefix("children/")
        if (docIdRaw.isEmpty()) return null
        val docId = decodePercent(docIdRaw)

        // « primary:Documents/Scans » → volume "primary", chemin "Documents/Scans".
        val colon = docId.indexOf(':')
        val slash = docId.indexOf('/')
        val hasVolume = colon > 0 && (slash < 0 || colon < slash)
        val volume = if (hasVolume) docId.substring(0, colon) else null
        val path = if (hasVolume) docId.substring(colon + 1) else docId
        val segments = path.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        return PublishFolderRef(authority, volume, segments)
    }

    /** Segments affichables : les identifiants opaques (OneDrive `F4A1!123`, `root:`) sont masqués. */
    fun visibleSegments(segments: List<String>): List<String> = segments.filter { seg ->
        seg != "root:" && seg != "drive" && !OPAQUE_ID.matches(seg)
    }

    /** Libellé du provider (ou null si l'autorité est inconnue : on affiche alors l'autorité). */
    fun providerLabel(authority: String, volume: String?): String? = when {
        authority.contains("externalstorage") -> when (volume) {
            null -> "Stockage"
            "primary" -> "Stockage interne"
            "home" -> "Stockage interne"
            else -> "Carte $volume"
        }
        authority.contains("downloads") -> "Téléchargements"
        authority.contains("skydrive") || authority.contains("onedrive") || authority.contains("microsoft") -> "Espace Microsoft"
        authority.contains("apps.docs") || authority.contains("google") -> "Google Drive"
        else -> null
    }

    private val OPAQUE_ID = Regex("^[A-Za-z0-9_.\\-]+![0-9A-Za-z!_\\-]+$")

    /** Décodage %XX en UTF-8, sans toucher aux « + » (jamais un espace dans un document id SAF). */
    internal fun decodePercent(s: String): String {
        if (s.indexOf('%') < 0) return s
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 <= s.lastIndex) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    out.write(v)
                    i += 3
                    continue
                }
            }
            out.write(c.toString().toByteArray(StandardCharsets.UTF_8))
            i++
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }
}
