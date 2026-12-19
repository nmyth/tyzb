package com.tyzb.player;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class Iptv {
    private static final String RAW =
            "https://raw.githubusercontent.com/nmyth/iptv/main/"
                    + "SCiptv%20-%20internet.m3u";

    private static final String MIRROR =
            "https://cdn.jsdelivr.net/gh/nmyth/iptv@main/"
                    + "SCiptv%20-%20internet.m3u";

    private static final String CACHE_NAME = "iptv-sc-internet-v2.m3u";

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private static final long RACE_TIMEOUT_MS = 8_000;

    private Iptv() {
    }

    /** Disk cache first, then the playlist snapshot bundled in the APK. */
    static String local(Context context) {
        File file = new File(context.getFilesDir(), CACHE_NAME);
        if (file.isFile()) {
            try (InputStream in = new FileInputStream(file)) {
                String text = read(in);
                if (valid(text)) return text;
            } catch (IOException ignored) {
            }
        }
        try (InputStream in = context.getAssets().open("sciptv.m3u")) {
            return read(in);
        } catch (IOException e) {
            return null;
        }
    }

    static void save(Context context, String text) {
        File file = new File(context.getFilesDir(), CACHE_NAME);
        File tmp = new File(context.getFilesDir(), CACHE_NAME + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            return;
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** Race all mirrors so one blocked host cannot stall the refresh. */
    static String fetch() throws IOException {
        String stamp = Long.toString(System.currentTimeMillis());
        String raw = RAW + "?t=" + stamp;
        String[] sources = {
                "https://ghfast.top/" + raw,
                MIRROR + "?t=" + stamp,
                "https://ghproxy.net/" + raw,
                raw,
        };
        final BlockingQueue<Object> results = new LinkedBlockingQueue<>();
        for (String source : sources) {
            Thread thread = new Thread(() -> {
                try {
                    String text = download(source);
                    if (valid(text)) {
                        results.offer(text);
                    } else {
                        results.offer(new IOException("列表格式错误"));
                    }
                } catch (IOException e) {
                    results.offer(e);
                }
            }, "iptv");
            thread.setDaemon(true);
            thread.start();
        }

        long started = SystemClock.elapsedRealtime();
        long deadline = started + RACE_TIMEOUT_MS;
        IOException last = null;
        for (int i = 0; i < sources.length; i++) {
            long remain = deadline - SystemClock.elapsedRealtime();
            if (remain <= 0) break;
            Object result;
            try {
                result = results.poll(remain, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (result instanceof String) {
                Log.d("tyzb", "iptv total=" + (SystemClock.elapsedRealtime() - started) + "ms");
                return (String) result;
            }
            if (result instanceof IOException) {
                last = (IOException) result;
            }
        }
        throw last != null ? last : new IOException("订阅更新超时");
    }

    private static boolean valid(String text) {
        return text != null && text.contains("#EXTM3U") && text.contains("#EXTINF");
    }

    private static String download(String address) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
        conn.setConnectTimeout(5_000);
        conn.setReadTimeout(8_000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "*/*");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                return read(in);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(48 * 1024);
        byte[] buf = new byte[8 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
