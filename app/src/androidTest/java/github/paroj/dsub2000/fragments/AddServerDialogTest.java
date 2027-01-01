package github.paroj.dsub2000.fragments;

import android.content.SharedPreferences;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.ServerInfo;
import github.paroj.dsub2000.domain.ServerTestContext;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.*;

public class AddServerDialogTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> rule = new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void validationAndCancellationLeaveNoServerBehind() throws Throwable {
        rule.runOnUiThread(() -> {
            SubsonicFragmentActivity activity = rule.getActivity();
            int count = Util.getServerCount(activity);
            AddServerDialog form = new AddServerDialog();
            form.showNow(activity.getSupportFragmentManager(), AddServerDialog.RESULT);
            AlertDialog dialog = (AlertDialog) form.requireDialog();
            EditText address = dialog.findViewById(R.id.server_address);
            EditText username = dialog.findViewById(R.id.server_user);
            EditText password = dialog.findViewById(R.id.server_password);
            username.setText("listener");
            password.setText("example");
            for (String invalid : new String[]{"", "http://example.org", "https://name@example.org", "ftp://example.org"}) {
                address.setText(invalid);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(dialog.isShowing());
                assertEquals(count, Util.getServerCount(activity));
            }
            address.setText("music.example.org");
            dialog.findViewById(R.id.server_more).performClick();
            assertTrue(dialog.findViewById(R.id.server_advanced).isShown());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertEquals(count, Util.getServerCount(activity));
        });
    }

    @Test
    public void pingDoesNotReplaceSavedCredentialsOrServerInfo() {
        SubsonicFragmentActivity activity = rule.getActivity();
        SharedPreferences saved = Util.getPreferences(activity);
        String password = Constants.PREFERENCES_KEY_PASSWORD + 1;
        String original = saved.getString(password, null);
        ServerTestContext draft = new ServerTestContext(activity);
        assertFalse(Util.getPreferences(draft).contains(password));
        Util.getPreferences(draft).edit().putString(password, "example").apply();
        ServerInfo info = new ServerInfo();
        info.saveServerInfo(draft, 1, true);
        assertSame(info, ServerInfo.getServerInfo(draft, 1));
        assertNotSame(info, ServerInfo.getServerInfo(activity, 1));
        assertEquals(original, saved.getString(password, null));
    }
}
