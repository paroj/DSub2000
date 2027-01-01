package github.paroj.dsub2000.donation;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * FLOSS builds do not include Play Billing and never offer donations in the changelog.
 */
public final class DonationProvider {
    private static final DonationController NO_OP_CONTROLLER = new DonationController() {
        @Override
        public void attach(Activity activity, ViewGroup container) {
            container.setVisibility(View.GONE);
        }

        @Override
        public void detach() {
        }

        @Override
        public void refresh() {
        }
    };

    private DonationProvider() {
    }

    public static DonationController create(Context context) {
        return NO_OP_CONTROLLER;
    }

    public static void refresh(Context context) {
    }
}
