package github.paroj.dsub2000.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.SharedMusic;
import github.paroj.dsub2000.util.SilentBackgroundTask;
import github.paroj.dsub2000.util.Util;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

@SdkSuppress(minSdkVersion = 30)
public class SharedMusicDownloadTest {
    @Test
    public void pinnedDownloadPublishesAndRemovesStagingFolders() throws Exception {
        exerciseDownload(true, false, false);
    }

    @Test
    public void playingDownloadKeepsStagingUntilPlaybackStops() throws Exception {
        exerciseDownload(true, true, false);
    }

    @Test
    public void normalCacheUsesPrivateStorage() throws Exception {
        exerciseDownload(false, false, false);
    }

    @Test
    public void retriesPublishWithoutDownloadingAgain() throws Exception {
        exerciseDownload(true, false, true);
    }

    private void exerciseDownload(boolean pin, boolean playing, boolean retry) throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = Util.getPreferences(context);
        String setting = Constants.PREFERENCES_KEY_SAVE_TO_MUSIC;
        boolean previous = prefs.getBoolean(setting, false);
        instrumentation.runOnMainSync(() -> prefs.edit().putBoolean(setting, true).apply());
        String artist = "dsub-download-test-" + System.nanoTime();
        MusicDirectory.Entry song = new MusicDirectory.Entry(artist);
        song.setTitle("Silent Track");
        song.setArtist(artist);
        song.setAlbum("Album");
        song.setPath(artist + "/Album/track.wav");
        song.setSuffix(retry ? "unrecognizedfixture" : "wav");
        song.setDuration(1);
        File cover = File.createTempFile("dsub-shared-cover", ".jpg", context.getCacheDir());
        Files.write(cover.toPath(), new byte[]{1, 2, 3});
        song.setCoverArt(cover.getPath());
        DownloadFile download = new DownloadFile(context, song, pin);
        try {
            download.setPlaying(playing);
            java.util.concurrent.atomic.AtomicInteger connections = new java.util.concurrent.atomic.AtomicInteger();
            OfflineMusicService source = new OfflineMusicService() {
                @Override
                public HttpURLConnection getDownloadInputStream(Context context, MusicDirectory.Entry song,
                        long offset, int bitrate, SilentBackgroundTask task) throws Exception {
                    connections.incrementAndGet();
                    byte[] wav = silentWav();
                    return new HttpURLConnection(new URL("http://localhost/fixture")) {
                        @Override public void connect() {}
                        @Override public void disconnect() {}
                        @Override public boolean usingProxy() { return false; }
                        @Override public int getResponseCode() { return HTTP_OK; }
                        @Override public int getContentLength() { return wav.length; }
                        @Override public InputStream getInputStream() { return new ByteArrayInputStream(wav); }
                    };
                }
            };
            download.runDownload(source, true);
            if (retry) {
                assertTrue(download.isFailed());
                assertFalse(download.isFailedMax());
                assertNull(download.getSharedUri());
                song.setContentType(android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension("wav"));
                download.runDownload(source, true);
                assertEquals(1, connections.get());
            }
            assertTrue(download.isCompleteFileAvailable());
            if (!pin) {
                assertNull(download.getSharedUri());
                assertTrue(download.getCompleteFile().isFile());
                return;
            }

            assertNotNull(download.getSharedUri());
            File album = download.getPartialFile().getParentFile();
            File artistFolder = album.getParentFile();
            assertEquals(playing, download.getPartialFile().isFile());
            assertEquals(playing, album.isDirectory());
            download.setPlaying(false);
            assertFalse(download.getPartialFile().exists());
            assertFalse(album.exists());
            assertFalse(artistFolder.exists());
            File sharedCover = FileUtil.getOfflineSongArtFile(context, download.getSharedTrack().file());
            assertEquals(cover.length(), sharedCover.length());
        } finally {
            download.setPlaying(false);
            SharedMusic.Track shared = download.getSharedTrack();
            if (shared != null) {
                SharedMusic.remove(context, shared.file());
                Files.deleteIfExists(FileUtil.getOfflineSongArtFile(context, shared.file()).toPath());
            }
            Files.deleteIfExists(FileUtil.getOfflineSongArtFile(context,
                    FileUtil.getSongFiles(context, song).save()).toPath());
            Files.deleteIfExists(cover.toPath());
            download.delete();
            instrumentation.runOnMainSync(() -> prefs.edit().putBoolean(setting, previous).apply());
        }
    }

    private static byte[] silentWav() {
        int size = 1600;
        return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + size)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(16000)
                .putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(size).array();
    }
}
