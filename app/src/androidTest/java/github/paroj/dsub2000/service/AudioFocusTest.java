package github.paroj.dsub2000.service;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.SystemClock;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import github.paroj.dsub2000.activity.SubsonicFragmentActivity;
import github.paroj.dsub2000.domain.MusicDirectory.Entry;
import github.paroj.dsub2000.domain.PlayerState;
import github.paroj.dsub2000.util.Constants;
import github.paroj.dsub2000.util.Util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Pins recovery from temporary audio focus loss when the matching gain never arrives. */
public class AudioFocusTest {
    private static final int SECONDS = 30;

    @Rule
    public ActivityTestRule<SubsonicFragmentActivity> activity =
            new ActivityTestRule<>(SubsonicFragmentActivity.class);
    private DownloadService service;
    private final List<File> audio = new ArrayList<>();
    private AudioFocusRequest testRequest;
    private String previousTempLoss;

    @Before
    public void setUp() throws Exception {
        SubsonicFragmentActivity screen = activity.getActivity();
        service = screen.getDownloadService();
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        while (!service.isInitialized() && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
        }
        previousTempLoss = Util.getPreferences(service)
                .getString(Constants.PREFERENCES_KEY_TEMP_LOSS, "1");
        Util.getPreferences(service).edit()
                .putString(Constants.PREFERENCES_KEY_TEMP_LOSS, "1").commit();
        onMain(() -> { service.clear(); return null; });

        Entry first = song("first");
        Entry second = song("second");
        onMain(() -> {
            service.download(Arrays.asList(first, second), false, true, false, false);
            return null;
        });
        awaitState(PlayerState.STARTED);
        awaitVolume(1.0f);
    }

    @After
    public void tearDown() {
        abandonTestFocus();
        if (service != null && previousTempLoss != null) {
            Util.getPreferences(service).edit()
                    .putString(Constants.PREFERENCES_KEY_TEMP_LOSS, previousTempLoss).commit();
        }
        onMain(() -> { service.clear(); return null; });
        for (File file : audio) assertTrue("Remove generated audio", file.delete());
    }

    @Test
    public void transientFocusLossPausesAndExplicitResumeRestoresPlayback() throws Exception {
        requestTestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        awaitState(PlayerState.PAUSED_TEMP);
        awaitVolume(1.0f);

        // Even while the other app still owns focus, an explicit resume preempts it and
        // must not resume the stale silence/duck state left by the missing gain callback.
        onMain(() -> { service.start(); return null; });
        awaitState(PlayerState.STARTED);
        awaitVolume(1.0f);
        Thread.sleep(400);
        assertEquals(PlayerState.STARTED, onMain(service::getPlayerState));
        assertEquals(1.0f, onMain(service::getVolume), 0.001f);
    }

    @Test
    public void duckedPlaybackRestoresVolumeOnTrackSkipWithoutGain() throws Exception {
        requestTestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        long deadline = SystemClock.elapsedRealtime() + 3_000;
        while (onMain(service::getVolume) > 0.15f && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
        }
        assertTrue("Focus loss lowers playback volume", onMain(service::getVolume) < 0.15f);

        onMain(() -> { service.next(); return null; });
        awaitVolume(1.0f);
        Thread.sleep(400);
        assertEquals(1.0f, onMain(service::getVolume), 0.001f);
        assertEquals(PlayerState.STARTED, onMain(service::getPlayerState));
    }

    @Test
    public void focusGainRestoresDuckedPlayback() throws Exception {
        requestTestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
        long deadline = SystemClock.elapsedRealtime() + 3_000;
        while (onMain(service::getVolume) > 0.15f && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
        }
        assertTrue("Focus loss lowers playback volume", onMain(service::getVolume) < 0.15f);

        abandonTestFocus();
        awaitVolume(1.0f);
        assertEquals(PlayerState.STARTED, onMain(service::getPlayerState));
    }

    private void requestTestFocus(int gain) {
        onMain(() -> {
            AudioManager audioManager = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            testRequest = new AudioFocusRequest.Builder(gain)
                    .setAudioAttributes(attributes)
                    .setOnAudioFocusChangeListener(change -> { })
                    .build();
            audioManager.requestAudioFocus(testRequest);
            return null;
        });
    }

    private void abandonTestFocus() {
        if (testRequest == null) return;
        onMain(() -> {
            AudioManager audioManager = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
            audioManager.abandonAudioFocusRequest(testRequest);
            testRequest = null;
            return null;
        });
    }

    private Entry song(String prefix) throws Exception {
        Entry song = new Entry(UUID.randomUUID().toString());
        song.setTitle(prefix + " " + song.getId());
        song.setSuffix("wav");
        song.setDuration(SECONDS);
        File file = new DownloadFile(activity.getActivity(), song, false).getSaveFile();
        File parent = file.getParentFile();
        assertTrue("Audio directory exists", parent.isDirectory() || parent.mkdirs());
        int bytes = 8000 * 2 * SECONDS;
        ByteBuffer header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(0x46464952).putInt(36 + bytes).putInt(0x45564157);
        header.putInt(0x20746d66).putInt(16).putShort((short) 1).putShort((short) 1);
        header.putInt(8000).putInt(16000).putShort((short) 2).putShort((short) 16);
        header.putInt(0x61746164).putInt(bytes);
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(header.array());
            output.write(new byte[bytes]);
        }
        audio.add(file);
        return song;
    }

    private void awaitState(PlayerState expected) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        PlayerState state = onMain(service::getPlayerState);
        while (state != expected && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
            state = onMain(service::getPlayerState);
        }
        assertEquals(expected, state);
    }

    private void awaitVolume(float expected) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 3_000;
        float volume = onMain(service::getVolume);
        while (Math.abs(volume - expected) > 0.01f && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(25);
            volume = onMain(service::getVolume);
        }
        assertEquals(expected, volume, 0.01f);
    }

    private static <T> T onMain(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> result.set(action.get()));
        return result.get();
    }
}
