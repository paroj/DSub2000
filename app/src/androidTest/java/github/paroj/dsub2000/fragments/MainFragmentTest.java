package github.paroj.dsub2000.fragments;

import android.content.Intent;
import android.content.SharedPreferences;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.adapter.SectionAdapter;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;

public class MainFragmentTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity =
            new ActivityTestRule<>(SubsonicFragmentActivity.class, true, false);

    @Test
    public void recentShortcutsKeepTheirPositionsInBothModes() throws Throwable {
        SubsonicFragmentActivity host = activity.launchActivity(
                new Intent().putExtra(Constants.INTENT_EXTRA_FRAGMENT_TYPE, "Home"));
        activity.runOnUiThread(() -> {
            MainFragment home = (MainFragment) host.getCurrentFragment();
            SharedPreferences prefs = Util.getPreferences(host);
            boolean initial = prefs.getBoolean(Constants.PREFERENCES_KEY_MAIN_SHOW_SONGS, false);
            try {
                home.onShowSongsChanged(false);
                checkGrid(home, R.string.main_albums_newest, R.string.main_albums_recent);
                home.onShowSongsChanged(true);
                checkGrid(home, R.string.main_songs_newest, R.string.main_songs_recent);
            } finally {
                home.onShowSongsChanged(initial);
            }
        });
    }

    private static void checkGrid(MainFragment home, int newest, int recent) {
        SectionAdapter<Integer> adapter = home.getCurrentAdapter();
        assertEquals(newest, (int) adapter.getItemForPosition(1));
        assertEquals(recent, (int) adapter.getItemForPosition(2));

        GridLayoutManager grid = (GridLayoutManager) home.recyclerView.getLayoutManager();
        GridLayoutManager.SpanSizeLookup spans = grid.getSpanSizeLookup();
        int columns = grid.getSpanCount();
        assertEquals(columns, spans.getSpanSize(0));
        assertEquals(1, spans.getSpanSize(1));
        int last = adapter.getItemCount() - 1;
        assertEquals((last - 1) % columns == 0 ? columns : 1, spans.getSpanSize(last));
    }
}
