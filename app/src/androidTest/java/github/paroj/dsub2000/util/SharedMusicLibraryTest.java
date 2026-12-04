package github.paroj.dsub2000.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import github.paroj.dsub2000.service.OfflineMusicService;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@SdkSuppress(minSdkVersion = 30)
public class SharedMusicLibraryTest {
    @Test
    public void sharedTrackAppearsOfflineAndCacheCleanerSkipsIt() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root = context.getCacheDir();
        File source = File.createTempFile("dsub-cache-cleaner", ".wav", root);
        File artist = new File(root, source.getName() + "-artist");
        File target = new File(new File(artist, "album"), "fixture.wav");
        String key = "test:" + UUID.randomUUID();
        try {
            Files.write(source.toPath(), SharedMusicRemovalTest.silentWav());
            SharedMusic.publish(context, key, source, target, root, "audio/wav", () -> false);
            File song = SharedMusic.find(context, key);
            assertNotNull(song);
            var service = new OfflineMusicService();
            assertTrue(service.getIndexes(null, true, context, null).getArtists().stream()
                    .anyMatch(entry -> song.getParentFile().getParent().equals(entry.getId())));
            var directory = service.getMusicDirectory(song.getParent(), "album", true, context, null);
            assertEquals(1, directory.getChildren().size());
            assertEquals(song.getPath(), directory.getChildren().get(0).getId());
            List<File> candidates = new ArrayList<>();
            new CacheCleaner(context, null).findCandidatesForDeletion(song, candidates, candidates, candidates);
            assertTrue(candidates.isEmpty());
        } finally {
            File song = SharedMusic.find(context, key);
            if (song != null) {
                SharedMusic.remove(context, song);
            }
            Files.deleteIfExists(source.toPath());
        }
    }
}
