package com.tyzb.player;

import android.content.Context;
import android.util.Log;

import androidx.media3.exoplayer.ExoPlayer;

final class Mp2Support {
    private Mp2Support() {
    }

    /** Phone build: software MP2 fallback for devices without a hardware decoder. */
    static void configure(ExoPlayer.Builder builder, Context context) {
        Log.d("tyzb", "mp2 support installed");
        builder.setRenderersFactory(new Mp2RenderersFactory(context));
    }
}
