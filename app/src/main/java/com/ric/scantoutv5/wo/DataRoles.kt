package com.ric.scantoutv5.wo

/**
 * Ce que les DONNÉES d'une base disent d'elles-mêmes : quelle table porte les machines, où est
 * le technicien, où sont les dates.
 *
 * L'app ne doit pas dépendre de noms de tables codés en dur : sur une base la table des machines
 * s'appelle « wo », sur une autre « IB », et son numéro de série peut être en première ou en
 * troisième colonne. Ce qui ne change pas, c'est le FORMAT des valeurs — un numéro de série est
 * alphanumérique et long, une date est une date, un GTIN est numérique et fait 13 ou 14 chiffres.
 *
 * Chaque rôle combine deux signaux : le libellé de la colonne et la forme de ses valeurs. Le
 * format pèse plus lourd, un intitulé seul ne prouvant rien. Fonctions pures, testables en JVM.
 */
object DataRoles {

    enum class Role(val libelle: String) {
        MACHINE_SN("numéro de série de machine"),
        TECHNICIEN("technicien"),
        DATE("date"),
        GTIN("code produit (GTIN)"),
        MODELE("modèle de machine"),
        CLIENT("client"),
    }

    /** Proposition : cette colonne de cette table porte ce rôle, avec la raison affichable. */
    data class Hit(
        val role: Role,
        val tableId: String,
        val tableLabel: String,
        val fieldId: String,
        val fieldLabel: String,
        val score: Double,
        val raison: String,
    )

    // ── Formes de valeurs ────────────────────────────────────────────────────────────────
    private val RE_DATE_ISO = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val RE_DATE_FR = Regex("""^\d{1,2}/\d{1,2}/\d{4}$""")
    private val RE_GTIN = Regex("""^\d{13,14}$""")
    private val RE_SN = Regex("""^[A-Za-z0-9][A-Za-z0-9._-]{5,23}$""")
    private val RE_MODELE = Regex("""^[A-Z]{2,6}-[A-Z0-9]{3,}[A-Za-z0-9/.\-]*$""")
    private val RE_NOM = Regex("""^[A-Z][\p{L}'’.\-]+(?: [\p{L}'’.\-]+){0,3}$""")

    private fun part(values: List<String>, p: (String) -> Boolean): Double {
        val v = values.filter { it.isNotBlank() }
        if (v.isEmpty()) return 0.0
        return v.count(p).toDouble() / v.size
    }

    private fun isSn(v: String): Boolean {
        if (!RE_SN.matches(v.trim())) return false
        if (v.contains("@") || v.contains(" ")) return false
        val chiffres = v.count { it.isDigit() }
        val lettres = v.count { it.isLetter() }
        // Un numéro de série mélange lettres et chiffres ; « 00000012 » n'en est pas un.
        return chiffres >= 2 && lettres >= 2
    }

    private fun isMois(v: String) = v.trim().toIntOrNull()?.let { it in 1..12 } == true && v.trim().length <= 2

    // ── Libellés ─────────────────────────────────────────────────────────────────────────
    private fun norm(s: String): String = LinkSuggest.norm(s)

    private fun labelScore(label: String, mots: List<String>): Double {
        val n = norm(label)
        if (n.isEmpty()) return 0.0
        return when {
            mots.any { n == norm(it) } -> 1.0
            mots.any { n.contains(norm(it)) } -> 0.7
            else -> 0.0
        }
    }

    private val MOTS_SN = listOf("serial no", "serial number", "sn", "n de serie", "numero de serie", "num serie", "n serie")
    private val MOTS_TECH = listOf("technicien", "technician", "ajoute par", "intervenant", "modality", "status planif", "agent", "operateur")
    private val MOTS_DATE = listOf("date", "install date", "wty start", "wty end", "pm 20", "produc date", "hq shipment")
    private val MOTS_GTIN = listOf("gtin", "code produit", "ean", "codes produit")
    private val MOTS_MODELE = listOf("modele", "model", "model mes")
    private val MOTS_CLIENT = listOf("client", "customer", "hospital", "nom")

    /**
     * Classe les colonnes d'une base pour un rôle. [format] pèse 2, le libellé 1 : une colonne dont
     * 100 % des valeurs ont la forme attendue bat une colonne bien nommée mais vide de sens.
     */
    fun rank(role: Role, tables: List<TableDef>, rows: (String) -> List<Map<String, String>>, limit: Int = 3): List<Hit> {
        val mots = when (role) {
            Role.MACHINE_SN -> MOTS_SN
            Role.TECHNICIEN -> MOTS_TECH
            Role.DATE -> MOTS_DATE
            Role.GTIN -> MOTS_GTIN
            Role.MODELE -> MOTS_MODELE
            Role.CLIENT -> MOTS_CLIENT
        }
        val test: (String) -> Boolean = when (role) {
            Role.MACHINE_SN -> ::isSn
            Role.GTIN -> { v -> RE_GTIN.matches(v.trim()) }
            Role.DATE -> { v -> RE_DATE_ISO.matches(v.trim()) || RE_DATE_FR.matches(v.trim()) }
            Role.MODELE -> { v -> RE_MODELE.matches(v.trim()) }
            Role.TECHNICIEN -> { v -> RE_NOM.matches(v.trim()) || v.contains(" - ") }
            Role.CLIENT -> { v -> RE_NOM.matches(v.trim()) || v.trim().length >= 3 }
        }
        return tables.asSequence().flatMap { t ->
            val tr = rows(t.id)
            t.fields.asSequence().map { f ->
                // Le seuil porte sur le nombre de valeurs REMPLIES, pas sur leur variété : une
                // colonne qui répète trois fois le même intervenant est parfaitement lisible.
                val remplies = tr.mapNotNull { it[f.id]?.trim() }.filter { it.isNotEmpty() }
                if (remplies.size < 3) return@map null
                val vals = remplies.distinct().take(200)
                val forme = part(vals, test)
                val lab = labelScore(f.label, mots)
                // Une colonne à dominante numérique ne peut pas porter un nom de personne.
                val contredit = role == Role.TECHNICIEN && part(vals) { isSn(it) || isMois(it) } > 0.8
                if (contredit) return@map null
                val score = forme * 2.0 + lab + if (f.key) 0.2 else 0.0
                if (score < 1.0) return@map null
                val raison = when {
                    forme >= 0.8 -> "${(forme * 100).toInt()} % des valeurs ont cette forme"
                    lab >= 0.7 -> "colonne nommée « ${f.label} »"
                    else -> "forme proche"
                }
                Hit(role, t.id, t.label, f.id, f.label, score, raison)
            }.filterNotNull()
        }
            .sortedWith(compareByDescending<Hit> { it.score }.thenBy { it.fieldLabel })
            .take(limit)
            .toList()
    }

    /** Meilleure proposition pour un rôle, ou null si aucune table ne s'y prête. */
    fun best(role: Role, tables: List<TableDef>, rows: (String) -> List<Map<String, String>>): Hit? =
        rank(role, tables, rows, 1).firstOrNull()

    /** Un seul rôle de détection par table : ce à quoi la base sert. */
    fun machineTable(tables: List<TableDef>, rows: (String) -> List<Map<String, String>>): Hit? =
        best(Role.MACHINE_SN, tables, rows)
}
