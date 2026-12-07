/*
 This file is part of DSub2000.
 Released under GPLv3, see project LICENSE.txt.
*/
package github.paroj.dsub2000.service;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.ForwardingAudioSink;

/** Builds the audio sink that keeps the USB output at the source rate. */
@OptIn(markerClass = UnstableApi.class)
final class UsbAudioRenderersFactory extends DefaultRenderersFactory {
    private final UsbAudioOutput output;

    UsbAudioRenderersFactory(Context context, UsbAudioOutput output) {
        super(context);
        this.output = output;
    }

    @Nullable
    @Override
    protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                       boolean enableAudioOutputPlaybackParams) {
        AudioSink sink = super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams);
        return sink == null ? null : new RateAudioSink(sink, output);
    }

    /** Applies the USB output rate before the sink opens its track. */
    private static final class RateAudioSink extends ForwardingAudioSink {
        private final UsbAudioOutput output;

        RateAudioSink(AudioSink sink, UsbAudioOutput output) {
            super(sink);
            this.output = output;
        }

        @Override
        public void configure(AudioSink.AudioSinkConfig config) throws AudioSink.ConfigurationException {
            output.onFormatConfigured(config.format);
            super.configure(config);
        }

        @Override
        public void release() {
            output.clear();
            super.release();
        }
    }
}
