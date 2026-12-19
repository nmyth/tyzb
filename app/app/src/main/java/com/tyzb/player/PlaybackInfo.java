package com.tyzb.player;

import androidx.media3.common.C;
import androidx.media3.common.ColorInfo;
import androidx.media3.common.Format;
import androidx.media3.common.util.UnstableApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Formats the stream metadata exposed by the decoder pipeline. */
@UnstableApi
final class PlaybackInfo {
    private PlaybackInfo() {
    }

    static String videoLine(Format format, String decoderName) {
        if (format == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        String resolution = resolution(format.width, format.height);
        if (!resolution.isEmpty()) {
            parts.add("分辨率 " + resolution);
        }
        String codec = videoCodec(format.sampleMimeType);
        if (!codec.isEmpty()) {
            parts.add("编码 " + codec);
        }
        parts.add("动态范围 " + dynamicRange(format));
        String decoder = decoderLabel(decoderName);
        if (!decoder.isEmpty()) {
            parts.add(decoder);
        }
        String fps = frameRate(format.frameRate);
        if (!fps.isEmpty()) {
            parts.add(fps);
        }
        String bitrate = bitrate(Math.max(format.averageBitrate, format.bitrate));
        if (!bitrate.isEmpty()) {
            parts.add(bitrate);
        }
        return join(parts);
    }

    static String audioLine(Format format) {
        if (format == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        String channels = channels(format.channelCount);
        if (!channels.isEmpty()) {
            parts.add(channels);
        }
        String codec = audioCodec(format.sampleMimeType);
        if (!codec.isEmpty()) {
            parts.add("音频 " + codec);
        }
        if (format.sampleRate > 0) {
            parts.add(sampleRate(format.sampleRate));
        }
        return parts.isEmpty() ? "声道 未检测到" : join(parts);
    }

    private static String join(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append("  ·  ");
            out.append(part);
        }
        return out.toString();
    }

    private static String resolution(int width, int height) {
        if (width <= 0 || height <= 0) return "";
        String label;
        if (width >= 3600 || height >= 2000) {
            label = "4K";
        } else if (height >= 1400) {
            label = "1440P";
        } else if (height >= 1000) {
            label = "1080P";
        } else if (height >= 700) {
            label = "720P";
        } else {
            label = "";
        }
        return width + "×" + height + (label.isEmpty() ? "" : "（" + label + "）");
    }

    private static String videoCodec(String mimeType) {
        String mime = lower(mimeType);
        if (mime.contains("dolby-vision") || mime.contains("dvhe")
                || mime.contains("dvh1") || mime.contains("dav1")) return "Dolby Vision";
        if (mime.contains("hevc") || mime.contains("h265")) return "HEVC / H.265";
        if (mime.contains("avc") || mime.contains("h264")) return "H.264 / AVC";
        if (mime.contains("av01")) return "AV1";
        if (mime.contains("vp9")) return "VP9";
        if (mime.contains("vp8")) return "VP8";
        if (mime.contains("mpeg2")) return "MPEG-2";
        if (mime.contains("mpeg4")) return "MPEG-4";
        return "";
    }

    private static String audioCodec(String mimeType) {
        String mime = lower(mimeType);
        if (mime.contains("true-hd") || mime.contains("truehd")) return "Dolby TrueHD";
        if (mime.contains("eac3-joc") || mime.contains("atmos")) return "Dolby Atmos";
        if (mime.contains("eac3")) return "Dolby Digital Plus";
        if (mime.contains("ac3")) return "Dolby Digital";
        if (mime.contains("ac4")) return "Dolby AC-4";
        if (mime.contains("dts.hd") || mime.contains("dtshd")) return "DTS-HD";
        if (mime.contains("dts")) return "DTS";
        if (mime.contains("mp4a") || mime.contains("aac")) return "AAC";
        if (mime.contains("opus")) return "Opus";
        if (mime.contains("vorbis")) return "Vorbis";
        if (mime.contains("flac")) return "FLAC";
        if (mime.contains("mpeg")) return "MP3 / MPEG";
        return "";
    }

    private static String dynamicRange(Format format) {
        String mime = lower(format.sampleMimeType);
        boolean dolbyVision = mime.contains("dolby-vision") || mime.contains("dvhe")
                || mime.contains("dvh1") || mime.contains("dav1");
        int transfer = format.colorInfo == null
                ? C.COLOR_TRANSFER_SDR : format.colorInfo.colorTransfer;
        if (transfer == C.COLOR_TRANSFER_ST2084) {
            return dolbyVision ? "Dolby Vision" : "HDR10";
        }
        if (transfer == C.COLOR_TRANSFER_HLG) {
            return dolbyVision ? "Dolby Vision HLG" : "HLG";
        }
        if (dolbyVision) return "Dolby Vision";
        if (format.colorInfo != null && ColorInfo.isTransferHdr(format.colorInfo)) {
            return "HDR";
        }
        return "SDR";
    }

    private static String channels(int count) {
        if (count <= 0) return "";
        String layout;
        if (count == 1) {
            layout = "单声道";
        } else if (count == 2) {
            layout = "立体声";
        } else if (count == 6) {
            layout = "5.1";
        } else if (count == 8) {
            layout = "7.1";
        } else {
            layout = "";
        }
        return "声道 " + count + (layout.isEmpty() ? "" : "（" + layout + "）");
    }

    private static String frameRate(float value) {
        if (value <= 0f) return "";
        float rounded = Math.round(value * 10f) / 10f;
        String text = rounded == Math.round(rounded)
                ? String.valueOf(Math.round(rounded))
                : String.format(Locale.ROOT, "%.1f", rounded);
        return text + " FPS";
    }

    private static String bitrate(int bitsPerSecond) {
        if (bitsPerSecond <= 0) return "";
        if (bitsPerSecond >= 1_000_000) {
            return String.format(Locale.ROOT, "%.1f Mbps", bitsPerSecond / 1_000_000f);
        }
        return Math.round(bitsPerSecond / 1000f) + " Kbps";
    }

    private static String sampleRate(int hertz) {
        if (hertz % 1000 == 0) {
            return hertz / 1000 + " kHz";
        }
        return String.format(Locale.ROOT, "%.1f kHz", hertz / 1000f);
    }

    private static String decoderLabel(String decoderName) {
        if (decoderName == null || decoderName.isEmpty()) return "";
        String name = decoderName.toLowerCase(Locale.ROOT);
        boolean software = name.contains("software")
                || name.contains("ffmpeg")
                || name.contains("google")
                || name.contains("c2.android")
                || name.contains("goldfish")
                || name.contains("ranchu")
                || name.contains("dav1d")
                || name.contains("libgav1");
        return software ? "软解" : "硬解";
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
