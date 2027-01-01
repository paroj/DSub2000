package github.paroj.dsub2000.donation;

import android.content.Context;

/**
 * Creates Google Play donation controllers and starts ownership checks before the changelog
 * is opened.
 */
public final class DonationProvider {
    private static GooglePlayDonationRepository repository;

    private DonationProvider() {
    }

    public static DonationController create(Context context) {
        return new GooglePlayDonationController(context, getRepository(context));
    }

    public static void refresh(Context context) {
        getRepository(context).refresh();
    }

    private static synchronized GooglePlayDonationRepository getRepository(Context context) {
        if (repository == null) {
            repository = new GooglePlayDonationRepository(context.getApplicationContext());
        }
        return repository;
    }
}
