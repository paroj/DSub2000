package github.paroj.dsub2000.fragments;

import android.app.Instrumentation;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DetailsDialogTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity = new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void songDetailsSurviveRecreationWithTheLastRowIntact() {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        SubsonicFragmentActivity original = activity.getActivity();
        AtomicReference<String> owner = new AtomicReference<>();
        test.runOnMainSync(() -> {
            SubsonicFragment parent = original.getCurrentFragment();
            owner.set(parent.getTag());
            Entry track = new Entry("details-test");
            track.setTitle("Night Crossing");
            track.setDuration(266);
            parent.displaySongInfo(track);
            parent.getChildFragmentManager().executePendingTransactions();
        });

        Instrumentation.ActivityMonitor monitor = test.addMonitor(SubsonicFragmentActivity.class.getName(), null, false);
        test.runOnMainSync(original::recreate);
        SubsonicFragmentActivity restored = (SubsonicFragmentActivity) test.waitForMonitorWithTimeout(monitor, 10000);
        assertNotNull(restored);
        test.waitForIdleSync();
        test.runOnMainSync(() -> {
            try {
                SubsonicFragment parent = (SubsonicFragment) restored.getSupportFragmentManager()
                        .findFragmentByTag(owner.get());
                DetailsDialog dialog = (DetailsDialog) parent.getChildFragmentManager().findFragmentByTag("details");
                assertNotNull(dialog);
                assertTrue(dialog.requireDialog().isShowing());
                LinearLayout rows = dialog.requireDialog().findViewById(R.id.detail_rows);
                TextView title = rows.getChildAt(0).findViewById(R.id.detail_value);
                TextView length = rows.getChildAt(rows.getChildCount() - 1).findViewById(R.id.detail_value);
                assertEquals("Night Crossing", title.getText().toString());
                assertEquals("4:26", length.getText().toString());
            } finally {
                restored.finish();
            }
        });
    }
}
