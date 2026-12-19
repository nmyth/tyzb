package com.tyzb.player;

import android.content.Context;

import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;

final class Mp2Support {
    private Mp2Support() {
    }

    /** Channels-only TV build: rely on the box's own MP2 decoder, if it has one. */
    static void configure(ExoPlayer.Builder builder, Context context) {
        builder.setRenderersFactory(new DefaultRenderersFactory(context)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(CodecPolicy.HARDWARE_FIRST));
    }
}
