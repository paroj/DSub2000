package github.paroj.dsub2000.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

@SdkSuppress(minSdkVersion = 30)
public class SharedMusicRemovalTest {
    @Test
    public void removesTrackAndEmptyParents() throws Exception {
        publishAndRemove(false);
    }

    @Test
    public void preservesFolderWithAnotherTrack() throws Exception {
        publishAndRemove(true);
    }

    private void publishAndRemove(boolean keepSibling) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root = context.getCacheDir();
        File source = File.createTempFile("dsub-shared-music-test", ".wav", root);
        File artist = new File(root, source.getName() + "-artist");
        File target = new File(new File(artist, "album"), "track.wav");
        File siblingTarget = new File(artist, "sibling.wav");
        String key = "test:" + UUID.randomUUID();
        File song = null;
        File sibling = null;
        try {
            Files.write(source.toPath(), silentWav());
            SharedMusic.publish(context, key, source, target, root, "audio/wav", () -> false);
            song = SharedMusic.find(context, key);
            assertNotNull(song);
            if (keepSibling) {
                SharedMusic.publish(context, key + ":sibling", source, siblingTarget, root, "audio/wav", () -> false);
                sibling = SharedMusic.find(context, key + ":sibling");
                assertNotNull(sibling);
            }
            assertTrue(SharedMusic.remove(context, song));
            assertFalse(song.exists());
            assertFalse(song.getParentFile().exists());
            if (keepSibling) {
                assertTrue(sibling.isFile());
            } else {
                assertFalse(song.getParentFile().getParentFile().exists());
            }
            assertTrue(SharedMusic.directory().isDirectory());
            assertNull(SharedMusic.find(context, key));
        } finally {
            if (song != null && SharedMusic.track(song) != null) {
                SharedMusic.remove(context, song);
            }
            if (sibling != null) {
                SharedMusic.remove(context, sibling);
            }
            Files.deleteIfExists(source.toPath());
        }
    }

    static byte[] silentWav() {
        int sampleBytes = 1600;
        return ByteBuffer.allocate(44 + sampleBytes).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + sampleBytes)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000)
                .putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(sampleBytes)
                .array();
    }
}
