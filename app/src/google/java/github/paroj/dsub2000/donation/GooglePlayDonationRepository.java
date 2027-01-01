package github.paroj.dsub2000.donation;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesResponseListener;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import github.paroj.dsub2000.util.Util;

/**
 * App-scoped Google Play Billing state for the changelog donation footer.
 *
 * <p>The donation is a one-time, non-consumable purchase. After Play confirms and acknowledges
 * the purchase, a permanent local flag suppresses the footer regardless of later refunds or
 * revocations. Play ownership is only consulted while that flag is unset, primarily to restore
 * support after a reinstall or on another device.</p>
 */
final class GooglePlayDonationRepository implements PurchasesUpdatedListener {
    static final String PRODUCT_ID = "support_dsub";

    private static final String PREF_SUPPORTER = "google_play_donation_supporter";

    enum State {
        UNKNOWN,
        ELIGIBLE,
        HIDDEN
    }

    enum PurchaseOutcome {
        COMPLETED,
        PENDING,
        CANCELLED,
        FAILED
    }

    interface Listener {
        void onDonationStateChanged();

        void onPurchaseFinished(PurchaseOutcome outcome);
    }

    private final SharedPreferences preferences;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final BillingClient billingClient;

    private State state = State.UNKNOWN;
    private ProductDetails productDetails;
    private boolean connecting;
    private boolean checking;
    private boolean acknowledging;
    private boolean hasPendingPurchase;

    GooglePlayDonationRepository(Context context) {
        Context appContext = context.getApplicationContext();
        preferences = Util.getPreferences(appContext);
        if (isSupporter()) {
            state = State.HIDDEN;
        }

        PendingPurchasesParams pendingPurchases = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build();
        billingClient = BillingClient.newBuilder(appContext)
                .setListener(this)
                .enablePendingPurchases(pendingPurchases)
                .enableAutoServiceReconnection()
                .build();
    }

    boolean isSupporter() {
        return preferences.getBoolean(PREF_SUPPORTER, false);
    }

    boolean isEligible() {
        return state == State.ELIGIBLE && !isSupporter();
    }

    ProductDetails getProductDetails() {
        return productDetails;
    }

    String getFormattedPrice() {
        if (productDetails == null) {
            return null;
        }
        List<ProductDetails.OneTimePurchaseOfferDetails> offers =
                productDetails.getOneTimePurchaseOfferDetailsList();
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        return offers.get(0).getFormattedPrice();
    }

    void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    void refresh() {
        if (isSupporter()) {
            updateState(State.HIDDEN);
            return;
        }
        if (checking || acknowledging) {
            return;
        }

        checking = true;
        if (billingClient.isReady()) {
            queryPurchases();
            return;
        }
        if (connecting) {
            return;
        }

        connecting = true;
        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(BillingResult billingResult) {
                postToMain(() -> {
                    connecting = false;
                    if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                        queryPurchases();
                    } else {
                        checking = false;
                    }
                });
            }

            @Override
            public void onBillingServiceDisconnected() {
                postToMain(() -> {
                    connecting = false;
                    checking = false;
                });
            }
        });
    }

    BillingResult launchPurchase(Activity activity) {
        if (!isEligible() || productDetails == null || hasPendingPurchase || acknowledging) {
            return null;
        }
        if (!billingClient.isReady()) {
            refresh();
            return null;
        }
        List<ProductDetails.OneTimePurchaseOfferDetails> offers =
                productDetails.getOneTimePurchaseOfferDetailsList();
        if (offers == null || offers.isEmpty()) {
            return null;
        }
        String offerToken = offers.get(0).getOfferToken();
        if (offerToken == null || offerToken.isEmpty()) {
            return null;
        }

        BillingFlowParams.ProductDetailsParams productDetailsParams =
                BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(productDetails)
                        .setOfferToken(offerToken)
                        .build();
        BillingFlowParams flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(productDetailsParams))
                .build();
        return billingClient.launchBillingFlow(activity, flowParams);
    }

    @Override
    public void onPurchasesUpdated(BillingResult billingResult, List<Purchase> purchases) {
        postToMain(() -> handlePurchasesUpdated(billingResult, purchases));
    }

    private void queryPurchases() {
        if (!billingClient.isReady()) {
            checking = false;
            return;
        }
        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build();
        billingClient.queryPurchasesAsync(params, new PurchasesResponseListener() {
            @Override
            public void onQueryPurchasesResponse(BillingResult billingResult, List<Purchase> purchases) {
                postToMain(() -> handleOwnedPurchases(billingResult, purchases));
            }
        });
    }

    private void handleOwnedPurchases(BillingResult billingResult, List<Purchase> purchases) {
        if (billingResult.getResponseCode() != BillingClient.BillingResponseCode.OK) {
            checking = false;
            return;
        }
        if (isSupporter()) {
            checking = false;
            updateState(State.HIDDEN);
            return;
        }

        Purchase purchased = null;
        Purchase pending = null;
        if (purchases != null) {
            for (Purchase purchase : purchases) {
                if (!containsDonationProduct(purchase)) {
                    continue;
                }
                if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                    purchased = purchase;
                } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                    pending = purchase;
                }
            }
        }

        if (purchased != null) {
            hasPendingPurchase = false;
            updateState(State.HIDDEN);
            handleOwnedPurchase(purchased, false);
            return;
        }
        if (pending != null) {
            hasPendingPurchase = true;
            updateState(State.HIDDEN);
            checking = false;
            return;
        }

        hasPendingPurchase = false;
        if (productDetails != null) {
            updateState(State.ELIGIBLE);
            checking = false;
        } else {
            queryProductDetails();
        }
    }

    private void queryProductDetails() {
        if (!billingClient.isReady()) {
            checking = false;
            return;
        }
        QueryProductDetailsParams.Product product = QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT_ID)
                .setProductType(BillingClient.ProductType.INAPP)
                .build();
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(product))
                .build();
        billingClient.queryProductDetailsAsync(params, (billingResult, queryResult) -> postToMain(() -> {
            if (billingResult.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                checking = false;
                return;
            }

            ProductDetails found = null;
            if (queryResult != null && queryResult.getProductDetailsList() != null) {
                for (ProductDetails details : queryResult.getProductDetailsList()) {
                    if (PRODUCT_ID.equals(details.getProductId())) {
                        found = details;
                        break;
                    }
                }
            }

            if (found == null || found.getOneTimePurchaseOfferDetailsList() == null
                    || found.getOneTimePurchaseOfferDetailsList().isEmpty()) {
                productDetails = null;
                updateState(State.HIDDEN);
                checking = false;
                return;
            }

            productDetails = found;
            updateState(hasPendingPurchase ? State.HIDDEN : State.ELIGIBLE);
            checking = false;
        }));
    }

    private void handlePurchasesUpdated(BillingResult billingResult, List<Purchase> purchases) {
        int responseCode = billingResult.getResponseCode();
        if (responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            refresh();
            return;
        }
        if (responseCode == BillingClient.BillingResponseCode.USER_CANCELED) {
            notifyPurchaseFinished(PurchaseOutcome.CANCELLED);
            return;
        }
        if (responseCode != BillingClient.BillingResponseCode.OK) {
            notifyPurchaseFinished(PurchaseOutcome.FAILED);
            return;
        }

        Purchase purchased = null;
        Purchase pending = null;
        if (purchases != null) {
            for (Purchase purchase : purchases) {
                if (!containsDonationProduct(purchase)) {
                    continue;
                }
                if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                    purchased = purchase;
                } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                    pending = purchase;
                }
            }
        }

        if (purchased != null) {
            hasPendingPurchase = false;
            updateState(State.HIDDEN);
            handleOwnedPurchase(purchased, true);
        } else if (pending != null) {
            hasPendingPurchase = true;
            updateState(State.HIDDEN);
            notifyPurchaseFinished(PurchaseOutcome.PENDING);
        } else {
            notifyPurchaseFinished(PurchaseOutcome.FAILED);
        }
    }

    private void handleOwnedPurchase(Purchase purchase, boolean fromPurchaseFlow) {
        if (isSupporter()) {
            checking = false;
            updateState(State.HIDDEN);
            return;
        }
        if (purchase.isAcknowledged()) {
            latchSupporter(fromPurchaseFlow);
            return;
        }
        if (acknowledging) {
            return;
        }

        acknowledging = true;
        AcknowledgePurchaseParams params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.getPurchaseToken())
                .build();
        billingClient.acknowledgePurchase(params, billingResult -> postToMain(() -> {
            acknowledging = false;
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                latchSupporter(fromPurchaseFlow);
            } else {
                updateState(State.HIDDEN);
                checking = false;
                if (fromPurchaseFlow) {
                    notifyPurchaseFinished(PurchaseOutcome.FAILED);
                }
            }
        }));
    }

    private void latchSupporter(boolean fromPurchaseFlow) {
        boolean stored = preferences.edit().putBoolean(PREF_SUPPORTER, true).commit();
        updateState(State.HIDDEN);
        checking = false;
        if (fromPurchaseFlow) {
            notifyPurchaseFinished(stored ? PurchaseOutcome.COMPLETED : PurchaseOutcome.FAILED);
        }
    }

    private static boolean containsDonationProduct(Purchase purchase) {
        List<Purchase.Product> products = purchase.getProductsList();
        if (products == null) {
            return false;
        }
        for (Purchase.Product product : products) {
            if (PRODUCT_ID.equals(product.getProductId())) {
                return true;
            }
        }
        return false;
    }

    private void updateState(State newState) {
        if (state == newState) {
            return;
        }
        state = newState;
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onDonationStateChanged();
        }
    }

    private void notifyPurchaseFinished(PurchaseOutcome outcome) {
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onPurchaseFinished(outcome);
        }
    }

    private void postToMain(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            mainHandler.post(runnable);
        }
    }
}
