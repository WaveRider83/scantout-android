package com.ric.scantoutv5

import android.content.Context

/** Préférences simples (SharedPreferences). */
object Settings {
    private const val PREFS = "scantout_v5"
    private const val KEY_AUTO_ANALYZE = "auto_analyze"
    private const val KEY_BARCODES = "barcodes_enabled"
    private const val KEY_DARK = "dark_theme"
    private const val KEY_SN_PAIR = "sn_barcode_pair"
    private const val KEY_HL_DOUBT = "highlight_doubts"
    private const val KEY_SHOW_QR = "show_qr_zone"
    private const val KEY_VIEW_MODE = "view_mode"
    private const val KEY_GRID_DENSE = "grid_dense"
    private const val KEY_OCR_UNDER_THUMBS = "ocr_under_thumbs"
    private const val KEY_SORT_ASC = "sort_asc"
    private const val KEY_SCROLL = "scroll_"
    private const val KEY_EXPANDED = "expanded_groups"
    private const val KEY_ORDER_MODE = "order_mode"
    private const val KEY_ORDER_ASC_MIGRATED = "order_asc_migrated_v1"
    private const val KEY_MANUAL_ORDER = "manual_order"
    private const val KEY_HAPTICS = "haptics_enabled"
    private const val KEY_ONEDRIVE_URI = PublishFolder.KEY_ONEDRIVE_URI
    private const val KEY_PUBLISH_FOLDER = PublishFolder.KEY_PUBLISH_FOLDER
    /** Ancienne cible des bons de travail (fiche WO) — PLUS JAMAIS écrite, lue pour migration. */
    private const val KEY_OUT_DIR = PublishFolder.KEY_OUT_DIR
    private const val KEY_PUBLISH_AUTO_ON_OPEN = "publish_auto_on_open"
    private const val KEY_ONEDRIVE_LAST_TS = "onedrive_last_sync_ts"
    private const val KEY_ONEDRIVE_LAST_MSG = "onedrive_last_sync_msg"
    private const val KEY_AUTO_COMPRESS = "auto_compress"
    private const val KEY_OPT_QUALITY = "opt_quality"
    private const val KEY_OPT_BUILT_QUALITY = "opt_built_quality"
    private const val KEY_SECOND_SHUTTER_X = "second_shutter_x"
    private const val KEY_SECOND_SHUTTER_Y = "second_shutter_y"
    private const val KEY_OPTS_PANEL_X = "options_panel_x"
    private const val KEY_OPTS_PANEL_Y = "options_panel_y"
    private const val KEY_TAP_FOCUS = "tap_focus"
    private const val KEY_STAB_AUTO = "stab_auto"
    private const val KEY_FOCUS_MODE = "focus_mode"
    private const val KEY_FLASH = "flash_step"
    private const val KEY_NDF_TOGGLE = "ndf_toggle"
    private const val KEY_PDF_LAYOUT = "pdf_layout"
    private const val KEY_PDF_QUALITY = "pdf_quality_maxdim"
    private const val KEY_PDF_QUALITY_MIG1280 = "pdf_quality_mig_1280"
    private const val KEY_SHARE_FORMAT = "share_format"
    private const val KEY_SHARE_HTML_STYLE = "share_html_style"
    private const val KEY_NIVEAU = "niveau_enabled"
    private const val KEY_LEVEL_BADGE = "level_badge_enabled"
    private const val KEY_GRID = "grid_enabled"
    private const val KEY_DOC_DETECT = "doc_detect_enabled"
    private const val KEY_DOC_DETECT_MODE = "doc_detect_mode"
    private const val KEY_DOC_DETECT_MODE_MIGRATED = "doc_detect_mode_migrated_v1"
    private const val KEY_DOC_FRAME_MARGIN = "doc_frame_margin_pct"
    private const val KEY_UPDATE_DISMISSED = "update_dismissed_version"
    private const val KEY_UPDATE_CHECK_AT = "update_last_check_at"
    private const val KEY_ECO_CAMERA = "eco_camera_enabled"
    private const val KEY_ECO_CAMERA_TIMEOUT = "eco_camera_timeout_s"
    private const val KEY_AUTO_CROP = "auto_crop_enabled"

    /** Jeu d'images du partage (une app tierce) et de la synchro locale (dossier SAF). */
    private const val KEY_SHARE_IMAGE_SET = "share_image_set"
    private const val KEY_EXPORT_IMAGE_SET = "export_image_set"
    private const val KEY_OVERLAY_RIGID = "overlay_rigid_prior"
    private const val KEY_GYRO_CALIB = "gyro_calib_capture"

    /** Détection document : 0 = OFF (défaut), 1 = OpenCV, 2 = ML Kit. */
    const val DOC_DETECT_OFF = 0
    const val DOC_DETECT_OPENCV = 1
    const val DOC_DETECT_MLKIT = 2

    const val ORDER_DATE_DESC = "date_desc"
    const val ORDER_DATE_ASC = "date_asc"
    const val ORDER_CUSTOM = "custom"
    const val ORDER_NAME = "name"
    const val ORDER_TYPE = "type"

    fun darkTheme(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DARK, true)

    fun setDarkTheme(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DARK, value).apply()

    fun snBarcodePair(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SN_PAIR, true)

    fun setSnBarcodePair(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SN_PAIR, value).apply()

    fun highlightDoubts(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HL_DOUBT, true)

    fun setHighlightDoubts(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HL_DOUBT, value).apply()

    fun showBarcodeZone(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW_QR, true)

    fun setShowBarcodeZone(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SHOW_QR, value).apply()

    fun viewMode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VIEW_MODE, "GRID") ?: "GRID"

    fun setViewMode(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_VIEW_MODE, value).apply()

    /** Grille d'historique en 4 colonnes (compacte) au lieu de 3 (confortable). */
    fun denseGrid(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GRID_DENSE, false)

    fun setDenseGrid(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_GRID_DENSE, value).apply()

    /** Texte OCR (n° de série, extrait) sous les vignettes de l'historique. */
    fun ocrUnderThumbs(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OCR_UNDER_THUMBS, true)

    fun setOcrUnderThumbs(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OCR_UNDER_THUMBS, value).apply()

    fun sortAscending(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SORT_ASC, true)

    fun setSortAscending(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SORT_ASC, value).apply()

    fun orderMode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Migration unique : l'ancien défaut implicite (desc / pref descendante héritée) repasse en croissant.
        if (!prefs.getBoolean(KEY_ORDER_ASC_MIGRATED, false)) {
            val stored = prefs.getString(KEY_ORDER_MODE, null)
            if (stored == null || stored == ORDER_DATE_DESC) {
                prefs.edit().putString(KEY_ORDER_MODE, ORDER_DATE_ASC).putBoolean(KEY_ORDER_ASC_MIGRATED, true).apply()
                return ORDER_DATE_ASC
            }
            prefs.edit().putBoolean(KEY_ORDER_ASC_MIGRATED, true).apply()
        }
        return prefs.getString(KEY_ORDER_MODE, ORDER_DATE_ASC) ?: ORDER_DATE_ASC
    }

    fun setOrderMode(context: Context, mode: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ORDER_MODE, mode).apply()

    fun manualOrder(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MANUAL_ORDER, "")?.split('\u0001')?.filter { it.isNotEmpty() } ?: emptyList()

    fun setManualOrder(context: Context, order: List<String>) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MANUAL_ORDER, order.joinToString("\u0001")).apply()

    fun scrollPos(context: Context, mode: String): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SCROLL + mode, 0)

    fun expandedGroups(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_EXPANDED, emptySet()) ?: emptySet()

    fun setExpandedGroups(context: Context, ids: Set<String>) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_EXPANDED, ids).apply()

    fun setScrollPos(context: Context, mode: String, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_SCROLL + mode, value).apply()

    fun hapticsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HAPTICS, true)

    fun setHapticsEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HAPTICS, value).apply()

    fun tapFocus(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_TAP_FOCUS, true)

    fun setTapFocus(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_TAP_FOCUS, value).apply()

    fun stabAuto(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STAB_AUTO, true)

    fun setStabAuto(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STAB_AUTO, value).apply()

    // "infinity" = focus fixe infini (AF off) | "spot" = AF sur tap (AF ponctuel)
    fun focusMode(context: Context): String {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FOCUS_MODE, "spot") ?: "spot"
        return if (v == "infinity") "spot" else v // legacy: infinity -> spot (défaut AF+tap)
    }

    fun setFocusMode(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FOCUS_MODE, value).apply()

    fun flashStep(context: Context): Int {
        val v = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_FLASH, 2).coerceIn(0, 3)
        return if (v == 3) 2 else v // la torche n'est pas mémorisée : retour flash auto
    }

    fun setFlashStep(context: Context, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_FLASH, (if (value == 3) 2 else value).coerceIn(0, 3)).apply()

    /** Mode NDF post-capture (bouton caméra distinct) : 0 = OFF, 1 = ON, 2 = NDF auto. */
    fun ndfToggle(context: Context): Int =
        NdfToggle.normaliser(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_NDF_TOGGLE, NdfToggle.DEFAULT))

    /**
     * Persiste la DERNIÈRE POSITION UTILISATEUR du toggle NDF. Aucun chemin de détection n'appelle
     * cette fonction : une détection (ou son absence) ne doit jamais changer le réglage.
     */
    fun setNdfToggle(context: Context, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_NDF_TOGGLE, NdfToggle.normaliser(value)).apply()

    /**
     * Dossier d'export local (SAF, écriture) — section « Export local » de l'écran Réglages
     * (`PublishFolderSection`). Clé courante depuis l'unification de `t_58fd9e4b` : c'est elle
     * qui gagne, les anciennes clés ne servent que de repli en lecture (voir [publishTargetUri]).
     */
    fun publishFolderUri(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PUBLISH_FOLDER, null)

    fun setPublishFolderUri(context: Context, value: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (value == null) remove(KEY_PUBLISH_FOLDER) else putString(KEY_PUBLISH_FOLDER, value)
        }.apply()
    }

    /**
     * Dossier d'export EFFECTIF : une seule source de vérité pour l'écran Réglages ET l'export.
     *
     * Migration `t_58fd9e4b` — trois niveaux, dans cet ordre :
     *  1. `publish_folder_uri` (clé courante, écrite par la sélection de Ric) ;
     *  2. `onedrive_tree_uri` (ancienne clé de l'export, avant « Export local ») ;
     *  3. `out_dir_uri` (ancienne cible des bons de travail, fiche WO) — LUE SEULEMENT.
     * Aucune de ces deux dernières n'est plus écrite : elles restent lisibles pendant une version
     * pour ne perdre aucun réglage existant, puis seront retirées. Personne ne doit relire ces
     * clés séparément : c'est ce qui avait produit « l'écran qui ne pilote rien » (revue C9).
     */
    fun publishTargetUri(context: Context): String? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return PublishFolder.resolveFromPrefs { p.getString(it, null) }
    }

    /** Ancienne cible des bons de travail (`out_dir_uri`) — lecture seule, migration en cours. */
    fun legacyOutDirUri(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_OUT_DIR, null)

    /**
     * Synchro automatique à l'ouverture. Défaut OFF : aucun envoi ne doit surprendre au démarrage.
     * Ce réglage ne choisit AUCUN dossier (règle R2) : sans dossier défini, il ne se passe rien.
     */
    fun publishAutoOnOpen(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PUBLISH_AUTO_ON_OPEN, false)

    fun setPublishAutoOnOpen(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PUBLISH_AUTO_ON_OPEN, value).apply()

    /**
     * Écrit le dossier de publication : clé courante + miroir de compatibilité `onedrive_tree_uri`.
     *
     * `null` = « Oublier » : efface **tous** les niveaux de [PublishFolder.TARGET_KEYS], y compris
     * l'ancienne `out_dir_uri`. Ne vider que les deux premières laissait le 3e niveau gagner à la
     * relecture : l'ancien dossier revenait dans la fiche WO et l'export continuait d'écrire dedans
     * alors que l'écran affichait « Non défini » (revue round 1). Une sélection neuve efface aussi
     * les niveaux hérités, sinon un oubli ultérieur les ferait réapparaître.
     */
    fun setPublishTarget(context: Context, value: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            PublishFolder.TARGET_KEYS.forEach { remove(it) }
            if (value != null) {
                putString(KEY_PUBLISH_FOLDER, value)
                putString(KEY_ONEDRIVE_URI, value)
            }
        }.apply()
    }

    /** Dernier export local : Pair(timestampMs, message) ou null si jamais. */
    fun exportLastSync(context: Context): Pair<Long, String>? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ts = p.getLong(KEY_ONEDRIVE_LAST_TS, -1L)
        if (ts < 0) return null
        return ts to (p.getString(KEY_ONEDRIVE_LAST_MSG, "") ?: "")
    }

    fun setExportLastSync(context: Context, message: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_ONEDRIVE_LAST_TS, System.currentTimeMillis())
            .putString(KEY_ONEDRIVE_LAST_MSG, message)
            .apply()

    fun autoCompress(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_COMPRESS, false)

    fun setAutoCompress(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_COMPRESS, value).apply()

    /** Qualité JPEG des dérivés compressés (60–95, pas de 5). Défaut 75 (reco OCR étendue t_115279ee). */
    fun optQuality(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_OPT_QUALITY, 75).coerceIn(60, 85)

    /** Qualité utilisée pour générer le scans_opt courant (-1 = inconnue/legacy). */
    fun builtOptQuality(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_OPT_BUILT_QUALITY, -1)

    fun setBuiltOptQuality(context: Context, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_OPT_BUILT_QUALITY, value).apply()

    /** Position du 2e déclencheur (fractions 0..1 de l'écran). Défaut : droite, au-dessus de la barre. */
    fun secondShutterPos(context: Context): Pair<Float, Float> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return (p.getFloat(KEY_SECOND_SHUTTER_X, 0.82f)) to (p.getFloat(KEY_SECOND_SHUTTER_Y, 0.62f))
    }

    fun setSecondShutterPos(context: Context, x: Float, y: Float) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SECOND_SHUTTER_X, x.coerceIn(0f, 1f))
            .putFloat(KEY_SECOND_SHUTTER_Y, y.coerceIn(0f, 1f))
            .apply()

    /** Position du panneau d'options caméra (fractions 0..1, 1 = bord droit/bas). Défaut : haut à droite. */
    fun optionsPanelPos(context: Context): Pair<Float, Float> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getFloat(KEY_OPTS_PANEL_X, 1f) to p.getFloat(KEY_OPTS_PANEL_Y, 0.04f)
    }

    fun setOptionsPanelPos(context: Context, x: Float, y: Float) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_OPTS_PANEL_X, x.coerceIn(0f, 1f))
            .putFloat(KEY_OPTS_PANEL_Y, y.coerceIn(0f, 1f))
            .apply()

    fun setOptQuality(context: Context, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_OPT_QUALITY, value.coerceIn(60, 85)).apply()

    fun autoAnalyze(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_ANALYZE, false)

    fun setAutoAnalyze(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_ANALYZE, value).apply()

    /** Disposition PDF de partage : "2x2" (défaut), "2x1", "2x3", "1". */
    fun pdfLayout(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PDF_LAYOUT, "2x2") ?: "2x2"

    fun setPdfLayout(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_PDF_LAYOUT, value).apply()

    /** Qualité PDF de partage : maxDim px. Défaut 1280 (Standard). Migration unique : les anciennes installs (défaut 800) passent à 1280. */
    fun pdfQualityMaxDim(context: Context): Int {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_PDF_QUALITY_MIG1280, false)) {
            p.edit().putInt(KEY_PDF_QUALITY, 1280).putBoolean(KEY_PDF_QUALITY_MIG1280, true).apply()
            return 1280
        }
        return p.getInt(KEY_PDF_QUALITY, 1280)
    }

    fun setPdfQualityMaxDim(context: Context, value: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_PDF_QUALITY, value).apply()

    /**
     * Dernier format de partage choisi (carte NDF 11) : la clé d'un [ShareFormat].
     *
     * La validation passe par [ShareFormat.fromKey] : il n'y a **pas** de liste de clés en double
     * ici, donc un format ajouté (Fichiers du groupe, ZIP… ) se mémorise sans autre changement.
     */
    fun shareFormat(context: Context): String =
        ShareFormat.fromKey(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SHARE_FORMAT, null),
        ).key

    /**
     * Style d'export HTML : « capture » (mise en page façon PDF), « ndf » (récap notes de frais),
     * ou "" = auto (choisi selon que la sélection contient des fiches NDF).
     */
    fun shareHtmlStyle(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SHARE_HTML_STYLE, "") ?: ""

    fun setShareHtmlStyle(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SHARE_HTML_STYLE, value).apply()

    fun setShareFormat(context: Context, value: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SHARE_FORMAT, value).apply()

    /** Assistance cadrage : ligne d'horizon + lecture de l'angle (défaut OFF). */
    fun niveauEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NIVEAU, false)

    fun setNiveauEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NIVEAU, value).apply()

    /**
     * Indicateur « droit » de l'horizon gyro (P5.2) : expose l'angle d'horizon DÉJÀ calculé pour le
     * niveau (`horizonTilt`) comme une pastille compacte dans la chip d'état de l'overlay, sans
     * afficher la grande ligne d'horizon. Défaut ON : c'est l'exposition de l'existant décidée par
     * Ric, pas une fonctionnalité nouvelle.
     */
    fun levelBadgeEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_LEVEL_BADGE, true)

    fun setLevelBadgeEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LEVEL_BADGE, value).apply()

    /** Grille de cadrage (tiers + diagonales), défaut OFF. */
    fun gridEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GRID, false)

    fun setGridEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_GRID, value).apply()

    /**
     * Mode de détection document : [DOC_DETECT_OFF] (défaut), [DOC_DETECT_OPENCV], [DOC_DETECT_MLKIT].
     * Migration unique : l'ancien booléen `doc_detect_enabled = true` devient le mode OpenCV.
     */
    fun docDetectMode(context: Context): Int {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean(KEY_DOC_DETECT_MODE_MIGRATED, false)) {
            val mode = if (p.contains(KEY_DOC_DETECT_MODE)) {
                p.getInt(KEY_DOC_DETECT_MODE, DOC_DETECT_OFF)
            } else if (p.getBoolean(KEY_DOC_DETECT, false)) {
                DOC_DETECT_OPENCV
            } else {
                DOC_DETECT_OFF
            }.coerceIn(DOC_DETECT_OFF, DOC_DETECT_MLKIT)
            p.edit().putInt(KEY_DOC_DETECT_MODE, mode).putBoolean(KEY_DOC_DETECT_MODE_MIGRATED, true).apply()
            return mode
        }
        return p.getInt(KEY_DOC_DETECT_MODE, DOC_DETECT_OFF).coerceIn(DOC_DETECT_OFF, DOC_DETECT_MLKIT)
    }

    /**
     * Marge appliquée au cadre détecté, en pourcentage de sa taille.
     *
     * Positive : le cadre prend un peu plus large que le contour trouvé (2 à 5 % utile, 10 max).
     * Négative : il resserre. Défaut +3 % : les coins d'un ticket sont souvent légèrement à
     * l'intérieur du contour réel.
     */
    fun docFrameMargin(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_DOC_FRAME_MARGIN, MARGIN_DEFAUT)
            .coerceIn(MARGIN_MIN, MARGIN_MAX)

    fun setDocFrameMargin(context: Context, pct: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_DOC_FRAME_MARGIN, pct.coerceIn(MARGIN_MIN, MARGIN_MAX)).apply()
    }

    const val MARGIN_DEFAUT = 3f
    const val MARGIN_MIN = -5f
    const val MARGIN_MAX = 10f

    fun setDocDetectMode(context: Context, mode: Int) {
        val m = mode.coerceIn(DOC_DETECT_OFF, DOC_DETECT_MLKIT)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_DOC_DETECT_MODE, m)
            .putBoolean(KEY_DOC_DETECT_MODE_MIGRATED, true)
            .putBoolean(KEY_DOC_DETECT, m != DOC_DETECT_OFF) // compat lecture legacy
            .apply()
    }

    /** Compat : la détection est-elle active (un des deux analyseurs) ? */
    fun docDetectEnabled(context: Context): Boolean = docDetectMode(context) != DOC_DETECT_OFF

    fun setDocDetectEnabled(context: Context, value: Boolean) =
        setDocDetectMode(context, if (value) DOC_DETECT_OPENCV else DOC_DETECT_OFF)

    /** Sensibilité de détection de contours OCV : 0 = Faible, 1 = Normale (défaut), 2 = Élevée. */
    /**
     * Prior de forme rigide de l'overlay (P3) — **flag de terrain, OFF par défaut** : le tracker
     * reste alors exactement celui validé en P2. À retirer du code après la session S22/S25
     * (décision Ric, plan #198).
     */
    fun overlayRigidPrior(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OVERLAY_RIGID, false)

    fun setOverlayRigidPrior(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OVERLAY_RIGID, value).apply()

    /**
     * Capture « shake » de calibration gyro (P4.2) — **outil de terrain, OFF par défaut**. Tant
     * qu'aucune capture n'a été faite pour un modèle, `ImuCalibration.byModel` reste vide et le
     * repli identité s'applique (aucune constante inventée).
     */
    fun gyroCalibCapture(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_GYRO_CALIB, false)

    fun setGyroCalibCapture(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_GYRO_CALIB, value).apply()

    fun barcodesEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_BARCODES, true)

    fun setBarcodesEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_BARCODES, value).apply()

    /** Version de maj que l'utilisateur a refusée via « Plus tard » (ex. "0.7.1"). */
    fun updateDismissedVersion(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_UPDATE_DISMISSED, null)

    fun setUpdateDismissedVersion(context: Context, version: String?) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (version == null) remove(KEY_UPDATE_DISMISSED) else putString(KEY_UPDATE_DISMISSED, version)
        }.apply()

    /** Horodatage (ms) de la dernière vérification de mise à jour aboutie. */
    fun updateLastCheckAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_UPDATE_CHECK_AT, 0L)

    fun setUpdateLastCheckAt(context: Context, value: Long) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_UPDATE_CHECK_AT, value).apply()

    /**
     * Économie caméra : coupe la caméra (veille de l'écran caméra) après inactivité.
     * Opt-in (défaut OFF) — la veille peut surprendre au premier usage.
     */
    fun ecoCameraEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ECO_CAMERA, false)

    fun setEcoCameraEnabled(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ECO_CAMERA, value).apply()

    /**
     * Recadrage auto (quad détecté appliqué aux rendus). DÉFAUT OFF : une capture est cadrée
     * telle qu'elle a été prise ; le recadrage est manuel. Le quad reste mémorisé (#quad) et
     * ce réglage le réactive sans perte.
     */
    fun autoCrop(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CROP, false)

    fun setAutoCrop(context: Context, value: Boolean) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO_CROP, value).apply()

    /** Seuil d'inactivité avant veille caméra, en secondes (défaut 60 s, borné). */
    fun ecoCameraTimeout(context: Context): Int =
        EcoIdle.clampTimeout(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_ECO_CAMERA_TIMEOUT, EcoIdle.DEFAULT_TIMEOUT_S)
        )

    fun setEcoCameraTimeout(context: Context, seconds: Int) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_ECO_CAMERA_TIMEOUT, EcoIdle.clampTimeout(seconds)).apply()

    /**
     * Quelles images accompagner un envoi : les fichiers de `scans/` (originaux), ceux de
     * `scans_opt/` (dérivés compressés `_c`), ou les deux.
     *
     * Deux réglages distincts, parce que les deux chemins n'ont pas la même cible :
     * - partage ([shareImageSet]) : ce qui part vers une app tierce — défaut compressé, le lot
     *   reste léger et lisible ;
     * - synchronisation locale ([exportImageSet]) : ce qui est écrit dans le dossier SAF —
     *   défaut les deux, c'est ce que l'export fait depuis toujours.
     */
    fun shareImageSet(context: Context): ImageSet =
        ImageSet.shareDefaultFromKey(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SHARE_IMAGE_SET, null))

    fun setShareImageSet(context: Context, value: ImageSet) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SHARE_IMAGE_SET, value.key).apply()

    fun exportImageSet(context: Context): ImageSet =
        ImageSet.fromKey(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_EXPORT_IMAGE_SET, null))

    fun setExportImageSet(context: Context, value: ImageSet) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_EXPORT_IMAGE_SET, value.key).apply()
}

/**
 * Jeu d'images d'un envoi. [COMPRESSEES] désigne les dérivés `scans_opt/` (même nom de fichier,
 * suffixe `_c` au dépôt) ; [LES_DEUX] double chaque capture, ce qui a un coût en poids assumé.
 */
enum class ImageSet(val key: String, val label: String) {
    ORIGINALES("orig", "Originales"),
    COMPRESSEES("opt", "Compressées"),
    LES_DEUX("both", "Les deux");

    /** Vrai si les originaux de `scans/` font partie du lot. */
    val hasOriginals: Boolean get() = this != COMPRESSEES

    /** Vrai si les dérivés de `scans_opt/` font partie du lot. */
    val hasCompressed: Boolean get() = this != ORIGINALES

    companion object {
        /** Défaut du partage : compressé (lot léger, lisible). */
        val SHARE_DEFAULT = COMPRESSEES

        /** Défaut de la synchro locale : les deux (comportement historique de l'export). */
        val EXPORT_DEFAULT = LES_DEUX

        fun fromKey(key: String?): ImageSet = when (key) {
            ORIGINALES.key -> ORIGINALES
            COMPRESSEES.key -> COMPRESSEES
            LES_DEUX.key -> LES_DEUX
            else -> EXPORT_DEFAULT
        }

        fun shareDefaultFromKey(key: String?): ImageSet = when (key) {
            ORIGINALES.key -> ORIGINALES
            COMPRESSEES.key -> COMPRESSEES
            LES_DEUX.key -> LES_DEUX
            else -> SHARE_DEFAULT
        }
    }
}
