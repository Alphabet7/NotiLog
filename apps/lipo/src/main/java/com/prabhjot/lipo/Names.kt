package com.prabhjot.lipo

import java.util.Locale

/** Turns the store's long titles into something readable: "4S 9500mAh 90C" + "Racing · EC5". */
data class PackName(val main: String, val detail: String, val count: Int)

fun packName(title: String, variant: String): PackName {
    fun find(re: String, s: String = title) = Regex(re, RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(1)
    val cells = find("""\b(\d+)S\b""")
    val mah = find("""(\d+)\s*mAh""")
    val c = find("""\b(\d+)C\b""")
    val count = (find("""(\d+)\s*Packs?\b""", variant) ?: find("""(\d+)\s*Packs?\b"""))?.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val main = listOfNotNull(cells?.let { "${it}S" }, mah?.let { "${it}mAh" }, c?.let { "${it}C" })
    val series = find("""CNHL\s+(.*?)\s*(?:Series\s*)?\d+\s*mAh""")?.trim()?.ifEmpty { null }
    val plug = find("""with\s+(\S+)\s+Plug""")
    val detail = listOfNotNull(
        series,
        plug,
        if (title.contains("hard case", true) || title.contains("hardcase", true)) "hard case" else null,
        if (count > 1) "$count packs" else null,
    ).joinToString(" · ")
    return if (main.size < 2) PackName(title, detail, count) else PackName(main.joinToString(" "), detail, count)
}

fun warehouse(variant: String): String = when (val w = variant.substringBefore("/").trim()) {
    "CA" -> "Canada"
    "" , "Default Title" -> "CNHL"
    else -> w
}

fun money(cents: Int): String = String.format(Locale.CANADA, "$%,.2f", cents / 100.0)

/** "150", "$149.99" or "149,99" to cents. */
fun parseMoney(s: String): Int? =
    s.trim().removePrefix("$").trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 100_000 }?.let { Math.round(it * 100).toInt() }

data class PackLink(val handle: String, val variantId: Long?)

/** Every CNHL product link in some pasted or shared text. */
fun findLinks(text: String): List<PackLink> =
    Regex("""https?://\S+""").findAll(text).mapNotNull { m ->
        val url = m.value
        if (!Regex("""^https?://(www\.)?chinahobbyline\.com/""", RegexOption.IGNORE_CASE).containsMatchIn(url)) return@mapNotNull null
        val handle = Regex("""/products/([A-Za-z0-9_%-]+)""").find(url)?.groupValues?.get(1) ?: return@mapNotNull null
        PackLink(handle, Regex("""[?&]variant=(\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull())
    }.distinct().toList()
