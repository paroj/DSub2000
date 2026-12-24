package github.paroj.dsub2000.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;

import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.Util;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import github.paroj.dsub2000.util.SilentBackgroundTask;

public class DownloadFileTest {

	private static MusicDirectory.Entry song(String folder) {
		MusicDirectory.Entry song = new MusicDirectory.Entry(folder);
		song.setPath(folder + "/Album/01-Track.mp3");
		song.setTitle("Track");
		song.setArtist("Lazy");
		song.setAlbum("Album");
		song.setTrack(1);
		song.setDiscNumber(1);
		song.setSuffix("mp3");
		song.setTranscodedSuffix("mp3");
		song.setDirectory(false);
		return song;
	}

	private static class AudioServer extends RESTMusicService {
		int attempts;
		long requestedOffset;
		int status = 206;
		String range = "bytes 400-999/1000";
		int bytes = 600;
		boolean fail;

		@Override
		public HttpURLConnection getDownloadInputStream(Context context, MusicDirectory.Entry song, long offset,
				int maxBitrate, SilentBackgroundTask task) throws IOException {
			attempts++;
			requestedOffset = offset;
			if (fail) throw new IOException("Network unavailable");
			return new HttpURLConnection(new URL("http://localhost/stream")) {
				@Override public void connect() {}
				@Override public void disconnect() {}
				@Override public boolean usingProxy() { return false; }
				@Override public int getResponseCode() { return status; }
				@Override public long getContentLengthLong() { return 600; }
				@Override public String getHeaderField(String name) { return "Content-Range".equals(name) ? range : null; }
				@Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[bytes]); }
			};
		}
	}

	private DownloadFile partialTrack() throws IOException {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		MusicDirectory.Entry track = song("resume-" + System.nanoTime());
		track.setDuration(7200);
		track.setBitRate(320);
		DownloadFile file = new DownloadFile(context, track, false);
		assertTrue(file.getPartialFile().getParentFile().mkdirs());
		try (FileOutputStream stream = new FileOutputStream(file.getPartialFile())) {
			stream.write(new byte[400]);
		}
		return file;
	}

	@Test
	public void resumesLongTrackAndReportsWholeFileSize() throws Exception {
		DownloadFile file = partialTrack();
		try {
			AudioServer server = new AudioServer();
			file.downloadNow(server);
			assertEquals(400, server.requestedOffset);
			assertTrue(file.isCompleteFileAvailable());
			assertEquals(1000, file.getCompleteFile().length());
			assertEquals(Long.valueOf(1000), file.getContentLength());
		} finally {
			file.delete();
		}
	}

	@Test
	public void completedDownloadAndPinWaitForPlaybackToReleaseTheFile() throws Exception {
		DownloadFile file = partialTrack();
		try {
			AudioServer server = new AudioServer();
			file.setPlaying(true);
			file.downloadNow(server);
			assertTrue(file.isWorkDone());
			assertFalse(file.isCompleteFileAvailable());
			assertEquals(1000, file.getPartialFile().length());
			file.setPlaying(false);
			assertTrue(file.isCompleteFileAvailable());

			DownloadFile pin = new DownloadFile(file.getContext(), file.getSong(), true);
			pin.setPlaying(true);
			pin.downloadNow(server);
			assertTrue(pin.isWorkDone());
			assertFalse(pin.isSaved());
			pin.setPlaying(false);
			assertTrue(pin.isSaved());
			assertEquals(1000, pin.getSaveFile().length());
			assertEquals(1, server.attempts);
		} finally {
			file.delete();
		}
	}

	@Test
	public void playbackCanReleaseTheFileDuringABlockedTransfer() throws Exception {
		DownloadFile file = partialTrack();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch resume = new CountDownLatch(1);
		AudioServer server = new AudioServer() {
			@Override public HttpURLConnection getDownloadInputStream(Context context, MusicDirectory.Entry song,
					long offset, int maxBitrate, SilentBackgroundTask task) throws IOException {
				started.countDown();
				try {
					if (!resume.await(5, TimeUnit.SECONDS)) throw new IOException("Playback did not release file");
				} catch (InterruptedException interrupted) {
					throw new IOException(interrupted);
				}
				return super.getDownloadInputStream(context, song, offset, maxBitrate, task);
			}
		};
		file.setPlaying(true);
		FutureTask<Void> transfer = new FutureTask<>(() -> file.downloadNow(server), null);
		new Thread(transfer).start();
		try {
			assertTrue(started.await(5, TimeUnit.SECONDS));
			file.setPlaying(false);
			resume.countDown();
			transfer.get(5, TimeUnit.SECONDS);
			assertEquals(1000, file.getCompleteFile().length());
			assertFalse(file.getPartialFile().exists());
		} finally {
			resume.countDown();
			file.delete();
		}
	}

	@Test
	public void fullResponseReplacesPartialAndShortResponseStaysPartial() throws Exception {
		DownloadFile file = partialTrack();
		try {
			AudioServer server = new AudioServer();
			server.bytes = 100;
			file.downloadNow(server);
			assertTrue(file.isFailed());
			assertFalse(file.isCompleteFileAvailable());
			server.status = 200;
			server.range = null;
			server.bytes = 600;
			file.downloadNow(server);
			assertEquals(500, server.requestedOffset);
			assertEquals(600, file.getCompleteFile().length());
			assertEquals(Long.valueOf(600), file.getContentLength());
		} finally {
			file.delete();
		}
	}

	@Test
	public void ioFailuresExhaustRetryBudget() throws Exception {
		DownloadFile file = partialTrack();
		try {
			AudioServer server = new AudioServer();
			server.fail = true;
			while (!file.isFailedMax() && server.attempts < 10) file.downloadNow(server);
			assertTrue(file.isFailedMax());
			assertTrue(server.attempts > 1);
			assertEquals(400, file.getPartialFile().length());
		} finally {
			file.delete();
		}
	}

	@Test
	public void songPathsFollowServerLayout() {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		String folder = "layout-" + System.nanoTime();
		File albumDirectory = new File(FileUtil.getMusicDirectory(context), folder + "/Album");

		DownloadFile downloadFile = new DownloadFile(context, song(folder), false);

		assertEquals(new File(albumDirectory, "01-001-Track.mp3"), downloadFile.getSaveFile());
		assertEquals(new File(albumDirectory, "01-001-Track.partial.mp3"), downloadFile.getPartialFile());
		// Neither file exists, so the complete file falls back to the save path.
		assertEquals(new File(albumDirectory, "01-001-Track.mp3"), downloadFile.getCompleteFile());
	}

	@Test
	public void existingLegacyFileNameIsKept() throws Exception {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		String folder = "legacy-" + System.nanoTime();
		File albumDirectory = new File(FileUtil.getMusicDirectory(context), folder + "/Album");
		File legacy = new File(albumDirectory, "01-Track.mp3");
		assertTrue(albumDirectory.mkdirs());
		assertTrue(legacy.createNewFile());
		try {
			DownloadFile downloadFile = new DownloadFile(context, song(folder), false);

			assertEquals(legacy, downloadFile.getSaveFile());
			assertEquals(new File(albumDirectory, "01-001-Track.partial.mp3"), downloadFile.getPartialFile());
			assertEquals(legacy, downloadFile.getCompleteFile());
		} finally {
			assertTrue(legacy.delete());
			assertTrue(albumDirectory.delete());
			assertTrue(albumDirectory.getParentFile().delete());
		}
	}

	/**
	 * Queue construction answers the legacy file name checks from one listing per
	 * album directory, which must give the same files as checking each path.
	 */
	@Test
	public void batchMatchesSingleSongLookup() throws Exception {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		String legacyFolder = "batch-legacy-" + System.nanoTime();
		File albumDirectory = new File(FileUtil.getMusicDirectory(context), legacyFolder + "/Album");
		File legacy = new File(albumDirectory, "01-Track.mp3");
		File legacyPartial = new File(albumDirectory, "01-Track.partial.mp3");
		assertTrue(albumDirectory.mkdirs());
		assertTrue(legacy.createNewFile());
		assertTrue(legacyPartial.createNewFile());
		try {
			MusicDirectory.Entry legacySong = song(legacyFolder);
			MusicDirectory.Entry otherTrack = song(legacyFolder);
			otherTrack.setTrack(2);
			otherTrack.setPath(legacyFolder + "/Album/02-Track.mp3");
			MusicDirectory.Entry missingAlbum = song("batch-missing-" + System.nanoTime());

			FileUtil.SongFileBatch batch = new FileUtil.SongFileBatch(context);
			for (MusicDirectory.Entry song : new MusicDirectory.Entry[] {legacySong, otherTrack, missingAlbum}) {
				FileUtil.SongFiles expected = FileUtil.getSongFiles(context, song);
				FileUtil.SongFiles actual = batch.get(song);
				assertEquals(expected.save(), actual.save());
				assertEquals(expected.partial(), actual.partial());
				assertEquals(expected.complete(), actual.complete());
			}

			FileUtil.SongFiles legacyFiles = batch.get(legacySong);
			assertEquals(legacy, legacyFiles.save());
			assertEquals(legacyPartial, legacyFiles.partial());
			assertEquals(new File(albumDirectory, "01-001-Track.complete.mp3"), legacyFiles.complete());
		} finally {
			assertTrue(legacy.delete());
			assertTrue(legacyPartial.delete());
			assertTrue(albumDirectory.delete());
			assertTrue(albumDirectory.getParentFile().delete());
		}
	}

	@Test
	public void offlineEntriesKeepOriginalPath() throws Exception {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		File original = new File(FileUtil.getMusicDirectory(context), "offline-" + System.nanoTime() + ".mp3");
		assertTrue(original.createNewFile());

		MusicDirectory.Entry song = new MusicDirectory.Entry(original.getAbsolutePath());
		song.setTitle("Offline");
		song.setArtist("Lazy");
		song.setAlbum("Album");
		song.setSuffix("mp3");
		song.setDirectory(false);

		boolean wasOffline = Util.isOffline(context);
		try {
			Util.setOffline(context, true);

			assertEquals(original, FileUtil.getSongFiles(context, song).save());
			assertEquals(original, new DownloadFile(context, song, false).getSaveFile());
		} finally {
			Util.setOffline(context, wasOffline);
			assertTrue(original.delete());
		}
	}

	/**
	 * The bit rate is looked up when it is first needed instead of while the
	 * queue is built. A resumed partial download must still get a real one
	 * rather than the fallback for an unknown bit rate.
	 */
	@Test
	public void resumedPartialDownloadLooksUpBitRate() throws Exception {
		Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
		SharedPreferences prefs = Util.getPreferences(context);
		String wifi = prefs.getString(Constants.PREFERENCES_KEY_MAX_BITRATE_WIFI, null);
		String mobile = prefs.getString(Constants.PREFERENCES_KEY_MAX_BITRATE_MOBILE, null);

		String folder = "bitrate-" + System.nanoTime();
		MusicDirectory.Entry song = song(folder);
		DownloadFile downloadFile = new DownloadFile(context, song, false);
		File partial = downloadFile.getPartialFile();
		assertTrue(partial.getParentFile().mkdirs());
		assertTrue(partial.createNewFile());
		try {
			// Unlimited: an mp3 stream of unknown bit rate is requested at 320 kbps,
			// while the fallback for an unknown bit rate would be 160 kbps.
			prefs.edit()
					.putString(Constants.PREFERENCES_KEY_MAX_BITRATE_WIFI, "0")
					.putString(Constants.PREFERENCES_KEY_MAX_BITRATE_MOBILE, "0")
					.commit();

			assertEquals(320, downloadFile.getBitRate());
		} finally {
			SharedPreferences.Editor editor = prefs.edit();
			if (wifi == null) editor.remove(Constants.PREFERENCES_KEY_MAX_BITRATE_WIFI);
			else editor.putString(Constants.PREFERENCES_KEY_MAX_BITRATE_WIFI, wifi);
			if (mobile == null) editor.remove(Constants.PREFERENCES_KEY_MAX_BITRATE_MOBILE);
			else editor.putString(Constants.PREFERENCES_KEY_MAX_BITRATE_MOBILE, mobile);
			editor.commit();
			assertTrue(partial.delete());
			assertTrue(partial.getParentFile().delete());
			assertTrue(partial.getParentFile().getParentFile().delete());
		}
	}
}
