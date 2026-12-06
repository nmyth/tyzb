package com.tyzb.player;

import android.content.Context;
import android.os.Handler;

import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;

import java.util.ArrayList;

final class Mp2RenderersFactory extends DefaultRenderersFactory {

    Mp2RenderersFactory(Context context) {
        super(context);
        setEnableDecoderFallback(true);
        setMediaCodecSelector(CodecPolicy.HARDWARE_FIRST);
    }

    @Override
    protected void buildAudioRenderers(Context context, int extensionRendererMode,
                                       MediaCodecSelector mediaCodecSelector,
                                       boolean enableDecoderFallback, AudioSink audioSink,
                                       Handler eventHandler,
                                       AudioRendererEventListener eventListener,
                                       ArrayList<Renderer> out) {
        super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector,
                enableDecoderFallback, audioSink, eventHandler, eventListener, out);
        // Appended after MediaCodec, so a real hardware MP2 decoder still wins.
        out.add(new Mp2AudioRenderer(eventHandler, eventListener, audioSink));
    }
}
