/*
 This file is part of DSub2000.
 Released under GPLv3, see project LICENSE.txt.
*/
package github.paroj.dsub2000.service;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioMixerAttributes;
import android.os.Build;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.media3.common.Format;

import java.util.List;

import github.paroj.dsub2000.R;

/**
 * Keeps the USB output mixer at the sample rate of the track that is playing.
 *
 * Only the default mixer behavior is requested, so volume, ReplayGain and
 * effects keep working. Bit-perfect playback is deliberately not used.
 */
final class UsbAudioOutput {
    private static final String TAG = UsbAudioOutput.class.getSimpleName();

    private final Context context;
    private final AudioManager audioManager;
    private final AudioAttributes mediaAttributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();

    @Nullable private AudioDeviceInfo appliedDevice;
    @Nullable private AudioMixerAttributes appliedAttributes;
    private boolean rateChangesAllowed = true;
    private String status;

    UsbAudioOutput(Context context) {
        this.context = context.getApplicationContext();
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        status = this.context.getString(R.string.details_usb_audio_idle);
    }

    /** Speed changes are resampled in the sink, so the source rate no longer applies. */
    synchronized void setPlaybackSpeed(float speed) {
        boolean allowed = Math.abs(speed - 1f) < 0.001f;
        if (allowed == rateChangesAllowed) return;
        rateChangesAllowed = allowed;
        if (allowed) {
            setStatus(R.string.details_usb_audio_idle);
        } else {
            clearLocked();
            setStatus(R.string.details_usb_audio_speed_disabled);
        }
    }

    /** Called before the audio sink opens its output for {@code format}. */
    synchronized void onFormatConfigured(Format format) {
        if (Build.VERSION.SDK_INT < 34) {
            return;
        }
        if (!rateChangesAllowed) {
            setStatus(R.string.details_usb_audio_speed_disabled);
            return;
        }
        if (audioManager == null) {
            setStatus(R.string.details_usb_audio_failed);
            return;
        }
        AudioDeviceInfo device = routedUsbDevice();
        if (device == null) {
            clearLocked();
            setStatus(R.string.details_usb_audio_no_device);
            return;
        }
        AudioMixerAttributes attributes =
                findMatchingAttributes(audioManager.getSupportedMixerAttributes(device), format);
        if (attributes == null) {
            clearLocked();
            setStatus(R.string.details_usb_audio_unsupported_format);
            return;
        }
        if (device.equals(appliedDevice) && attributes.equals(appliedAttributes)) {
            setActiveStatus(device, format.sampleRate);
            return;
        }
        clearLocked();
        try {
            if (audioManager.setPreferredMixerAttributes(mediaAttributes, device, attributes)) {
                appliedDevice = device;
                appliedAttributes = attributes;
                setActiveStatus(device, format.sampleRate);
                Log.i(TAG, "USB output mixer at " + format.sampleRate + " Hz");
            } else {
                setStatus(R.string.details_usb_audio_failed);
                Log.w(TAG, "The audio framework refused the USB output rate");
            }
        } catch (RuntimeException error) {
            setStatus(R.string.details_usb_audio_failed);
            Log.w(TAG, "Unable to set the USB output rate", error);
        }
    }

    /** Releases the preference so idle playback gets the system default rate. */
    synchronized void clear() {
        clearLocked();
        setStatus(R.string.details_usb_audio_idle);
    }

    synchronized String getStatus() {
        return status;
    }

    private void setStatus(int resId) {
        status = context.getString(resId);
    }

    private void setActiveStatus(AudioDeviceInfo device, int sampleRate) {
        String name = device.getProductName().toString().trim();
        if (name.isEmpty()) {
            name = context.getString(R.string.details_usb_audio_unknown_device);
        }
        String rate = context.getString(R.string.details_usb_audio_rate, sampleRate / 1000f);
        status = context.getString(R.string.details_usb_audio_active, rate, name);
    }

    private void clearLocked() {
        if (Build.VERSION.SDK_INT < 34 || audioManager == null || appliedDevice == null) {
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
        for (AudioDeviceInfo device : audioManager.getAudioDevicesForAttributes(mediaAttributes)) {
            int type = device.getType();
            if (type == AudioDeviceInfo.TYPE_USB_DEVICE
                    || type == AudioDeviceInfo.TYPE_USB_HEADSET
                    || type == AudioDeviceInfo.TYPE_USB_ACCESSORY) {
                return device;
            }
        }
        return null;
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
            if (audioFormat.getEncoding() == AudioFormat.ENCODING_PCM_16BIT
                    && audioFormat.getSampleRate() == format.sampleRate
                    && audioFormat.getChannelMask() == AudioFormat.CHANNEL_OUT_STEREO
                    && attributes.getMixerBehavior() == AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT) {
                return attributes;
            }
        }
        return null;
    }
}
