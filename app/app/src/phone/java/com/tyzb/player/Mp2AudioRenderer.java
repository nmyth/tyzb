package com.tyzb.player;

import android.os.Handler;
import android.util.Log;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DecoderAudioRenderer;

final class Mp2AudioRenderer extends DecoderAudioRenderer<Mp2AudioDecoder> {

    Mp2AudioRenderer(Handler eventHandler, AudioRendererEventListener eventListener,
                     AudioSink audioSink) {
        super(eventHandler, eventListener, audioSink);
        Log.d("tyzb", "mp2 renderer created");
    }

    @Override
    public String getName() {
        return "Mp2AudioRenderer";
    }

    @Override
    protected Mp2AudioDecoder createDecoder(Format format, CryptoConfig cryptoConfig) {
        return new Mp2AudioDecoder(format);
    }

    @Override
    protected Format getOutputFormat(Mp2AudioDecoder decoder) {
        return new Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setPcmEncoding(C.ENCODING_PCM_16BIT)
                .setChannelCount(decoder.getChannelCount())
                .setSampleRate(decoder.getSampleRate())
                .build();
    }

    @Override
    protected int supportsFormatInternal(Format format) {
        String mime = format.sampleMimeType;
        if (!MimeTypes.AUDIO_MPEG_L2.equals(mime)
                && !MimeTypes.AUDIO_MPEG.equals(mime)) {
            return C.FORMAT_UNSUPPORTED_TYPE;
        }
        return C.FORMAT_HANDLED;
    }
}
