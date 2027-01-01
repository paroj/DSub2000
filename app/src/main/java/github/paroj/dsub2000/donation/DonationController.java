package github.paroj.dsub2000.donation;

import android.app.Activity;
import android.view.ViewGroup;

/**
 * Hosts the optional Play Store donation UI for a single dialog.
 */
public interface DonationController {
    /**
     * Attach the donation UI to the supplied container. Implementations may show or hide the
     * container asynchronously; the container is initially {@link android.view.View#GONE}.
     */
    void attach(Activity activity, ViewGroup container);

    /**
     * Remove the donation UI and stop listening for purchase updates.
     */
    void detach();

    /**
     * Refresh purchase ownership if it is not already known to be a supporter.
     */
    void refresh();
}
