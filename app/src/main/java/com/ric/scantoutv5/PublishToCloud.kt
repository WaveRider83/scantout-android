package com.ric.scantoutv5

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

/**
 * C14 — publication vers OneDrive par partage système.
 *
 * Ce fichier ne contient que le câblage Android ; toutes les décisions (liste, MIME, action,
 * URI, poids) sont dans [PublishShare] et vérifiées en JVM.
 *
 * Principe : l'app ne vise JAMAIS une app en particulier. Elle prépare des copies dans
 * `filesDir/publish/` et ouvre le sélecteur système « Envoyer vers… » — si OneDrive est installé
 * il y figure (et c'est lui qui choisit le dossier, en retenant le dernier utilisé) ; sinon les
 * autres cibles sont proposées sans que l'app ne plante ni ne promette OneDrive.
 *
 * Rien n'est supprimé, renommé ni déplacé : les captures, groupes et fichiers de base restent
 * strictement en place, la publication n'ajoute que des copies.
 */
object PublishToCloud {

    /** Fichiers de base locaux : JSON de base (toujours) et classeur .xlsx s'il en existe une copie. */
    private fun baseFiles(filesDir: File): List<File> =
        filesDir.listFiles { f ->
            f.isFile && ((f.name.startsWith("base_") && f.name.endsWith(".json")) ||
                f.name.endsWith(".xlsx", ignoreCase = true))
        }?.sortedBy { it.name }.orEmpty()

    /**
     * Prépare ce qui part : fiche(s) PDF (mêmes règles que l'export) + fichiers de base présents,
     * déposés sous `filesDir/publish/` avec un nom stable et aplati (pas de doublons côté OneDrive).
     *
     * @return les fichiers RÉELLEMENT présents après préparation ; vide = rien à publier.
     */
    fun prepare(context: Context): List<PublishItem> = runCatching {
        val dir = File(context.filesDir, PublishShare.DIR).apply { mkdirs() }
        val staged = mutableListOf<File>()
        for ((name, bytes) in ExportOneDrive.fichePdfs(context)) {
            val out = File(dir, PublishShare.flatName(name))
            out.writeBytes(bytes)
            staged += out
        }
        for (src in baseFiles(context.filesDir)) {
            val out = File(dir, PublishShare.flatName(src.name))
            src.copyTo(out, overwrite = true)
            staged += out
        }
        PublishShare.plan(staged)
    }.getOrDefault(emptyList())

    /**
     * Intent de partage : `ACTION_SEND` pour un seul fichier, `ACTION_SEND_MULTIPLE` au-delà,
     * type réel du lot (commun, sinon le générique tous-types), URI `FileProvider` en lecture seule.
     *
     * `ClipData` porte les mêmes URI : sans lui, les cibles qui lisent le presse-papiers de
     * partage (dont l'app OneDrive selon la version) ne reçoivent pas le droit de lecture.
     */
    fun buildIntent(context: Context, items: List<PublishItem>): Intent {
        require(items.isNotEmpty()) { "aucun fichier à envoyer" }
        val uris = items.map { Uri.parse(PublishShare.contentUri(it)) }
        return Intent(PublishShare.actionFor(items.size)).apply {
            type = PublishShare.typeFor(items)
            if (items.size == 1) {
                putExtra(Intent.EXTRA_STREAM, uris.first())
            } else {
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            clipData = ClipData.newUri(context.contentResolver, PublishShare.DIR, uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Ouvre le sélecteur système. @return false si aucune activité n'a pu être lancée. */
    fun send(context: Context, items: List<PublishItem>): Boolean = runCatching {
        val intent = Intent.createChooser(buildIntent(context, items), PublishShare.CHOOSER_TITLE)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
