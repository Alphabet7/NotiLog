package com.prabhjot.lipo

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Variant(val id: Long, val title: String, val price: Int, val compareAt: Int?, val available: Boolean)
data class Product(val title: String, val image: String?, val variants: List<Variant>)

/**
 * CNHL's shop runs on Shopify, which serves every product as plain JSON. The shop only lists the Canadian
 * warehouse (and CAD prices) for Canadian visitors, so every request asks for country=CA.
 */
object CnhlStore {
    fun product(handle: String): Product {
        val c = URL("https://chinahobbyline.com/products/$handle.js?country=CA").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Cookie", "localization=CA; cart_currency=CAD")
            when (val code = c.responseCode) {
                200 -> Unit
                404 -> throw IOException("CNHL no longer lists this pack")
                429 -> throw IOException("CNHL's store is busy, trying again later")
                else -> throw IOException("CNHL's store answered with error $code")
            }
            val text = c.inputStream.bufferedReader().use { it.readText() }
            val product = runCatching { parse(text) }.getOrElse { throw IOException("CNHL's store sent something unexpected") }
            // Never log US dollars as Canadian ones.
            if (product.variants.any { it.title.substringBefore("/").trim() == "US" }) throw IOException("CNHL's store sent US prices, so this check was skipped")
            return product
        } finally {
            c.disconnect()
        }
    }

    private fun parse(text: String): Product {
        val o = JSONObject(text)
        val vs = o.getJSONArray("variants")
        return Product(
            title = o.getString("title"),
            image = if (o.isNull("featured_image")) null else o.getString("featured_image").let { if (it.startsWith("//")) "https:$it" else it },
            variants = (0 until vs.length()).map { i ->
                val v = vs.getJSONObject(i)
                Variant(v.getLong("id"), v.getString("title"), v.getInt("price"), if (v.isNull("compare_at_price")) null else v.getInt("compare_at_price"), v.getBoolean("available"))
            },
        )
    }

    /** The linked variant, else the Canadian warehouse, else whatever is first. */
    fun pick(p: Product, wanted: Long?): Variant? =
        p.variants.firstOrNull { it.id == wanted } ?: p.variants.firstOrNull { it.title.startsWith("CA") } ?: p.variants.firstOrNull()

    /** The same pack shipped from overseas. */
    fun globalTwin(p: Product, v: Variant): Variant? =
        if (!v.title.startsWith("CA")) null else p.variants.firstOrNull { it.title == v.title.replaceFirst("CA", "Global") }
}
