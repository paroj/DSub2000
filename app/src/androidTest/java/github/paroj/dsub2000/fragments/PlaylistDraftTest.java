package github.paroj.dsub2000.fragments;

import android.app.Instrumentation;
import android.widget.EditText;

import androidx.fragment.app.DialogFragment;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlaylistDraftTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity = new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void unsavedPlaylistNameSurvivesActivityRecreation() {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        SubsonicFragmentActivity original = activity.getActivity();
        AtomicReference<String> owner = new AtomicReference<>();
        test.runOnMainSync(() -> {
            SubsonicFragment parent = original.getCurrentFragment();
            owner.set(parent.getTag());
            parent.createNewPlaylist(Collections.singletonList(new Entry("1")), false);
            parent.getChildFragmentManager().executePendingTransactions();
            nameField(parent).setText("Weekend draft");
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
                assertEquals("Weekend draft", nameField(parent).getText().toString());
            } finally {
                restored.finish();
            }
        });
    }

    private EditText nameField(SubsonicFragment parent) {
        DialogFragment dialog = (DialogFragment) parent.getChildFragmentManager().findFragmentByTag("createPlaylist");
        assertNotNull(dialog);
        assertTrue(dialog.requireDialog().isShowing());
        return dialog.requireDialog().findViewById(R.id.save_playlist_name);
    }
}
