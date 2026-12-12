package com.sovereign.storyweaver.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Maps configured product ids to plans. Empty ids hide the upgrade UI, so an
 * unconfigured build behaves exactly like the free app.
 */
object BillingPlanConfig {
    fun plans(standard: String, ultra: String): Map<String, String> = buildMap {
        if (standard.isNotBlank()) put("standard", standard.trim())
        if (ultra.isNotBlank()) put("ultra", ultra.trim())
    }
}

/**
 * Optional Play subscription flow. Product ids are configuration (BuildConfig,
 * empty -> feature hidden). The proxy verifies the purchase token
 * ([verifyOnProxy]); the client only forwards it, acknowledges the purchase
 * after verification, and never grants entitlement itself.
 */
class BillingManager(
    context: Context,
    private val productIds: Map<String, String>,
    private val scope: CoroutineScope,
    private val verifyOnProxy: suspend (token: String, productId: String) -> Boolean,
    private val onVerified: () -> Unit
) : PurchasesUpdatedListener {

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases()
        .build()

    private val details = LinkedHashMap<String, ProductDetails>()

    val isConfigured: Boolean get() = productIds.isNotEmpty()

    /** Connects and fetches product details; [onReady] reports availability. */
    fun connect(onReady: (Boolean) -> Unit = {}) {
        if (!isConfigured) {
            onReady(false)
            return
        }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProducts(onReady)
                } else {
                    Log.w(TAG, "Billing setup failed: ${result.responseCode}")
                    onReady(false)
                }
            }

            override fun onBillingServiceDisconnected() = onReady(false)
        })
    }

    private fun queryProducts(onReady: (Boolean) -> Unit) {
        val products = productIds.values.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        client.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(products).build()
        ) { result, productDetailsList ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetailsList.forEach { details[it.productId] = it }
                onReady(details.isNotEmpty())
            } else {
                Log.w(TAG, "Product query failed: ${result.responseCode}")
                onReady(false)
            }
        }
    }

    /** Starts the Play purchase sheet for [plan] (key of [productIds]). */
    fun launch(activity: Activity, plan: String) {
        val productId = productIds[plan] ?: return
        val productDetails = details[productId] ?: return
        val offerToken = productDetails.subscriptionOfferDetails?.firstOrNull()?.offerToken
        val productDetailsParams =
            BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(productDetails)
                .apply { if (offerToken != null) setOfferToken(offerToken) }
                .build()
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()
        val result = client.launchBillingFlow(activity, params)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            Log.w(TAG, "Billing flow not launched: ${result.responseCode}")
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        if (result.responseCode != BillingClient.BillingResponseCode.OK || purchases == null) {
            return
        }
        purchases.forEach { purchase ->
            if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return@forEach
            val productId = purchase.products.firstOrNull() ?: return@forEach
            scope.launch {
                val verified = verifyOnProxy(purchase.purchaseToken, productId)
                if (!verified) {
                    Log.w(TAG, "Purchase verification failed: $productId")
                    return@launch
                }
                if (!purchase.isAcknowledged) {
                    client.acknowledgePurchase(
                        AcknowledgePurchaseParams.newBuilder()
                            .setPurchaseToken(purchase.purchaseToken)
                            .build()
                    ) { ack -> Log.i(TAG, "Purchase acknowledged: ${ack.responseCode}") }
                }
                onVerified()
            }
        }
    }

    fun release() {
        runCatching { client.endConnection() }
    }

    companion object {
        private const val TAG = "StoryWeaver"
    }
}
