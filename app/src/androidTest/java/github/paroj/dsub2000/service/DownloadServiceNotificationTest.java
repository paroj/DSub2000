package github.paroj.dsub2000.service;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;

import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.domain.PlayerState;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.FileUtil;
import github.paroj.dsub2000.util.Notifications;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The Media3 session drives the one playback notification and the service foreground state. */
public class DownloadServiceNotificationTest {
    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity = new ActivityTestRule<>(SubsonicFragmentActivity.class);
    private DownloadService service;
    private File audio;
    private HeldDownload transfer;
    private SharedPreferences preferences;
    private boolean persistent;

    @Before
    public void setUp() throws Exception {
        await(() -> DownloadService.getInstance() != null && DownloadService.getInstance().isInitialized());
        service = DownloadService.getInstance();
        preferences = Util.getPreferences(service);
        persistent = preferences.getBoolean(Constants.PREFERENCES_KEY_PERSISTENT_NOTIFICATION, true);
        preferences.edit().putBoolean(Constants.PREFERENCES_KEY_PERSISTENT_NOTIFICATION, true).apply();
        onMain(() -> { service.clear(); return null; });
    }

    @After
    public void tearDown() {
        preferences.edit().putBoolean(Constants.PREFERENCES_KEY_PERSISTENT_NOTIFICATION, persistent).apply();
        onMain(() -> {
            DownloadService live = DownloadService.getInstance();
            if (live != null) {
                live.clearBackground();
                live.clear();
            }
            return null;
        });
        if (transfer != null) transfer.delete();
        if (audio != null) {
            assertTrue("Remove generated audio", audio.delete());
        }
    }

    private void playAudio() throws Exception {
        Entry song = new Entry(UUID.randomUUID().toString());
        song.setTitle("Notification " + song.getId());
        song.setSuffix("wav");
        song.setDuration(30);
        audio = new DownloadFile(activity.getActivity(), song, false).getSaveFile();
        File parent = audio.getParentFile();
        assertTrue("Audio directory exists", parent.isDirectory() || parent.mkdirs());
        int bytes = 8000 * 2 * 30;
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
        await(() -> service.getPlayerState() == PlayerState.STARTED && notificationShown());
        assertTrue(isForeground(DownloadService.class));
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, service.getForegroundServiceType());
        }
    }

    @Test
    public void playbackNotificationFollowsPlayPauseAndStop() throws Exception {
        playAudio();

        onMain(() -> { service.pause(); return null; });
        await(() -> service.getPlayerState() == PlayerState.PAUSED);
        assertTrue("Paused notification persists by default", onMain(this::notificationShown));

        onMain(() -> { service.clear(); return null; });
        await(() -> !notificationShown());
        assertPlaybackInBackground();
    }

    private void assertPlaybackInBackground() {
        assertFalse("Playback service is still in the foreground", isForeground(DownloadService.class));
    }

    // Android 12 retains the last foreground type even after stopForeground().
    private boolean isForeground(Class<?> type) {
        ActivityManager manager = activity.getActivity().getSystemService(ActivityManager.class);
        for (ActivityManager.RunningServiceInfo info : manager.getRunningServices(Integer.MAX_VALUE)) {
            if (info.service.getClassName().equals(type.getName())) return info.foreground;
        }
        return false;
    }

    // Hold one transfer at a deterministic point without a live Subsonic server.
    // The scheduler, foreground services, binding and PendingIntents are real.
    private class HeldDownload extends DownloadFile {
        volatile int starts;
        volatile boolean cancelled;
        volatile boolean estimatedOffMain;
        volatile boolean estimatedUnderLock;

        HeldDownload(Entry song) { super(service, song, false); }
        @Override public long getEstimatedSize() {
            estimatedOffMain = Looper.myLooper() != Looper.getMainLooper();
            estimatedUnderLock |= Thread.holdsLock(service);
            return super.getEstimatedSize();
        }
        @Override public boolean isCompleteFileAvailable() { return true; }
        @Override public void download() { cancelled = false; starts++; }
        @Override public void cancelDownload() { cancelled = true; }
    }

    private HeldDownload newDownload() {
        Entry song = new Entry(UUID.randomUUID().toString());
        song.setTitle("Background " + song.getId());
        song.setSuffix("mp3");
        return new HeldDownload(song);
    }

    private Notification startDownload() throws Exception {
        transfer = newDownload();
        synchronized (service) {
            service.getBackgroundDownloads().add(transfer);
            service.checkDownloads();
        }
        // Android 10 can expose a queued progress update before it inherits the
        // foreground flag. Keep the same notification for the Cancel action.
        Notification progress = await("Expected a foreground notification for the running download",
                this::downloadNotification, n -> transfer.starts == 1 && n != null
                        && (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0);
        assertTrue("Download service should be in the foreground", isForeground(BackgroundDownloadService.class));
        assertEquals(transfer, service.getCurrentDownloading());
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                    service.getBackgroundService().getForegroundServiceType());
        }
        return progress;
    }

    @Test
    public void downloadOnlyShowsProgressAndCancelStopsOnlyDownloads() throws Exception {
        Notification progress = startDownload();
        assertPlaybackInBackground();
        assertFalse("Download alone should not show a playback notification", notificationShown());
        String text = progress.extras.getString(Notification.EXTRA_TEXT);
        assertTrue("Expected song title in download notification, got " + text,
                text != null && text.contains(transfer.getSong().getTitle()));
        progress.actions[0].actionIntent.send();
        await(() -> transfer.cancelled && downloadNotification() == null);
        assertTrue("Cancel should empty the download queue", service.getBackgroundDownloads().isEmpty());
        assertNull(service.getBackgroundService());
        assertFalse("Cancel should stop the foreground service", isForeground(BackgroundDownloadService.class));
    }

    @Test
    public void concurrentPlaybackSurvivesDownloadCancellation() throws Exception {
        startDownload();
        playAudio();
        assertNotNull(downloadNotification());
        downloadNotification().actions[0].actionIntent.send();
        await(() -> transfer.cancelled && downloadNotification() == null);
        assertTrue(notificationShown());
        assertEquals(PlayerState.STARTED, service.getPlayerState());
        assertTrue(isForeground(DownloadService.class));
        if (Build.VERSION.SDK_INT >= 29) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, service.getForegroundServiceType());
        }
    }

    @Test
    public void pauseWithoutPersistentNotificationLeavesDownloadsRunning() throws Exception {
        preferences.edit().putBoolean(Constants.PREFERENCES_KEY_PERSISTENT_NOTIFICATION, false).apply();
        playAudio();
        startDownload();
        onMain(() -> { service.pause(); return null; });
        await(() -> service.getPlayerState() == PlayerState.PAUSED && !notificationShown());
        assertPlaybackInBackground();
        assertNotNull(downloadNotification());
        assertFalse(transfer.cancelled);
        onMain(() -> { service.start(); return null; });
        await(() -> notificationShown() && service.getPlayerState() == PlayerState.STARTED);
        assertNotNull(downloadNotification());
    }

    @Test
    public void taskDismissalKeepsQueueUntilLastDownloadThenServiceCanRestart() throws Exception {
        startDownload();
        onMain(() -> { service.onTaskRemoved(new Intent()); return null; });
        assertNotNull(downloadNotification());
        assertFalse(transfer.cancelled);
        service.removeBackground(transfer);
        await(() -> downloadNotification() == null && DownloadService.getInstance() == null);
        DownloadService.startService(activity.getActivity());
        await(() -> DownloadService.getInstance() != null && DownloadService.getInstance().isInitialized());
        service = DownloadService.getInstance();
        assertNull(service.getBackgroundService());
        assertPlaybackInBackground();
    }

    @Test
    public void timeoutPreservesPartialAndWaitsForUserBeforeRestarting() throws Exception {
        startDownload();
        File partial = transfer.getPartialFile();
        assertTrue(partial.getParentFile().isDirectory() || partial.getParentFile().mkdirs());
        try (FileOutputStream stream = new FileOutputStream(partial)) {
            stream.write(new byte[400]);
        }
        onMain(() -> {
            service.getBackgroundService().onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            return null;
        });
        await(() -> transfer.cancelled && downloadNotification() == null);
        service.checkDownloads();
        assertEquals(400, partial.length());
        assertEquals(1, transfer.starts);
        assertNull(service.getCurrentDownloading());
        service.resumeBackgroundDownloads();
        await(() -> transfer.starts == 2 && downloadNotification() != null);
        assertEquals(400, partial.length());
    }

    @Test
    public void requeueBeforeForegroundStartPublishesOnlyTheNewTransfer() throws Exception {
        HeldDownload previous = newDownload();
        transfer = newDownload();
        onMain(() -> {
            synchronized (service) {
                service.getBackgroundDownloads().add(previous);
                service.checkDownloads();
                service.clearBackground();
                service.getBackgroundDownloads().add(transfer);
                service.checkDownloads();
            }
            return null;
        });
        await("Expected progress for the replacement transfer", this::downloadNotification,
                n -> transfer.starts == 1 && n != null
                        && n.extras.getString(Notification.EXTRA_TEXT).contains(transfer.getSong().getTitle()));
        assertEquals(0, previous.starts);
        assertTrue(transfer.estimatedOffMain);
        assertFalse(transfer.estimatedUnderLock);
    }

    @Test
    public void immediateCancelAndRequeueKeepsNewTransfer() throws Exception {
        startDownload();
        HeldDownload previous = transfer;
        transfer = newDownload();
        onMain(() -> {
            service.clearBackground();
            service.getBackgroundDownloads().add(transfer);
            service.checkDownloads();
            return null;
        });
        await(() -> transfer.starts == 1 && downloadNotification() != null
                && downloadNotification().extras.getString(Notification.EXTRA_TEXT).contains(transfer.getSong().getTitle()));
        assertTrue(previous.cancelled);
        assertFalse(transfer.cancelled);
        assertTrue(isForeground(BackgroundDownloadService.class));
    }

    @Test
    public void cachedPinCompletesAndReleasesForeground() throws Exception {
        Entry song = new Entry(UUID.randomUUID().toString());
        song.setTitle("Pin " + song.getId());
        song.setSuffix("mp3");
        FileUtil.SongFiles files = FileUtil.getSongFiles(service, song);
        File parent = files.complete().getParentFile();
        assertTrue(parent.isDirectory() || parent.mkdirs());
        try {
            try (FileOutputStream stream = new FileOutputStream(files.complete())) {
                stream.write(new byte[400]);
            }
            service.downloadBackground(Collections.singletonList(song), true);
            await(() -> files.save().exists() && service.getBackgroundDownloads().isEmpty()
                    && !isForeground(BackgroundDownloadService.class) && downloadNotification() == null);
            assertEquals(400, files.save().length());
            service.downloadBackground(Collections.singletonList(song), false);
            assertTrue("Caching must leave the manual pin in place", files.save().exists());
            assertPlaybackInBackground();
        } finally {
            new DownloadFile(service, song, true).delete();
        }
    }

    @Test
    public void coldMediaButtonCanResumeExplicitlyPausedQueue() throws Exception {
        preferences.edit().putBoolean(Constants.PREFERENCES_KEY_PERSISTENT_NOTIFICATION, false).apply();
        playAudio();
        onMain(() -> { service.pause(); return null; });
        await(() -> service.getPlayerState() == PlayerState.PAUSED && !notificationShown());
        activity.getActivity().stopService(new Intent(service, DownloadService.class));
        await(() -> DownloadService.getInstance() == null);
        Intent button = new Intent(Intent.ACTION_MEDIA_BUTTON)
                .setClass(activity.getActivity(), PlaybackCommandReceiver.class)
                .putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY));
        activity.getActivity().sendBroadcast(button);
        await(() -> DownloadService.getInstance() != null
                && DownloadService.getInstance().getPlayerState() == PlayerState.STARTED && notificationShown());
        service = DownloadService.getInstance();
        assertTrue(isForeground(DownloadService.class));
        assertFalse(isForeground(BackgroundDownloadService.class));
    }

    private Notification downloadNotification() {
        return notification(Notifications.NOTIFICATION_ID_DOWNLOADING);
    }

    private boolean notificationShown() {
        return notification(Notifications.NOTIFICATION_ID_PLAYING) != null;
    }

    private Notification notification(int id) {
        NotificationManager manager = activity.getActivity().getSystemService(NotificationManager.class);
        for (StatusBarNotification active : manager.getActiveNotifications()) {
            if (active.getId() == id) return active.getNotification();
        }
        return null;
    }

    private static <T> T onMain(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> result.set(action.get()));
        return result.get();
    }

    private static void await(Supplier<Boolean> condition) throws Exception {
        await("State reaches expected value", condition, Boolean.TRUE::equals);
    }

    private static <T> T await(String message, Supplier<T> read, Predicate<T> ready) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 10_000;
        T value = onMain(read);
        while (!ready.test(value) && android.os.SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(50);
            value = onMain(read);
        }
        assertTrue(message, ready.test(value));
        return value;
    }
}
