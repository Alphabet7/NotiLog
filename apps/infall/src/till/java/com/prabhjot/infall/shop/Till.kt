package com.prabhjot.infall.shop

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/** Google Play's till. It takes the money; this only asks what is on sale, what was bought, and remembers the answer for when there is no network. */
class Till(context: Context) : Shop, PurchasesUpdatedListener {
    private val prefs = context.getSharedPreferences("shop", Context.MODE_PRIVATE)
    override val shelf = Shelf().apply { open = prefs.getBoolean("paid", false) }
    private val main = Handler(Looper.getMainLooper())
    private val client = BillingClient.newBuilder(context).setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection().build()
    private var item: ProductDetails? = null
    private var calling = false
    /** What to do once Google Play has answered. */
    private var then: (() -> Unit)? = null
    private var sorry: String? = null

    override fun look() = reach { ask(false) }

    override fun restore() { shelf.note = null; shelf.busy = true; reach(SILENT) { ask(true) } }

    override fun buy(from: Activity) {
        shelf.note = null; shelf.busy = true
        reach(SILENT) {
            price {
                val p = item
                if (p == null) { say(SILENT); return@price }
                val one = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(p)
                p.oneTimePurchaseOfferDetails?.offerToken?.let { one.setOfferToken(it) }
                val r = client.launchBillingFlow(from, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(one.build())).build())
                if (r.responseCode != BillingClient.BillingResponseCode.OK) finished(r, null)
            }
        }
    }

    override fun close() { client.endConnection() }

    /** Runs [work] once Google Play is on the line; says [otherwise] if it can't be reached. */
    private fun reach(otherwise: String? = null, work: () -> Unit) {
        if (client.isReady) { work(); return }
        if (then == null || otherwise != null) { then = work; sorry = otherwise }
        if (calling) return
        calling = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) { main.post { calling = false; val w = then; val no = sorry; then = null; sorry = null; if (r.responseCode == BillingClient.BillingResponseCode.OK) w?.invoke() else if (no != null) say(no) } }
            override fun onBillingServiceDisconnected() { main.post { calling = false; val no = sorry; then = null; sorry = null; if (no != null) say(no) } }
        })
    }

    private fun say(what: String?) { shelf.busy = false; shelf.note = what }

    private fun price(after: () -> Unit = {}) {
        val wanted = QueryProductDetailsParams.Product.newBuilder().setProductId(ITEM).setProductType(BillingClient.ProductType.INAPP).build()
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(wanted)).build()) { _, found ->
            main.post { found.productDetailsList.firstOrNull()?.let { item = it; shelf.price = it.oneTimePurchaseOfferDetails?.formattedPrice }; after() }
        }
    }

    private fun ask(loud: Boolean) {
        price()
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { r, list ->
            main.post {
                if (r.responseCode != BillingClient.BillingResponseCode.OK) { if (loud) say(SILENT); return@post }
                // this is the whole truth, so a refund closes it again
                val mine = settle(list); keep(mine); shelf.busy = false
                if (loud && !mine && shelf.note != WAITING) shelf.note = "This Google account hasn't bought it yet."
            }
        }
    }

    private fun keep(paid: Boolean) { shelf.open = paid; prefs.edit().putBoolean("paid", paid).apply() }

    /** True when one of [list] is ours and paid for. Google gives the money back if a purchase isn't acknowledged in three days. */
    private fun settle(list: List<Purchase>): Boolean {
        val ours = list.filter { ITEM in it.products }
        val paid = ours.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        paid.filter { !it.isAcknowledged }.forEach { client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(it.purchaseToken).build()) { } }
        // any other note stays: this also runs right after Google's sheet has closed with one
        if (paid.isNotEmpty()) shelf.note = null
        else if (ours.any { it.purchaseState == Purchase.PurchaseState.PENDING }) shelf.note = WAITING
        else if (shelf.note == WAITING) shelf.note = null
        return paid.isNotEmpty()
    }

    override fun onPurchasesUpdated(r: BillingResult, list: MutableList<Purchase>?) { main.post { finished(r, list) } }

    private fun finished(r: BillingResult, list: List<Purchase>?) {
        shelf.busy = false
        when (r.responseCode) {
            BillingClient.BillingResponseCode.OK -> if (settle(list.orEmpty())) keep(true)
            BillingClient.BillingResponseCode.USER_CANCELED -> shelf.note = null
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restore()
            else -> shelf.note = "Google Play couldn't finish that. Try again in a moment."
        }
    }

    private companion object {
        /** The product's id in the Play Console. It can never be changed or used again there. */
        const val ITEM = "the_real_one"
        const val WAITING = "Google Play is waiting for your payment. It opens by itself once that's through."
        const val SILENT = "Google Play isn't answering. Check that you're online and signed in to it, then try again."
    }
}
