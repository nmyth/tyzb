package com.tyzb.player;

import androidx.media3.common.ColorInfo;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks hardware decoders first and classifies the incoming video format.
 *
 * <p>4K and HDR streams go straight from the hardware decoder to the display.
 * No GPU video effects are installed, so the GL pipeline is never involved.
 */
@UnstableApi
final class CodecPolicy {

    static final MediaCodecSelector HARDWARE_FIRST =
            (mimeType, requiresSecureDecoder, requiresTunnelingDecoder) -> {
                List<MediaCodecInfo> infos = MediaCodecUtil.getDecoderInfos(
                        mimeType, requiresSecureDecoder, requiresTunnelingDecoder);
                if (infos.size() < 2) {
                    return infos;
                }
                List<MediaCodecInfo> sorted = new ArrayList<>(infos);
                sorted.sort((left, right) -> {
                    if (left.hardwareAccelerated != right.hardwareAccelerated) {
                        return left.hardwareAccelerated ? -1 : 1;
                    }
                    return 0;
                });
                return sorted;
            };

    private CodecPolicy() {
    }

    static boolean hdr(Format format) {
        return format.colorInfo != null && ColorInfo.isTransferHdr(format.colorInfo);
    }

    static boolean ultraHigh(Format format) {
        return format.width >= 2560 || format.height >= 1440;
    }

    static boolean directOnly(Format format) {
        return hdr(format) || ultraHigh(format);
    }

    static String describe(Format format) {
        return format.width + "x" + format.height + " " + format.sampleMimeType
                + (hdr(format) ? " HDR" : " SDR");
    }
}
