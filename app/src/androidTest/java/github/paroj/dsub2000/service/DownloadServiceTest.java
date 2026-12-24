package github.paroj.dsub2000.service;

import static github.paroj.dsub2000.domain.PlayerState.IDLE;
import static github.paroj.dsub2000.domain.PlayerState.PAUSED;
import static github.paroj.dsub2000.domain.PlayerState.STARTED;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory;
import github.paroj.dsub2000.domain.PlayerState;
import github.paroj.dsub2000.domain.PlayerQueue;
import github.paroj.dsub2000.domain.RepeatMode;
import github.paroj.dsub2000.util.Util;
import github.paroj.dsub2000.util.FileUtil;

import android.os.SystemClock;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

public class DownloadServiceTest {
	private static final int SECONDS = 30;

	@Rule
	public ActivityTestRule<SubsonicFragmentActivity> activityRule = new ActivityTestRule<>(SubsonicFragmentActivity.class, true, true);

	private SubsonicFragmentActivity activity;
	private DownloadService downloadService;
	private final List<MusicDirectory.Entry> generatedSongs = new ArrayList<>();

	@Before
	public void setUp() throws Exception {
		activity = activityRule.getActivity();
		downloadService = activity.getDownloadService();

		// The restored queue is loaded on a background thread. Clearing before that
		// finishes lets the old queue start playing and compete with the test.
		long deadline = SystemClock.elapsedRealtime() + 30000;
		while (!downloadService.isInitialized() && SystemClock.elapsedRealtime() < deadline) {
			Thread.sleep(50);
		}

		InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> downloadService.clear());
	}

	@After
	public void tearDown() {
		InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> downloadService.clear());
		for (MusicDirectory.Entry song : generatedSongs) {
			new DownloadFile(activity, song, false).delete();
		}
		generatedSongs.clear();
	}

	@Test
	public void testEmptyServiceDefaults() {
		assertEquals(0, downloadService.getPlayerDuration());
		assertEquals(0, downloadService.getPlayerPosition());
		assertEquals(0, downloadService.getRecentDownloads().size());
		assertEquals(-1, downloadService.getCurrentPlayingIndex());
		assertEquals(0, downloadService.getDownloads().size());
	}

	@Test
	public void testDownloadAddsSongsToQueueAndRecentDownloads() {
		queueSongs(createSongs(2), false);

		assertEquals(2, downloadService.getDownloads().size());
		assertEquals(2, downloadService.getRecentDownloads().size());
	}

	@Test
	public void testGetRecentDownloadsDoesNotChangePlaybackQueue() {
		downloadService.clearBackground();

		queueSongs(createSongs(2), false);
		int queueSize = downloadService.size();

		List<MusicDirectory.Entry> backgroundSongs = createSongs(1);
		// Keep the background song out of the playback queue but ready to be promoted
		// without consulting the server.
		FileUtil.SongFiles backgroundFiles = FileUtil.getSongFiles(activity, backgroundSongs.get(0));
		assertTrue("Background audio prepared", backgroundFiles.save().renameTo(backgroundFiles.complete()));
		try {
			// Keep checkDownloads() from removing the completed transfer between assertions.
			synchronized (downloadService) {
				downloadService.downloadBackground(backgroundSongs, true);
				assertEquals(1, downloadService.getBackgroundDownloads().size());
				assertEquals(queueSize + 1, downloadService.getRecentDownloads().size());
				assertEquals(queueSize, downloadService.size());
			}
		} finally {
			downloadService.clearBackground();
		}
	}

	@Test
	public void unavailableSingleTrackDoesNotSeekOrLeavePlayPending() {
		boolean offline = Util.isOffline(activity);
		try {
			Util.setOffline(activity, true);
			queueSongs(createSongs(1), false);
			assertTrue(downloadService.getCurrentPlaying().getSaveFile().delete());
			downloadService.start();
			assertEquals(IDLE, downloadService.getPlayerState());
			assertEquals(0, downloadService.getCachedPosition());
			assertFalse(downloadService.isPlayWhenReady());
			assertFalse(downloadService.isResumptionAllowed());
		} finally {
			Util.setOffline(activity, offline);
		}
	}

	@Test(timeout = 10000)
	public void repeatAllStopsAfterOnePassOverMissingTracks() {
		boolean offline = Util.isOffline(activity);
		RepeatMode repeat = downloadService.getRepeatMode();
		try {
			Util.setOffline(activity, true);
			queueSongs(createSongs(2), false);
			downloadService.setCurrentPlaying(1, false);
			for (DownloadFile file : downloadService.getSongs()) assertTrue(file.getSaveFile().delete());
			downloadService.setRepeatMode(RepeatMode.ALL);
			downloadService.next();
			assertEquals(-1, downloadService.getCurrentPlayingIndex());
		} finally {
			Util.setOffline(activity, offline);
			downloadService.setRepeatMode(repeat);
		}
	}

	@Test
	public void slowQueueSaveDoesNotBlockPlaybackCommands() throws Exception {
		CountDownLatch saving = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch command = new CountDownLatch(1);
		DownloadFile file = new DownloadFile(activity, createSong(), false) {
			@Override public boolean isCompleteFileAvailable() {
				// Queue persistence checks the file after releasing the service lock.
				if (!Thread.holdsLock(downloadService) && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
					saving.countDown();
					try {
						release.await(10, TimeUnit.SECONDS);
					} catch (InterruptedException interrupted) {
						Thread.currentThread().interrupt();
					}
				}
				return true;
			}
		};
		try {
			synchronized (downloadService) {
				downloadService.getSongs().add(file);
				downloadService.setCurrentPlaying(0, false);
				downloadService.serializeQueue(false);
			}
			assertTrue("Queue writer did not reach the file check", saving.await(5, TimeUnit.SECONDS));
			downloadService.postPlaybackCommand(player -> command.countDown());
			assertTrue("Slow storage delayed playback", command.await(2, TimeUnit.SECONDS));
		} finally {
			release.countDown();
		}
	}

	@Test
	public void restorePreparesTracksOutsideSessionLock() {
		List<MusicDirectory.Entry> songs = createSongs(2);
		downloadService.restore(new AbstractList<MusicDirectory.Entry>() {
			@Override public int size() { return songs.size(); }
			@Override public MusicDirectory.Entry get(int index) {
				assertFalse("Resolving saved tracks blocks the session", Thread.holdsLock(downloadService));
				return songs.get(index);
			}
		}, null, 1, 12000, false);
		assertEquals(2, downloadService.size());
		assertEquals(1, downloadService.getCurrentPlayingIndex());
	}

	@Test
	public void savedQueueDoesNotReplaceNewPlaybackSelection() {
		List<MusicDirectory.Entry> selected = createSongs(1);
		queueSongs(selected, false);
		downloadService.restore(createSongs(2), null, 1, 12000, false);
		assertEquals(1, downloadService.size());
		assertEquals(selected.get(0), downloadService.getCurrentPlaying().getSong());
	}

	@Test
	public void offlineFilterChecksStorageOutsideSessionLock() {
		MusicDirectory.Entry song = createSong();
		DownloadFile replacement = new DownloadFile(activity, song, false);
		DownloadFile file = new DownloadFile(activity, song, false) {
			@Override public boolean isCompleteFileAvailable() {
				assertFalse("Checking storage blocks the session", Thread.holdsLock(downloadService));
				synchronized (downloadService) {
					downloadService.getSongs().add(replacement);
				}
				return false;
			}
		};
		synchronized (downloadService) {
			downloadService.getSongs().add(file);
		}
		downloadService.clearIncomplete();
		assertEquals(1, downloadService.size());
		assertEquals(replacement, downloadService.getSongs().get(0));
	}

	@Test
	public void removingIncompleteCurrentTrackAllowsShuffle() {
		queueSongs(createSongs(3), false);
		assertTrue(downloadService.getCurrentPlaying().getSaveFile().delete());
		downloadService.clearIncomplete();
		assertNull(downloadService.getCurrentPlaying());
		assertEquals(-1, downloadService.getCurrentPlayingIndex());
		downloadService.shuffle();
		assertEquals(2, downloadService.size());
	}

	@Test
	public void explicitPlayResumesRestoredTrackAfterFiltering() throws Exception {
		downloadService.restore(createSongs(3), null, 2, 12000, false);
		assertTrue(downloadService.getSongs().get(0).getSaveFile().delete());
		downloadService.clearIncomplete();
		assertNull(downloadService.getCurrentPlaying());
		assertEquals(1, downloadService.getCurrentPlayingIndex());

		String selected = downloadService.getSongs().get(1).getSong().getId();
		long deadline = SystemClock.elapsedRealtime() + 5000;
		PlayerQueue saved;
		do {
			Thread.sleep(50);
			saved = FileUtil.deserialize(activity, DownloadServiceLifecycleSupport.FILENAME_DOWNLOADS_SER, PlayerQueue.class);
			if (saved != null && saved.songs.size() == 2 && selected.equals(saved.songs.get(1).getId())) break;
		} while (SystemClock.elapsedRealtime() < deadline);
		assertTrue(saved != null && saved.isRestorable());
		assertEquals(1, saved.currentPlayingIndex);
		assertEquals(selected, saved.songs.get(saved.currentPlayingIndex).getId());
		assertEquals(12000, saved.currentPlayingPosition);

		downloadService.play();
		awaitPlayerState(STARTED, 10000);
		assertTrue(downloadService.getPlayerPosition() >= 11900);
	}

	@Test
	public void testNextAndPreviousWithoutPlayList() {
		assertEquals(-1, downloadService.getCurrentPlayingIndex());
		downloadService.next();
		assertEquals(-1, downloadService.getCurrentPlayingIndex());
		downloadService.previous();
		assertEquals(-1, downloadService.getCurrentPlayingIndex());
	}

	/**
	 * Test next action with playlist.
	 */
	@Test
	public void testNextWithPlayList() {
		queueSongs(createSongs(2), false);

		int oldCurrentPlayingIndex = downloadService.getCurrentPlayingIndex();
		downloadService.next();
		assertEquals(oldCurrentPlayingIndex + 1, downloadService.getCurrentPlayingIndex());
	}

	/**
	 * Test previous action with playlist.
	 */
	@Test
	public void testPreviousWithPlayList() {
		queueSongs(createSongs(2), false);

		int oldCurrentPlayingIndex = downloadService.getCurrentPlayingIndex();
		downloadService.next();
		downloadService.setPlayerState(STARTED);
		downloadService.previous();
		assertEquals(oldCurrentPlayingIndex, downloadService.getCurrentPlayingIndex());
	}

	/**
	 * Test seek feature.
	 */
	@Test
	public void testSeekTo() {
		// seek with negative
		downloadService.seekTo(Integer.MIN_VALUE);

		// seek with null
		downloadService.seekTo(0);

		// seek with big value
		downloadService.seekTo(Integer.MAX_VALUE);
	}

	/**
	 * Test toggle play pause without playlist.
	 */
	@Test
	public void testTogglePlayPauseWithoutPlayList() {
		PlayerState oldPlayState = downloadService.getPlayerState();
		downloadService.togglePlayPause();
		PlayerState newPlayState = downloadService.getPlayerState();

		assertEquals(IDLE, oldPlayState);
		assertEquals(IDLE, newPlayState);
	}

	/**
	 * Test toggle play pause with playlist.
	 */
	@Test
	public void testTogglePlayPauseWithPlayList() throws InterruptedException {
		queueSongs(createSongs(2), false);

		// Downloading without autoplay leaves the player idle. Toggling starts the
		// current track, which may still have to buffer and prepare.
		assertEquals(IDLE, downloadService.getPlayerState());
		downloadService.togglePlayPause();
		awaitPlayerState(STARTED, 60000);
		downloadService.togglePlayPause();
		// The paused state is published by the player's own event shortly after the command.
		awaitPlayerState(PAUSED, 10000);
	}

	/**
	 * Test the autoplay.
	 */
	@Test
	public void testAutoplay() throws InterruptedException {
		queueSongs(createSongs(1), true);

		// The cached file still has to be opened and prepared, which is asynchronous.
		awaitPlayerState(STARTED, 60000);
	}

	private void queueSongs(List<MusicDirectory.Entry> songs, boolean autoplay) {
		downloadService.download(songs, false, autoplay, false, false, 0, 0);
	}

	/**
	 * Waits for the player to reach the expected state. Opening and preparing a track is
	 * asynchronous, so a fixed sleep is not reliable.
	 */
	private void awaitPlayerState(PlayerState expected, long timeoutMillis) throws InterruptedException {
		long deadline = SystemClock.elapsedRealtime() + timeoutMillis;
		PlayerState state = downloadService.getPlayerState();
		while (state != expected && SystemClock.elapsedRealtime() < deadline) {
			Thread.sleep(100);
			state = downloadService.getPlayerState();
		}
		assertEquals(expected, state);
	}

	/**
	 * Creates local tracks so the tests do not depend on a configured server or credentials.
	 */
	private List<MusicDirectory.Entry> createSongs(int size) {
		List<MusicDirectory.Entry> songs = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			songs.add(createSong());
		}
		return songs;
	}

	private MusicDirectory.Entry createSong() {
		MusicDirectory.Entry song = new MusicDirectory.Entry(UUID.randomUUID().toString());
		song.setTitle("Test " + song.getId());
		song.setSuffix("wav");
		song.setDuration(SECONDS);

		File audio = new DownloadFile(activity, song, false).getSaveFile();
		File parent = audio.getParentFile();
		assertTrue("Audio directory exists", parent.isDirectory() || parent.mkdirs());
		int bytes = 8000 * 2 * SECONDS;
		ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
		header.putInt(0x46464952).putInt(36 + bytes).putInt(0x45564157);
		header.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1);
		header.putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16);
		header.putInt(0x61746164).putInt(bytes);
		try (FileOutputStream output = new FileOutputStream(audio)) {
			output.write(header.array());
			output.write(new byte[bytes]);
		} catch (IOException error) {
			throw new AssertionError(error);
		}

		generatedSongs.add(song);
		return song;
	}

}
