package github.paroj.dsub2000.fragments;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LibraryActionsTest {
    @Test
    public void feedNeedsAWebAddressWithAHost() {
        assertTrue(SelectPodcastsFragment.validFeedUrl("https://example.org/podcast?format=rss"));
        assertTrue(SelectPodcastsFragment.validFeedUrl("http://localhost:8000/rss"));
        assertFalse(SelectPodcastsFragment.validFeedUrl("http://"));
        assertFalse(SelectPodcastsFragment.validFeedUrl("example.org/feed.xml"));
        assertFalse(SelectPodcastsFragment.validFeedUrl("file:///feed.xml"));
    }
}
