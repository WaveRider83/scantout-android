package com.ric.scantoutv5

import android.content.Context
import java.io.File

/**
 * Point **unique** de renommage d'une capture — réutilisé par [AutoRename], le dialogue de
 * renommage ([RenameCaptureDialog]) et l'écran de groupe ([GroupEditScreen]).
 *
 * Avant ce helper, trois chemins renommaient le fichier à la main avec des mises à jour de
 * stores différentes : le dialogue oubliait `groups.json` et `tickets.json` (fiche NDF perdue),
 * le callback d'écran refaisait la propagation en double, et le dérivé `scans_opt/` restait
 * orphelin sous l'ancien nom.
 *
 * Aucune politique de nommage ici : l'appelant propose un nom (format libre ou `AAAA-MM-JJ_LIEU`
 * proposé par `NdfName`), l'utilisateur décide. Le helper ne fait que **renommer et propager** :
 * - fichier de `scans/` ;
 * - dérivé `scans_opt/` s'il existe (sinon il serait orphelin et l'écran retomberait sur
 *   l'original — le dérivé est régénéré si sa disparition est constatée) ;
 * - `groups.json` + `tickets.json` ([GroupsStore.renamePageEverywhere]) ;
 * - `ocr_selection.json` + index de suggestions ([OcrSelectionStore.renameKeys]).
 */
object CaptureRename {

    /** Nom de base utilisable sur disque (extension exclue) ; `""` si rien d'exploitable. */
    fun baseSure(raw: String): String = raw.trim()
        .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "-")
        .replace(Regex("\\s+"), " ")
        .trim(' ', '.', '-')
        .take(80)

    /** Cible libre dans [dir] : `base.jpg`, puis `base_2.jpg`, `base_3.jpg`… */
    internal fun cibleLibre(dir: File, base: String): File? {
        val b = baseSure(base)
        if (b.isBlank()) return null
        var target = File(dir, "$b.jpg")
        var i = 2
        while (target.exists()) {
            target = File(dir, "${b}_$i.jpg")
            i++
        }
        return target
    }

    /**
     * Noms voulus pour un renommage **de série** : `base`, `base_2`, … `base_n` (extension exclue).
     * Le premier garde le nom nu, les suivants reçoivent leur rang dans l'ordre d'affichage.
     * Renvoie une liste vide si [base] est vide ou si [count] ≤ 0.
     */
    fun seriesNames(base: String, count: Int): List<String> {
        val b = baseSure(base)
        if (b.isBlank() || count <= 0) return emptyList()
        return (0 until count).map { i -> if (i == 0) b else "${b}_${i + 1}" }
    }

    /**
     * Renomme [file] en [nomVoulu] (base sans extension) et propage partout.
     *
     * @return le fichier final, ou `null` si le nom est vide, identique au nom courant, ou si le
     *   `renameTo` échoue (fichier verrouillé) — aucun store n'est touché dans ce cas.
     */
    fun rename(context: Context, file: File, nomVoulu: String): File? {
        val dir = file.parentFile ?: return null
        val base = baseSure(nomVoulu)
        if (base.isBlank() || base == file.nameWithoutExtension) return null
        val target = cibleLibre(dir, base) ?: return null
        if (target.absolutePath == file.absolutePath) return null
        val oldName = file.name
        val optOld = CapturesStore.optFile(context, file)
        if (!file.renameTo(target)) return null
        if (optOld.exists()) {
            val optNew = File(optOld.parentFile, target.name)
            runCatching { if (!optOld.renameTo(optNew)) optOld.delete() }
        }
        // groups.json + tickets.json (hook NDF dans renamePageEverywhere)
        GroupsStore.renamePageEverywhere(context, oldName, target.name)
        // ocr_selection.json + index de suggestions
        OcrSelectionStore.renameKeys(context, oldName, target.name)
        return target
    }
}
