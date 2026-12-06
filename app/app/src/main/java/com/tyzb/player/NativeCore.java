package com.tyzb.player;

/**
 * Thin JNI bridge to the Rust core (tyzb-android cdylib -> libtyzb.so).
 * All networking, JSON decoding, match grouping and blue-ray filtering happen
 * inside Rust; Java only renders the returned payload.
 */
public final class NativeCore {
    static {
        System.loadLibrary("tyzb");
    }

    private NativeCore() {}

    public static native void init(String cacheDir);

    public static native String home(long maxAgeSecs, boolean allowCache, String kind);

    public static native String detail(long matchId);
}
