package github.paroj.dsub2000.activity;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import github.paroj.dsub2000.service.DownloadService;

/**
 * Asking for a service that has not been created yet must not sleep on the UI thread. The
 * service's onCreate() is itself queued on that thread, so waiting for it there can never
 * succeed and only freezes the screen until the wait gives up.
 */
public class DownloadServiceLookupTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activityRule =
            new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void lookupReturnsImmediatelyWhileTheServiceStarts() throws Exception {
        SubsonicFragmentActivity activity = activityRule.getActivity();
        activity.getDownloadService();
        DownloadService live = awaitInstance();
        assertNotNull("Download service is running", live);

        Field instance = DownloadService.class.getDeclaredField("instance");
        instance.setAccessible(true);
        onMain(() -> instance.set(null, null));
        try {
            AtomicLong elapsed = new AtomicLong();
            AtomicReference<DownloadService> found = new AtomicReference<>();
            onMain(() -> {
                long start = SystemClock.elapsedRealtime();
                found.set(activity.getDownloadService());
                elapsed.set(SystemClock.elapsedRealtime() - start);
            });

            assertNull("A service that is still starting is not returned", found.get());
            assertTrue("Lookup blocked for " + elapsed.get() + " ms while the service starts",
                    elapsed.get() < 200);
        } finally {
            if (live != null) {
                onMain(() -> instance.set(null, live));
            }
        }
    }

    private static DownloadService awaitInstance() throws InterruptedException {
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        DownloadService service = DownloadService.getInstance();
        while (service == null && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(20);
            service = DownloadService.getInstance();
        }
        return service;
    }

    private static void onMain(CheckedRunnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                action.run();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    private interface CheckedRunnable {
        void run() throws Exception;
    }
}
