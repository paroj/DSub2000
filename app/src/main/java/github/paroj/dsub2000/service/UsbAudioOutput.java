/*
 This file is part of DSub2000.
 Released under GPLv3, see project LICENSE.txt.
*/
package github.paroj.dsub2000.service;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioMixerAttributes;
import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.media3.common.Format;

import java.util.Arrays;
import java.util.List;

/**
 * Keeps the USB output mixer at the sample rate of the track that is playing.
 *
 * Android normally keeps one mixer rate (usually 48 kHz) and resamples every
 * track to it. Since Android 14 an app can ask the framework to reopen the USB
 * output at the source rate, which avoids that conversion. The preference is
 * scoped to this app's {@code USAGE_MEDIA} audio and to the USB device the
 * media is currently routed to.
 *
 * Only the default mixer behavior is requested. Bit-perfect playback would
 * bypass the framework volume and effects and is deliberately left out.
 */
final class UsbAudioOutput {
    private static final String TAG = UsbAudioOutput.class.getSimpleName();

    private final AudioManager audioManager;
    private final android.media.AudioAttributes mediaAttributes =
            new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();

    @Nullable private AudioDeviceInfo appliedDevice;
    @Nullable private AudioMixerAttributes appliedAttributes;
    private boolean rateChangesAllowed = true;

    UsbAudioOutput(Context context) {
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    /**
     * Turns rate matching off while playback speed is not 1.0: speed changes
     * are done by resampling in the audio sink, so the output no longer follows
     * the source rate.
     */
    synchronized void setPlaybackSpeed(float speed) {
        rateChangesAllowed = Math.abs(speed - 1f) < 0.001f;
        if (!rateChangesAllowed) {
            clearLocked();
        }
    }

    /** Called before the audio sink opens its output for {@code format}. */
    synchronized void onFormatConfigured(Format format) {
        if (Build.VERSION.SDK_INT < 34 || !rateChangesAllowed || audioManager == null) {
            return;
        }
        AudioDeviceInfo device = routedUsbDevice();
        if (device == null) {
            clearLocked();
            return;
        }
        AudioMixerAttributes attributes = matchingAttributes(device, format);
        if (attributes == null) {
            clearLocked();
            return;
        }
        if (device.equals(appliedDevice) && attributes.equals(appliedAttributes)) {
            return;
        }
        clearLocked();
        try {
            if (audioManager.setPreferredMixerAttributes(mediaAttributes, device, attributes)) {
                appliedDevice = device;
                appliedAttributes = attributes;
                Log.i(TAG, "USB output mixer at " + format.sampleRate + " Hz");
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to set the USB output rate", error);
        }
    }

    /** Releases the preference so idle playback gets the system default rate. */
    synchronized void clear() {
        clearLocked();
    }

    private void clearLocked() {
        if (audioManager == null || appliedDevice == null) {
            return;
        }
        try {
            audioManager.clearPreferredMixerAttributes(mediaAttributes, appliedDevice);
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to clear the USB output rate", error);
        }
        appliedDevice = null;
        appliedAttributes = null;
    }

    @RequiresApi(34)
    @Nullable
    private AudioDeviceInfo routedUsbDevice() {
        List<AudioDeviceInfo> devices = Build.VERSION.SDK_INT >= 33
                ? audioManager.getAudioDevicesForAttributes(mediaAttributes)
                : Arrays.asList(audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS));
        for (AudioDeviceInfo device : devices) {
            if (isUsb(device)) {
                return device;
            }
        }
        return null;
    }

    private static boolean isUsb(AudioDeviceInfo device) {
        int type = device.getType();
        return type == AudioDeviceInfo.TYPE_USB_DEVICE
                || type == AudioDeviceInfo.TYPE_USB_HEADSET
                || type == AudioDeviceInfo.TYPE_USB_ACCESSORY;
    }

    @RequiresApi(34)
    @Nullable
    private AudioMixerAttributes matchingAttributes(AudioDeviceInfo device, Format format) {
        return findMatchingAttributes(audioManager.getSupportedMixerAttributes(device), format);
    }

    @RequiresApi(34)
    @Nullable
    static AudioMixerAttributes findMatchingAttributes(
            List<AudioMixerAttributes> supported, Format format) {
        if (format.sampleRate == Format.NO_VALUE || format.sampleRate <= 0) {
            return null;
        }
        if (format.channelCount != 2) {
            // Mono and multichannel tracks need a matching channel mask. Music
            // is stereo, and the extra mapping is not worth it here.
            return null;
        }
        for (AudioMixerAttributes attributes : supported) {
            AudioFormat audioFormat = attributes.getFormat();
            if (audioFormat.getEncoding() != AudioFormat.ENCODING_PCM_16BIT
                    || audioFormat.getSampleRate() != format.sampleRate
                    || audioFormat.getChannelMask() != AudioFormat.CHANNEL_OUT_STEREO) {
                continue;
            }
            if (attributes.getMixerBehavior() == AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT) {
                return attributes;
            }
        }
        return null;
    }
}
