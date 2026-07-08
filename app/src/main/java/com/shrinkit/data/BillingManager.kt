package com.shrinkit.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

class BillingManager(private val context: Context) : PurchasesUpdatedListener {

    companion object {
        private const val UNLIMITED_SKU = "shrinkit_unlimited"
        private const val FREE_COMPRESSIONS_PER_DAY = 3
    }

    private val _billingClient = BillingClient.newBuilder(context)
        .setListener(this)
        .enablePendingPurchases()
        .build()

    private val _isPremium = MutableStateFlow(false)
    val isPremium: StateFlow<Boolean> = _isPremium.asStateFlow()

    private val _purchasesUpdated = Channel<BillingResult>(Channel.BUFFERED)
    val purchasesUpdated = _purchasesUpdated.receiveAsFlow()

    private var productDetails: ProductDetails? = null

    init {
        connectToBilling()
    }

    private fun connectToBilling() {
        _billingClient.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    queryProductDetails()
                    queryExistingPurchases()
                }
            }

            override fun onBillingServiceDisconnected() {
                // Retry connection with exponential backoff
            }
        })
    }

    private fun queryProductDetails() {
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(UNLIMITED_SKU)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()

        _billingClient.queryProductDetailsAsync(params) { billingResult, details ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && details.isNotEmpty()) {
                productDetails = details.first()
            }
        }
    }

    private fun queryExistingPurchases() {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        _billingClient.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val isPurchased = purchases.any { purchase ->
                    purchase.products.contains(UNLIMITED_SKU) &&
                            purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                }
                _isPremium.value = isPurchased
            }
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        val details = productDetails ?: return
        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken
            ?: details.oneTimePurchaseOfferDetails?.let { "" }
            ?: return

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .apply {
                if (offerToken.isNotEmpty()) {
                    setOfferToken(offerToken)
                }
            }
            .build()

        val billingFlowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        _billingClient.launchBillingFlow(activity, billingFlowParams)
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (purchase in purchases) {
                if (purchase.products.contains(UNLIMITED_SKU) &&
                    purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                ) {
                    _isPremium.value = true
                    // Acknowledge the purchase
                    if (!purchase.isAcknowledged) {
                        _billingClient.acknowledgePurchase(
                            com.android.billingclient.api.AcknowledgePurchaseParams.newBuilder()
                                .setPurchaseToken(purchase.purchaseToken)
                                .build()
                        ) { _ -> }
                    }
                }
            }
        }
        _purchasesUpdated.trySend(billingResult)
    }

    fun getDailyCompressionAllowance(): Pair<Int, Int> {
        return if (_isPremium.value) {
            Int.MAX_VALUE to Int.MAX_VALUE
        } else {
            FREE_COMPRESSIONS_PER_DAY to FREE_COMPRESSIONS_PER_DAY
        }
    }

    fun destroy() {
        _billingClient.endConnection()
    }
}
