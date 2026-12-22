package com.ric.scantoutv5

import android.content.Context
import android.net.Uri

/**
 * Scan du dossier WOFR local choisi par Ric (SAF, [Settings.woFolderUri]) — **partagé** entre
 * l'écran Réglages › Rapports WO et les fiches NDF/groupe qui rafraîchissent l'index toutes
 * seules à l'ouverture.
 *
 * - Aucune copie des PDF : l'index seul est enregistré ([WoStore.remplacer]).
 * - Fichier inchangé (même taille + mtime + chemin) sauté sans OCR : un rafraîchissement
 *   automatique est donc cheap quand rien n'a bougé.
 * - [pause] est appelée avant chaque PDF : l'écran qui lance le scan y branche l'attente de
 *   premier plan (l'app en poche ne doit pas chauffer, cf. économie d'énergie).
 */
object WoFolderScan {

    data class Resultat(
        /** Dossier sans PDF ou accès perdu : rien n'a été modifié. */
        val ok: Boolean,
        val message: String,
        val ajoutes: Int = 0,
        val inchanges: Int = 0,
        val liees: Int = 0,
        val aChoisir: Int = 0,
        val erreurs: List<String> = emptyList(),
    )

    /** Le droit de lecture persistant sur ce dossier SAF est-il réellement détenu ? */
    fun aDroitLecture(context: Context, uri: String?): Boolean {
        if (uri.isNullOrBlank()) return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri.toString() == uri && it.isReadPermission }
        }.getOrDefault(false)
    }

    /**
     * Rafraîchit l'index depuis le dossier choisi, sans demande explicite. Renvoie `null` quand
     * aucun dossier n'est configuré ou que le droit de lecture a été perdu (rien à faire).
     */
    suspend fun rafraichirAuto(
        context: Context,
        pause: (suspend () -> Unit)? = null,
        onProgress: (String) -> Unit = {},
    ): Resultat? {
        val uriStr = Settings.woFolderUri(context)?.takeIf { it.isNotBlank() } ?: return null
        if (!aDroitLecture(context, uriStr)) return null
        val treeUri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        return scanner(context, treeUri, uriStr, force = false, pause = pause, onProgress = onProgress)
    }

    suspend fun scanner(
        context: Context,
        treeUri: Uri,
        uriStr: String = treeUri.toString(),
        force: Boolean = false,
        pause: (suspend () -> Unit)? = null,
        onProgress: (String) -> Unit = {},
    ): Resultat {
        val motif = Settings.woRefPatternEffectif(context)
        val formes = runCatching { SnDetect.index(context).shapes }.getOrDefault(emptySet())
        val pdfs = runCatching { WoStore.listerPdfs(context, treeUri) }.getOrDefault(emptyList())
        val actuels = WoStore.load(context).associateBy { it.wo.uppercase() }.toMutableMap()
        // Index d'une version d'extraction antérieure (SN lu sans accents, valeur hors ligne du
        // libellé) : tous les PDF sont relus, sinon les fiches restent avec sn=null.
        val aRelire = WoStore.versionIndex(context) < WoStore.VERSION
        if (pdfs.isEmpty()) {
            return Resultat(
                ok = false,
                message = if (aDroitLecture(context, uriStr)) "Aucun PDF dans ce dossier."
                else "Accès au dossier perdu — choisis-le à nouveau.",
            )
        }
        val echecs = ArrayList<String>()
        var ajoutes = 0
        var inchanges = 0
        for ((i, p) in pdfs.withIndex()) {
            pause?.invoke()
            val nom = p.doc.name ?: "rapport.pdf"
            onProgress("${i + 1}/${pdfs.size} · $nom")
            val deja = actuels.values.firstOrNull { it.depuisDossier && it.pdf == p.relPath }
            if (!force && !aRelire && deja != null && deja.taille == p.size && deja.mtime == p.mtime) {
                inchanges++
                continue
            }
            val res = runCatching {
                val texte = PdfOcr.texte(context, p.doc.uri, nom)
                val ext = texte?.let { WoReport.extraire(it, nom, motif, formes) }
                val wo = ext?.wo
                if (wo == null) {
                    echecs.add("${p.relPath} : n° WO introuvable")
                    null
                } else {
                    actuels.values.removeAll {
                        it.wo.equals(wo, ignoreCase = true) || (it.depuisDossier && it.pdf == p.relPath)
                    }
                    val r = WoRapport(
                        wo = wo.uppercase(),
                        date = ext.date?.toString(),
                        pdf = p.relPath,
                        rapport = ext.rapport,
                        sn = ext.sn,
                        src = WoStore.SRC_DOSSIER,
                        taille = p.size,
                        mtime = p.mtime,
                        heure = ext.heure,
                    )
                    actuels[r.wo] = r
                    r
                }
            }.getOrNull()
            if (res != null) ajoutes++
        }
        runCatching { WoStore.remplacer(context, actuels.values.toList()) }
        val liees = runCatching { WoStore.lierFiches(context) }.getOrDefault(0)
        val aChoisir = compterAClotter(context)
        val message = buildString {
            append("${ajoutes} rapport(s) ajouté(s)")
            if (inchanges > 0) append(" · $inchanges inchangé(s)")
            append(" · $liees fiche(s) NDF liée(s)")
            if (aChoisir > 0) append(" · $aChoisir fiche(s) avec plusieurs WO ce jour-là à choisir")
        }
        return Resultat(
            ok = true,
            message = message,
            ajoutes = ajoutes,
            inchanges = inchanges,
            liees = liees,
            aChoisir = aChoisir,
            erreurs = echecs,
        )
    }

    /** Fiches sans réf. dont la date a au moins deux rapports WO (à choisir dans la fiche NDF). */
    fun compterAClotter(context: Context): Int {
        val fiches = TicketsStore.load(context)
        val rapports = WoStore.load(context)
        return WoStore.fichesAClotter(fiches, rapports) { nom, f -> f.date ?: NdfAuto.datePhoto(context, nom) }
    }
}
