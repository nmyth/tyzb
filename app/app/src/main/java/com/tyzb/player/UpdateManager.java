package com.tyzb.player;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks GitHub Releases, downloads the matching APK and hands it to the installer. */
final class UpdateManager {
    private static final String TAG = "tyzb";
    private static final String API = "https://api.github.com/repos/";
    private static final String UA = "tyzb-updater";
    private static final Pattern VERSION = Pattern.compile("(\\d{6,})");
    private static final int DOWNLOAD_ATTEMPTS = 5;

    private UpdateManager() {
    }

    static final class Info {
        int versionCode;
        String tag = "";
        String notes = "";
        String url = "";
        long size;
    }

    interface CheckCallback {
        void onDone(Info info, String error);
    }

    interface Progress {
        void onProgress(int percent, long done, long total);
    }

    interface Done {
        void onDone(File apk);
    }

    interface Fail {
        void onFail(String message);
    }

    static void check(Activity activity, CheckCallback callback) {
        new Thread(() -> {
            Info info = null;
            String error = null;
            try {
                info = fetchLatest();
            } catch (Exception e) {
                error = e.getMessage();
                Log.w(TAG, "update check failed", e);
            }
            final Info result = info;
            final String message = error;
            activity.runOnUiThread(() -> callback.onDone(result, message));
        }, "update-check").start();
    }

    private static Info fetchLatest() throws Exception {
        HttpURLConnection conn = open(API + BuildConfig.UPDATE_REPO + "/releases/latest");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            JSONObject json = new JSONObject(read(conn.getInputStream()));
            Info info = new Info();
            info.tag = json.optString("tag_name");
            info.notes = json.optString("body");
            info.versionCode = parseVersion(info.tag);
            if (info.versionCode <= 0) {
                return null;
            }
            String want = Mode.TV ? "tv" : "phone";
            JSONArray assets = json.optJSONArray("assets");
            Info fallback = null;
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) continue;
                String name = asset.optString("name");
                String url = asset.optString("browser_download_url");
                if (!name.toLowerCase().endsWith(".apk") || url.isEmpty()) continue;
                Info candidate = new Info();
                candidate.versionCode = info.versionCode;
                candidate.tag = info.tag;
                candidate.notes = info.notes;
                candidate.url = url;
                candidate.size = asset.optLong("size");
                if (name.toLowerCase().contains(want)) {
                    return candidate;
                }
                if (fallback == null) fallback = candidate;
            }
            return fallback;
        } finally {
            conn.disconnect();
        }
    }

    private static int parseVersion(String tag) {
        if (tag == null) return -1;
        Matcher matcher = VERSION.matcher(tag);
        if (!matcher.find()) return -1;
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static boolean ensureInstallPermission(Activity activity) {
        if (Build.VERSION.SDK_INT < 26) {
            return true;
        }
        if (activity.getPackageManager().canRequestPackageInstalls()) {
            return true;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
            Toast.makeText(activity, "请允许安装未知来源应用，然后重新检查更新",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(activity, "无法打开安装权限设置", Toast.LENGTH_LONG).show();
        }
        return false;
    }

    static void downloadAndInstall(Activity activity, Info info) {
        ProgressDialog dialog = new ProgressDialog(activity);
        dialog.setTitle("正在下载 " + info.tag);
        dialog.setMessage(formatSize(info.size));
        dialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        dialog.setMax(100);
        dialog.setCancelable(false);
        dialog.show();

        new Thread(() -> {
            try {
                File apk = download(activity, info, (percent, done, total) ->
                        activity.runOnUiThread(() -> {
                            dialog.setProgress(percent);
                            dialog.setMessage(formatSize(done) + " / " + (total > 0
                                    ? formatSize(total) : "?"));
                        }));
                activity.runOnUiThread(() -> {
                    dialog.dismiss();
                    try {
                        verifyApk(activity, apk, info.versionCode);
                        install(activity, apk);
                    } catch (Exception e) {
                        Toast.makeText(activity, "安装包校验失败：" + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                Log.w(TAG, "update download failed", e);
                activity.runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(activity, "下载失败：" + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }, "update-download").start();
    }

    private static File download(Activity activity, Info info, Progress progress)
            throws Exception {
        File dir = new File(activity.getCacheDir(), "updates");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建缓存目录");
        }
        File target = new File(dir, "tyzb-" + info.versionCode + ".apk");
        File part = new File(dir, target.getName() + ".part");
        Exception last = null;
        for (int attempt = 1; attempt <= DOWNLOAD_ATTEMPTS; attempt++) {
            HttpURLConnection conn = open(info.url);
            try {
                long startAt = part.length();
                long expected = info.size > 0 ? info.size : -1;
                if (expected > 0 && startAt >= expected) {
                    if (startAt > expected) {
                        if (!part.delete()) {
                            throw new IOException("无法清理残留安装包");
                        }
                        startAt = 0;
                    } else {
                        finishDownload(part, target);
                        return target;
                    }
                }
                if (startAt > 0) {
                    conn.setRequestProperty("Range", "bytes=" + startAt + "-");
                }
                int code = conn.getResponseCode();
                boolean append = code == HttpURLConnection.HTTP_PARTIAL && startAt > 0;
                if (code != HttpURLConnection.HTTP_OK && !append) {
                    throw new IOException("HTTP " + code);
                }
                long total = expected;
                if (total <= 0) {
                    long remaining = conn.getContentLength();
                    total = remaining > 0 ? startAt + remaining : -1;
                }
                long done = append ? startAt : 0;
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(part, append)) {
                    byte[] buffer = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                        done += n;
                        int percent = total > 0
                                ? (int) Math.min(100, done * 100 / total) : 0;
                        progress.onProgress(percent, done, total);
                    }
                }
                if (expected > 0 && part.length() != expected) {
                    throw new IOException("下载不完整 "
                            + part.length() + "/" + expected);
                }
                if (part.length() <= 0) {
                    throw new IOException("下载内容为空");
                }
                finishDownload(part, target);
                return target;
            } catch (Exception e) {
                last = e;
                Log.w(TAG, "update download attempt " + attempt + " failed", e);
                if (attempt < DOWNLOAD_ATTEMPTS) {
                    try {
                        Thread.sleep(Math.min(5_000L, 1_000L << (attempt - 1)));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException("下载已取消", interrupted);
                    }
                }
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("下载失败，请检查网络后重试", last);
    }

    private static void finishDownload(File part, File target) throws IOException {
        if (part.renameTo(target)) {
            return;
        }
        if (target.exists() && target.delete() && part.renameTo(target)) {
            return;
        }
        throw new IOException("保存安装包失败");
    }

    private static void verifyApk(Activity activity, File apk, int expectedVersion)
            throws Exception {
        PackageInfo archive = activity.getPackageManager().getPackageArchiveInfo(
                apk.getAbsolutePath(), 0);
        if (archive == null) {
            throw new IOException("无法读取 APK");
        }
        if (!activity.getPackageName().equals(archive.packageName)) {
            throw new IOException("包名不匹配：" + archive.packageName);
        }
        long version = Build.VERSION.SDK_INT >= 28
                ? archive.getLongVersionCode() : archive.versionCode;
        if (version != expectedVersion) {
            throw new IOException("版本号不匹配：" + version);
        }
        PackageInfo installed = activity.getPackageManager().getPackageInfo(
                activity.getPackageName(), 0);
        long installedVersion = Build.VERSION.SDK_INT >= 28
                ? installed.getLongVersionCode() : installed.versionCode;
        if (version <= installedVersion) {
            throw new IOException("安装包版本未高于当前版本");
        }
    }

    private static void install(Activity activity, File apk) {
        Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "无法启动安装器：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
        conn.setConnectTimeout(20_000);
        conn.setReadTimeout(90_000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        return conn;
    }

    private static String read(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(16 * 1024);
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
        }
        return out.toString("UTF-8");
    }

    private static String formatSize(long bytes) {
        if (bytes <= 0) return "未知大小";
        if (bytes < 1024 * 1024) return String.format(java.util.Locale.US,
                "%.0f KB", bytes / 1024f);
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576f);
    }
}
