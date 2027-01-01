package github.paroj.dsub2000.donation;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Toast;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingResult;

import java.lang.ref.WeakReference;

import github.paroj.dsub2000.R;

/**
 * Binds the Google Play donation footer to one changelog dialog.
 */
final class GooglePlayDonationController implements DonationController,
        GooglePlayDonationRepository.Listener {
    private final Context context;
    private final GooglePlayDonationRepository repository;

    private WeakReference<Activity> activityReference;
    private ViewGroup container;
    private Button donateButton;
    private boolean attached;
    private boolean purchaseLaunching;

    GooglePlayDonationController(Context context, GooglePlayDonationRepository repository) {
        this.context = context.getApplicationContext();
        this.repository = repository;
    }

    @Override
    public void attach(Activity activity, ViewGroup container) {
        detach();

        this.activityReference = new WeakReference<>(activity);
        this.container = container;

        View footer = LayoutInflater.from(activity).inflate(R.layout.donation_footer, container, false);
        container.removeAllViews();
        container.addView(footer);
        donateButton = footer.findViewById(R.id.donation_button);
        donateButton.setOnClickListener(view -> launchPurchase());

        attached = true;
        repository.addListener(this);
        updateFooter();
        repository.refresh();
    }

    @Override
    public void detach() {
        attached = false;
        repository.removeListener(this);
        if (container != null) {
            container.removeAllViews();
            container.setVisibility(View.GONE);
        }
        container = null;
        donateButton = null;
        activityReference = null;
        purchaseLaunching = false;
    }

    @Override
    public void refresh() {
        repository.refresh();
    }

    @Override
    public void onDonationStateChanged() {
        updateFooter();
    }

    @Override
    public void onPurchaseFinished(GooglePlayDonationRepository.PurchaseOutcome outcome) {
        purchaseLaunching = false;
        updateFooter();

        switch (outcome) {
            case COMPLETED:
                showToast(R.string.donation_thank_you);
                break;
            case PENDING:
                showToast(R.string.donation_pending);
                break;
            case FAILED:
                showToast(R.string.donation_failed);
                break;
            case CANCELLED:
                break;
        }
    }

    private void launchPurchase() {
        Activity activity = getActivity();
        if (activity == null || !repository.isEligible() || purchaseLaunching) {
            updateFooter();
            return;
        }

        purchaseLaunching = true;
        updateFooter();

        BillingResult result = repository.launchPurchase(activity);
        if (result == null) {
            purchaseLaunching = false;
            repository.refresh();
            updateFooter();
            return;
        }
        if (result.getResponseCode() != BillingClient.BillingResponseCode.OK) {
            purchaseLaunching = false;
            if (result.getResponseCode() == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
                repository.refresh();
            } else {
                showToast(R.string.donation_failed);
            }
            updateFooter();
        }
    }

    private void updateFooter() {
        if (!attached) {
            return;
        }

        if (!repository.isEligible()) {
            container.setVisibility(View.GONE);
            return;
        }

        String price = repository.getFormattedPrice();
        if (price != null && !price.isEmpty()) {
            donateButton.setText(context.getString(R.string.donation_footer_button_with_price, price));
        } else {
            donateButton.setText(R.string.donation_footer_button);
        }
        donateButton.setEnabled(!purchaseLaunching);
        container.setVisibility(View.VISIBLE);
    }

    private Activity getActivity() {
        return activityReference != null ? activityReference.get() : null;
    }

    private void showToast(int messageRes) {
        Activity activity = getActivity();
        if (activity != null && !activity.isFinishing()) {
            Toast.makeText(activity, messageRes, Toast.LENGTH_SHORT).show();
        }
    }
}
