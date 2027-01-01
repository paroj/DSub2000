package github.paroj.dsub2000.util;

import android.content.Context;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.service.DownloadFile;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PlaylistPinsTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final int server = Util.getActiveServer(context);
    private final String first = UUID.randomUUID().toString();
    private final String second = UUID.randomUUID().toString();
    private DownloadFile file;
    private List<DownloadFile> songs;

    @Before
    public void setUp() {
        Entry song = new Entry(first);
        song.setTitle(first);
        song.setSuffix("mp3");
        file = new DownloadFile(context, song, true);
        songs = Collections.singletonList(file);
        SyncUtil.addSyncedPlaylist(context, first);
    }

    private void save() throws Exception {
        File saved = file.getSaveFile();
        assertTrue(saved.getParentFile().isDirectory() || saved.getParentFile().mkdirs());
        assertTrue(saved.createNewFile());
    }

    @After
    public void tearDown() {
        SyncUtil.removeSyncedPlaylist(context, first, server);
        SyncUtil.removeSyncedPlaylist(context, second, server);
        file.delete();
    }

    @Test
    public void startingAndStoppingSyncPreservesExistingPin() throws Exception {
        save();
        assertTrue(SyncUtil.claimPlaylistPins(context, server, first, songs));
        SyncUtil.removeSyncedPlaylist(context, first, server);
        assertTrue(file.isSaved());
        assertFalse(SyncUtil.claimPlaylistPins(context, server, first, songs));
    }

    @Test
    public void keepingAnAlreadySyncedTrackOverridesSync() throws Exception {
        SyncUtil.claimPlaylistPins(context, server, first, songs);
        save();
        SyncUtil.keepOffline(context, songs);
        SyncUtil.claimPlaylistPins(context, server, first, songs);
        SyncUtil.retainPlaylistPins(context, server, first, Collections.emptyList());
        assertTrue(file.isSaved());
    }

    @Test
    public void onlyLastPlaylistReleasesSharedTrackToCache() throws Exception {
        SyncUtil.claimPlaylistPins(context, server, first, songs);
        save();
        SyncUtil.addSyncedPlaylist(context, second);
        SyncUtil.claimPlaylistPins(context, server, second, songs);
        SyncUtil.removeSyncedPlaylist(context, first, server);
        assertTrue(file.isSaved());
        SyncUtil.retainPlaylistPins(context, server, second, Collections.emptyList());
        assertFalse(file.isSaved());
        assertTrue(file.getCompleteFile().exists());
    }
}
