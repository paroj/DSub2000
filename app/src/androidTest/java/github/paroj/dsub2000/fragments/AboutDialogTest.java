package github.paroj.dsub2000.fragments;

import android.app.Instrumentation;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import github.paroj.dsub2000.BuildConfig;
import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.viewmodel.AboutStorageViewModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AboutDialogTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity = new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void aboutAndFaqSurviveRecreationWithTheSameStorageScan() {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        SubsonicFragmentActivity original = activity.getActivity();
        AtomicReference<AboutStorageViewModel> scan = new AtomicReference<>();
        AtomicReference<String> owner = new AtomicReference<>();
        test.runOnMainSync(() -> {
            SubsonicFragment parent = original.getCurrentFragment();
            owner.set(parent.getTag());
            AboutDialog about = new AboutDialog();
            about.showNow(parent.getChildFragmentManager(), "about");
            scan.set(new ViewModelProvider(about).get(AboutStorageViewModel.class));
            TextView version = about.requireDialog().findViewById(R.id.about_version);
            assertTrue(version.getText().toString().contains(BuildConfig.VERSION_NAME));
            if ("floss".equals(BuildConfig.FLAVOR)) {
                assertEquals(View.GONE, about.requireDialog().findViewById(R.id.about_donation).getVisibility());
            }
            about.requireDialog().findViewById(R.id.about_faq).performClick();
            about.getChildFragmentManager().executePendingTransactions();
        });

        Instrumentation.ActivityMonitor monitor = test.addMonitor(SubsonicFragmentActivity.class.getName(), null, false);
        test.runOnMainSync(original::recreate);
        SubsonicFragmentActivity restored = (SubsonicFragmentActivity) test.waitForMonitorWithTimeout(monitor, 10000);
        assertNotNull(restored);
        test.waitForIdleSync();
        test.runOnMainSync(() -> {
            try {
                // getCurrentFragment() follows the active toolbar, not necessarily the dialog owner.
                SubsonicFragment parent = (SubsonicFragment) restored.getSupportFragmentManager()
                        .findFragmentByTag(owner.get());
                assertNotNull(parent);
                FragmentManager children = parent.getChildFragmentManager();
                AboutDialog about = (AboutDialog) children.findFragmentByTag("about");
                assertNotNull(about);
                assertTrue(about.requireDialog().isShowing());
                assertSame(scan.get(), new ViewModelProvider(about).get(AboutStorageViewModel.class));
                DialogFragment faq = (DialogFragment) about.getChildFragmentManager().findFragmentByTag("faq");
                assertNotNull(faq);
                assertTrue(faq.requireDialog().isShowing());
                faq.dismissNow();
                about.requireDialog().findViewById(R.id.about_changelog).performClick();
                about.getChildFragmentManager().executePendingTransactions();
                DialogFragment notes = (DialogFragment) about.getChildFragmentManager().findFragmentByTag("changelog");
                assertNotNull(notes);
                assertTrue(notes.requireDialog().isShowing());
            } finally {
                restored.finish();
            }
        });
    }
}
