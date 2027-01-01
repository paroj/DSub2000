package github.paroj.dsub2000.adapter;

import androidx.test.rule.ActivityTestRule;

import org.junit.Rule;
import org.junit.Test;

import java.util.Collections;

import github.paroj.dsub2000.R;
import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.domain.SearchResult;

import static org.junit.Assert.assertEquals;

public class SearchAdapterTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> rule = new ActivityTestRule<>(SubsonicFragmentActivity.class);

    @Test
    public void filteredSectionsShowAllMatchesAndKeepTheirHeader() throws Throwable {
        rule.runOnUiThread(() -> {
            Entry album = new Entry("album");
            album.setDirectory(true);
            SearchResult result = new SearchResult(Collections.emptyList(),
                    Collections.singletonList(album), Collections.nCopies(12, new Entry("track")));
            SearchAdapter all = adapter(result, R.id.filter_all);
            assertEquals(2 + 1 + 10, all.getItemCount());
            SearchAdapter songs = adapter(result, R.id.filter_songs);
            assertEquals(1 + 12, songs.getItemCount());
            assertEquals(SectionAdapter.VIEW_TYPE_HEADER, songs.getItemViewType(0));
            assertEquals(EntryGridAdapter.VIEW_TYPE_SONG, songs.getItemViewType(12));
            assertEquals(2, adapter(result, R.id.filter_albums).getItemCount());
            assertEquals(12, result.getSongs().size());
        });
    }

    private SearchAdapter adapter(SearchResult result, int filter) {
        return new SearchAdapter(rule.getActivity(), result, null, true, filter, null);
    }
}
