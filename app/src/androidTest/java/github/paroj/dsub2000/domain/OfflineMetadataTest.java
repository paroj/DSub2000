package github.paroj.dsub2000.domain;

import junit.framework.TestCase;

import static github.paroj.dsub2000.domain.MusicDirectory.Entry.resolveTagText;

public class OfflineMetadataTest extends TestCase {
	public void testMisdecodedArtistMatchesCacheFolder() {
		// Captured from Android for the Latin-1 artist tag "Break Out The Crazy\n".
		String artist = "Break Out The Crazy";
		assertEquals(artist, resolveTagText("䉲敡欠併琠周攠䍲慺礊", artist));
		assertEquals(artist, resolveTagText(artist + "\n", artist));
	}

	public void testDifferentTrackArtistOverridesAlbumFolder() {
		assertEquals("周杰倫", resolveTagText("周杰倫", "Various Artists"));
		assertEquals("Guest", resolveTagText("Guest", "Various Artists"));
		assertEquals("䉲敡欠併琠周攠䍲慺礊", resolveTagText("䉲敡欠併琠周攠䍲慺礊", "Various Artists"));
	}

	public void testMissingMetadata() {
		assertEquals("Album", resolveTagText(null, "Album"));
		assertEquals("Title", resolveTagText(" \n", "Title"));
		assertEquals("周杰倫", resolveTagText("周杰倫", null));
		assertNull(resolveTagText(null, null));
	}
}
