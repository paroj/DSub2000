package github.paroj.dsub2000.service;

import android.view.KeyEvent;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.domain.PlayerState;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Pins the externally visible local playback states, including back-to-back transport commands. */
public class DownloadServiceStateTest {
    private static final int SECONDS = 30;

    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity = new ActivityTestRule<>(SubsonicFragmentActivity.class);
    private DownloadService service;
    private File audio;

    @Before
    public void setUp() throws Exception {
        service = activity.getActivity().getDownloadService();
        onMain(() -> { service.clear(); return null; });
        Entry song = new Entry(UUID.randomUUID().toString());
        song.setTitle("State " + song.getId());
        song.setSuffix("wav");
        song.setDuration(SECONDS);
        audio = new DownloadFile(activity.getActivity(), song, false).getSaveFile();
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
        }
        onMain(() -> { service.download(Collections.singletonList(song), false, true, false, false); return null; });
        awaitState(PlayerState.STARTED);
    }

    @After
    public void tearDown() {
        onMain(() -> { service.clear(); return null; });
        assertTrue("Remove generated audio", audio.delete());
    }

    private static class Listener implements DownloadService.OnSongChangedListener {
        List<DownloadFile> queue;
        boolean metadata;
        boolean staleProgress;

        @Override public void onSongChanged(DownloadFile file, int index, boolean seek) {}
        @Override public void onSongsChanged(List<DownloadFile> songs, DownloadFile file, int index, boolean seek) {
            queue = songs;
        }
        @Override public void onSongProgress(DownloadFile file, int position, Integer duration, boolean seekable) {
            if (file == null && duration != null && duration > 0) staleProgress = true;
        }
        @Override public void onStateUpdate(DownloadFile file, PlayerState state) {}
        @Override public void onMetadataUpdate(Entry entry, int field) { metadata = true; }
    }

    @Test
    public void detachedListenerSkipsPendingMetadataAndOldProgressDoesNotFollowClear() {
        Listener detached = new Listener();
        Listener active = new Listener();
        onMain(() -> {
            service.addOnSongChangedListener(detached);
            service.onMetadataUpdate();
            service.removeOnSongChangeListener(detached);
            service.addOnSongChangedListener(active);
            service.seekTo(5000);
            service.clear();
            return null;
        });
        onMain(() -> { service.removeOnSongChangeListener(active); return null; });
        assertFalse(detached.metadata);
        assertFalse(active.staleProgress);
        assertTrue(active.metadata);
    }

    @Test
    public void backgroundQueueChangesDoNotSuppressPlaybackQueueSnapshot() {
        Listener listener = new Listener();
        onMain(() -> {
            service.addOnSongChangedListener(listener);
            service.shuffle();
            service.clearBackground();
            return null;
        });
        onMain(() -> {
            service.removeOnSongChangeListener(listener);
            service.clear();
            return null;
        });
        assertEquals(1, listener.queue.size());
    }

    @Test
    public void mediaButtonWaitsBehindEarlierPlaybackCommands() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        service.postPlaybackCommand(player -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            onMain(() -> {
                service.handleKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
                return null;
            });
            assertTrue("The media button bypassed the command queue", service.isPlayWhenReady());
        } finally {
            release.countDown();
        }
        awaitState(PlayerState.PAUSED);
    }

    @Test
    public void postedCommandsRunInOrderOffMainThread() throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        StringBuilder order = new StringBuilder();
        onMain(() -> {
            service.postPlaybackCommand(player -> {
                worker.set(Thread.currentThread());
                player.pause();
                order.append("pause");
            });
            service.postPlaybackCommand(player -> {
                player.seekTo(12000);
                order.append(",seek");
                finished.countDown();
            });
            return null;
        });
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertNotSame(android.os.Looper.getMainLooper().getThread(), worker.get());
        assertEquals("pause,seek", order.toString());
        awaitState(PlayerState.PAUSED);
        assertTrue("Position reaches the seek target", Math.abs(position() - 12000) <= 200);
    }

    @Test
    public void pauseHoldsPositionAndResumeContinues() throws Exception {
        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        assertPositionHeld();
        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
        int resumed = position();
        Thread.sleep(400);
        assertTrue("Position advances after resume", position() > resumed);
    }

    @Test
    public void temporaryPauseResumesAndUserPauseOverridesIt() throws Exception {
        onMain(() -> { service.pause(true); return null; });
        awaitState(PlayerState.PAUSED_TEMP);
        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
        onMain(() -> { service.pause(true); return null; });
        awaitState(PlayerState.PAUSED_TEMP);
        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        assertPositionHeld();
    }

    @Test
    public void pauseThenStartInOneTurnEndsPlaying() throws Exception {
        onMain(() -> { service.pause(); service.start(); return null; });
        Thread.sleep(800);
        assertEquals(PlayerState.STARTED, onMain(service::getPlayerState));
        int first = position();
        Thread.sleep(400);
        assertTrue("Still playing", position() > first);
    }

    @Test
    public void startThenPauseInOneTurnEndsPaused() throws Exception {
        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        onMain(() -> { service.start(); service.pause(); return null; });
        Thread.sleep(800);
        assertEquals(PlayerState.PAUSED, onMain(service::getPlayerState));
        assertPositionHeld();
    }

    @Test
    public void restartingAndCancellingSleepTimerInvalidatesOldDeadline() throws Exception {
        CountDownLatch drained = new CountDownLatch(1);
        try {
            service.postPlaybackCommand(player -> {
                player.setSleepTimerDuration(0);
                player.startSleepTimer();
                player.setSleepTimerDuration(1);
                player.startSleepTimer();
                player.postPlaybackCommand(ignored -> drained.countDown());
            });
            assertTrue(drained.await(5, TimeUnit.SECONDS));
            assertTrue(service.getSleepTimer());
            assertTrue(service.getSleepTimeRemaining() > 0);
            assertTrue(service.isPlayWhenReady());
            service.stopSleepTimer();
            assertFalse(service.getSleepTimer());
            assertEquals(0, service.getSleepTimeRemaining());

            service.setSleepTimerDuration(0);
            service.startSleepTimer();
            awaitState(PlayerState.PAUSED);
            assertFalse(service.getSleepTimer());
        } finally {
            service.stopSleepTimer();
            service.setSleepTimerDuration(Integer.parseInt(Util.getPreferences(service)
                    .getString(Constants.PREFERENCES_KEY_SLEEP_TIMER_DURATION, "5")));
        }
    }

    @Test
    public void temporaryPauseAndSeekSurviveWaitingForDownload() throws Exception {
        assumeTrue(Util.isAllowedToDownload(service));
        AtomicBoolean available = new AtomicBoolean();
        // Hold the existing local file back until the commands have been issued.
        DownloadFile delayed = new DownloadFile(service, service.getCurrentPlaying().getSong(), false) {
            @Override public boolean isCompleteFileAvailable() { return available.get(); }
            @Override public boolean isWorkDone() { return available.get(); }
            @Override public void download(boolean highPerformanceWifi) { }
        };
        onMain(() -> {
            synchronized (service) {
                service.getSongs().set(0, delayed);
                service.play(0);
                assertEquals(PlayerState.DOWNLOADING, service.getPlayerState());
            }
            return null;
        });
        // The first buffer check is queued ahead of this command. Waiting for
        // bytes must leave the worker free to handle a pause and a seek.
        CountDownLatch commands = new CountDownLatch(1);
        service.postPlaybackCommand(player -> {
            player.pause(true);
            player.seekTo(12000);
            commands.countDown();
        });
        assertTrue(commands.await(5, TimeUnit.SECONDS));
        available.set(true);
        awaitState(PlayerState.PAUSED_TEMP);
        assertEquals(12000, position(), 200);
        assertPositionHeld();
    }

    @Test
    public void toggleDuringPreparationCancelsPendingPlay() throws Exception {
        onMain(() -> {
            service.play(0, true, 12000);
            service.togglePlayPause();
            return null;
        });
        awaitState(PlayerState.PAUSED);
        assertFalse(onMain(service::isPlayWhenReady));
        assertFalse(onMain(service::isResumptionAllowed));
        assertEquals(12000, position(), 200);
        assertPositionHeld();
    }

    @Test
    public void temporaryPauseDuringPreparationSuppressesPlaybackUntilResume() throws Exception {
        onMain(() -> {
            service.play(0, true, 12000);
            service.pause(true);
            return null;
        });
        awaitState(PlayerState.PAUSED_TEMP);
        assertTrue(onMain(service::isPlayWhenReady));
        assertTrue(onMain(service::isResumptionAllowed));
        assertPositionHeld();
        onMain(() -> { service.togglePlayPause(); return null; });
        awaitState(PlayerState.STARTED);
    }

    @Test
    public void focusLossCannotUndoAnExplicitPauseOrStop() throws Exception {
        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        onMain(() -> { service.pause(true); return null; });
        assertEquals(PlayerState.PAUSED, onMain(service::getPlayerState));
        assertFalse(onMain(service::isPlayWhenReady));
        assertFalse(onMain(service::isResumptionAllowed));

        onMain(() -> { service.stop(); service.pause(true); return null; });
        assertEquals(PlayerState.STOPPED, onMain(service::getPlayerState));
        assertFalse(onMain(service::isPlayWhenReady));
        assertFalse(onMain(service::isResumptionAllowed));
    }

    @Test
    public void stopDuringPreparationKeepsRequestedPosition() throws Exception {
        onMain(() -> {
            service.play(0, true, 12000);
            service.stop();
            service.stop();
            return null;
        });
        assertEquals(PlayerState.STOPPED, onMain(service::getPlayerState));
        assertEquals(12000, position());
        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
        assertTrue(position() >= 11900);
    }

    @Test
    public void stopThenStartResumesPlayback() throws Exception {
        onMain(() -> { service.stop(); return null; });
        awaitState(PlayerState.STOPPED);
        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
    }

    @Test
    public void seekWhilePausedStaysPausedAtTarget() throws Exception {
        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        onMain(() -> { service.seekTo(5000); return null; });
        long deadline = android.os.SystemClock.elapsedRealtime() + 10_000;
        while (Math.abs(position() - 5000) > 200 && android.os.SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(50);
        }
        assertTrue("Position reaches the seek target", Math.abs(position() - 5000) <= 200);
        awaitState(PlayerState.PAUSED);
    }

    @Test
    public void resumptionFollowsWhetherPlaybackWasActive() throws Exception {
        assertTrue("Playing queues are resumable", onMain(service::isResumptionAllowed));

        onMain(() -> { service.pause(true); return null; });
        awaitState(PlayerState.PAUSED_TEMP);
        assertTrue("A temporary pause stays resumable", onMain(service::isResumptionAllowed));

        onMain(() -> { service.pause(); return null; });
        awaitState(PlayerState.PAUSED);
        assertFalse("A user pause is not resumable", onMain(service::isResumptionAllowed));

        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
        assertTrue("Resuming playback makes the queue resumable again", onMain(service::isResumptionAllowed));

        onMain(() -> { service.stop(); return null; });
        awaitState(PlayerState.STOPPED);
        assertFalse("A user stop is not resumable", onMain(service::isResumptionAllowed));
    }

    @Test
    public void disconnectPauseStaysResumable() throws Exception {
        onMain(() -> { service.pauseForDisconnect(); return null; });
        awaitState(PlayerState.PAUSED);
        assertTrue("Pausing for a lost audio route keeps the queue resumable",
                onMain(service::isResumptionAllowed));
    }

    private void assertPositionHeld() throws Exception {
        int first = position();
        Thread.sleep(400);
        assertTrue("Position is held while paused", Math.abs(position() - first) <= 50);
        assertTrue("State is stable", onMain(service::getPlayerState) == PlayerState.PAUSED
                || onMain(service::getPlayerState) == PlayerState.PAUSED_TEMP);
    }

    private int position() {
        return onMain(service::getPlayerPosition);
    }

    private void awaitState(PlayerState expected) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 10_000;
        PlayerState state = onMain(service::getPlayerState);
        while (state != expected && android.os.SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
            state = onMain(service::getPlayerState);
        }
        assertEquals(expected, state);
    }

    private static <T> T onMain(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> result.set(action.get()));
        return result.get();
    }
}
