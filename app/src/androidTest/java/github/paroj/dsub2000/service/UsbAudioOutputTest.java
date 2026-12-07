package github.paroj.dsub2000.service;

import android.media.AudioFormat;
import android.media.AudioMixerAttributes;

import androidx.media3.common.Format;
import androidx.test.filters.SdkSuppress;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@SdkSuppress(minSdkVersion = 34)
public class UsbAudioOutputTest {
    private static final Format STEREO_44K = new Format.Builder()
            .setSampleRate(44100)
            .setChannelCount(2)
            .build();

    @Test
    public void picksTheDefaultAttributeAtTheStreamRate() {
        AudioMixerAttributes expected = mixerAttributes(44100, AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT);
        AudioMixerAttributes result = UsbAudioOutput.findMatchingAttributes(
                Arrays.asList(
                        mixerAttributes(48000, AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT),
                        expected),
                STEREO_44K);
        assertEquals(expected, result);
    }

    @Test
    public void ignoresBitPerfectAttributes() {
        assertNull(UsbAudioOutput.findMatchingAttributes(
                Collections.singletonList(
                        mixerAttributes(44100, AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT)),
                STEREO_44K));
    }

    @Test
    public void ignoresOtherRates() {
        assertNull(UsbAudioOutput.findMatchingAttributes(
                Collections.singletonList(
                        mixerAttributes(48000, AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT)),
                STEREO_44K));
    }

    @Test
    public void ignoresNonStereoStreams() {
        Format mono = new Format.Builder().setSampleRate(44100).setChannelCount(1).build();
        assertNull(UsbAudioOutput.findMatchingAttributes(
                Collections.singletonList(
                        mixerAttributes(44100, AudioMixerAttributes.MIXER_BEHAVIOR_DEFAULT)),
                mono));
    }

    private static AudioMixerAttributes mixerAttributes(int sampleRate, int behavior) {
        AudioFormat format = new AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build();
        return new AudioMixerAttributes.Builder(format)
                .setMixerBehavior(behavior)
                .build();
    }
}
