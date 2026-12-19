package com.ric.scantoutv5.wo

/** TVA intracommunautaire française calculée depuis le SIREN (formule officielle). */
fun tvaFrFromSiren(sirenRaw: String): String? {
    val s = sirenRaw.filter { it.isDigit() }
    if (s.length != 9) return null
    val siren = s.toLong()
    val key = (12 + 3 * (siren % 97)) % 97
    return "FR%02d%s".format(key, s)
}
