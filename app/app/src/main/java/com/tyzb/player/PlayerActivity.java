package com.tyzb.player;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.util.Log;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PlayerActivity extends Activity {
    static final String EXTRA_TITLE = "title";
    static final String EXTRA_LINES = "lines";
    static final String EXTRA_MATCH_ID = "matchId";
    static final String EXTRA_CHANNELS = "channels";
    static final String EXTRA_CHANNEL_INDEX = "channelIndex";

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private final List<Models.Line> lines = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<TextView> lineRows = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private PlayerView playerView;
    private ExoPlayer player;
    private HlsMediaSource.Factory hlsFactory;
    private ProgressiveMediaSource.Factory progressiveFactory;
    private ProgressBar spinner;
    private TextView errorView;
    private LinearLayout topBar;
    private TextView topTitle;
    private TextView topLine;
    private TextView mediaVideoInfo;
    private TextView mediaAudioInfo;
    private LinearLayout mediaBadge;
    private FrameLayout.LayoutParams mediaBadgeLp;
    private LinearLayout osd;
    private View lockOverlay;
    private LinearLayout lockBadge;
    private TextView aspectRow;
    private TextView lockRow;
    private TextView lineHeader;
    private FrameLayout rootView;

    private int index = 0;
    private int retries = 0;
    private int switches = 0;
    private boolean osdVisible = false;
    private boolean locked = false;
    private boolean fill = false;
    private String title = "";
    private long matchId = 0;
    private boolean highResDirect;
    private volatile int playToken;
    private boolean lineRefreshing = false;
    private boolean lineRefreshTried = false;
    private Format videoFormat;
    private Format audioFormat;
    private String videoDecoderName = "";
    private final List<Channel> channels = new ArrayList<>();
    private int channelIndex = -1;
    private LinearLayout lineBox;

    private static final class Channel {
        final String title;
        final List<Models.Line> lines;

        Channel(String title, List<Models.Line> lines) {
            this.title = title;
            this.lines = lines;
        }
    }

    private final Runnable hideOsdTask = this::hideOsd;
    private final Runnable hideChromeTask = this::hideTopChrome;
    private final Runnable allowLineRefreshTask = () -> {
        if (player != null && player.getPlaybackState() == Player.STATE_READY) {
            lineRefreshTried = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!Mode.TV) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }
        hideSystemBars();

        title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null) title = "";
        matchId = getIntent().getLongExtra(EXTRA_MATCH_ID, 0);
        parseLines(getIntent().getStringExtra(EXTRA_LINES));
        parseChannels(getIntent().getStringExtra(EXTRA_CHANNELS),
                getIntent().getIntExtra(EXTRA_CHANNEL_INDEX, -1));
        if (channelIndex >= 0 && channelIndex < channels.size()) {
            Channel channel = channels.get(channelIndex);
            title = channel.title;
            lines.clear();
            lines.addAll(channel.lines);
        }
        if (lines.isEmpty()) {
            Toast.makeText(this, "没有可用线路", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        buildUi();
        buildPlayer();
        switches = 0;
        start(savedLineIndex(), true);
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void parseLines(String json) {
        if (json == null) return;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                Models.Line line = new Models.Line();
                line.name = o.optString("name", "线路 " + (i + 1));
                line.url = o.optString("url");
                if (!line.url.isEmpty()) {
                    lines.add(line);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void parseChannels(String json, int index) {
        if (json == null) return;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("t");
                JSONArray items = o.optJSONArray("l");
                List<Models.Line> list = new ArrayList<>();
                for (int j = 0; items != null && j < items.length(); j++) {
                    JSONObject item = items.optJSONObject(j);
                    if (item == null) continue;
                    Models.Line line = new Models.Line();
                    line.name = item.optString("name", "线路 " + (j + 1));
                    line.url = item.optString("url");
                    if (!line.url.isEmpty()) list.add(line);
                }
                if (name.isEmpty() || list.isEmpty()) continue;
                channels.add(new Channel(name, list));
            }
            channelIndex = index >= 0 && index < channels.size() ? index : -1;
        } catch (Exception ignored) {
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setShutterBackgroundColor(Color.BLACK);
        playerView.setKeepContentOnPlayerReset(true);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        spinner = new ProgressBar(this);
        FrameLayout.LayoutParams spinnerLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 52), Ui.dp(this, 52));
        spinnerLp.gravity = Gravity.CENTER;
        root.addView(spinner, spinnerLp);

        topBar = Ui.column(this);
        topBar.setPadding(Ui.dp(this, 18), Ui.dp(this, 11), Ui.dp(this, 18), Ui.dp(this, 11));
        topTitle = Ui.text(this, title, Mode.TV ? 17 : 14, Ui.TEXT, true);
        topLine = Ui.text(this, "", Mode.TV ? 12 : 11, Ui.alpha(Ui.TEXT, 0xB0), false);
        LinearLayout.LayoutParams lineLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lineLp.topMargin = Ui.dp(this, 4);
        topBar.addView(topTitle);
        topBar.addView(topLine, lineLp);

        topBar.setBackground(Glass.chrome(this, 18));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        topLp.leftMargin = Ui.dp(this, Mode.TV ? 22 : 12);
        topLp.topMargin = Ui.dp(this, Mode.TV ? 18 : 10);
        root.addView(topBar, topLp);

        mediaBadge = Ui.column(this);
        mediaBadge.setBackground(Glass.chrome(this, 999));
        mediaBadge.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        mediaBadge.setFocusable(false);
        mediaBadge.setClickable(false);

        LinearLayout primary = Ui.row(this);
        TextView brand = Ui.text(this, "TYZB", Mode.TV ? 10 : 9, Ui.ACCENT, true);
        LinearLayout.LayoutParams brandLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brandLp.rightMargin = Ui.dp(this, 8);
        primary.addView(brand, brandLp);
        mediaVideoInfo = Ui.text(this, "", Mode.TV ? 11 : 10,
                Ui.alpha(Ui.TEXT, 0xDC), false);
        mediaVideoInfo.setMaxWidth(Ui.dp(this, Mode.TV ? 820 : 500));
        mediaVideoInfo.setLineSpacing(Ui.dp(this, 2), 1f);
        primary.addView(mediaVideoInfo);
        mediaBadge.addView(primary, Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mediaAudioInfo = Ui.text(this, "", Mode.TV ? 10 : 9,
                Ui.alpha(Ui.TEXT, 0xA8), false);
        mediaAudioInfo.setMaxWidth(Ui.dp(this, Mode.TV ? 820 : 500));
        LinearLayout.LayoutParams audioInfoLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        audioInfoLp.topMargin = Ui.dp(this, 4);
        mediaBadge.addView(mediaAudioInfo, audioInfoLp);
        mediaBadge.setVisibility(View.GONE);
        mediaBadgeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mediaBadgeLp.gravity = Gravity.BOTTOM | Gravity.END;
        mediaBadgeLp.rightMargin = Ui.dp(this, Mode.TV ? 22 : 12);
        mediaBadgeLp.bottomMargin = Ui.dp(this, Mode.TV ? 24 : 14);
        root.addView(mediaBadge, mediaBadgeLp);

        errorView = Ui.text(this, "", 14, Ui.alpha(Ui.TEXT, 0xD0), false);
        errorView.setVisibility(View.GONE);
        errorView.setGravity(Gravity.CENTER);
        errorView.setBackground(Glass.chrome(this, 16));
        errorView.setPadding(Ui.dp(this, 22), Ui.dp(this, 12), Ui.dp(this, 22), Ui.dp(this, 12));
        FrameLayout.LayoutParams errorLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        errorLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        errorLp.bottomMargin = Ui.dp(this, 56);
        root.addView(errorView, errorLp);

        osd = buildOsd();
        FrameLayout.LayoutParams osdLp = new FrameLayout.LayoutParams(
                Ui.dp(this, Mode.TV ? 380 : 300), ViewGroup.LayoutParams.MATCH_PARENT);
        osdLp.gravity = Gravity.END;
        osdLp.setMargins(0, Ui.dp(this, Mode.TV ? 16 : 10),
                Ui.dp(this, Mode.TV ? 16 : 10), Ui.dp(this, Mode.TV ? 16 : 10));
        osd.setVisibility(View.GONE);
        root.addView(osd, osdLp);

        lockOverlay = new View(this);
        lockOverlay.setClickable(true);
        lockOverlay.setOnClickListener(v -> {
        });
        lockOverlay.setVisibility(View.GONE);
        root.addView(lockOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        lockBadge = Ui.row(this);
        lockBadge.setBackground(Glass.chrome(this, 999));
        lockBadge.setPadding(Ui.dp(this, 18), Ui.dp(this, 11),
                Ui.dp(this, 18), Ui.dp(this, 11));
        lockBadge.addView(Ui.text(this, "锁定中 · OK 解锁", 14, Ui.TEXT, true));
        lockBadge.setFocusable(true);
        lockBadge.setClickable(true);
        lockBadge.setOnClickListener(v -> unlockScreen());
        lockBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams lockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lockLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        lockLp.leftMargin = Ui.dp(this, 18);
        root.addView(lockBadge, lockLp);

        setContentView(root);
        rootView = root;
        root.requestFocus();
        root.setOnClickListener(v -> {
            if (!osdVisible) showOsd();
        });
        root.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getRepeatCount() == 0
                    && !osdVisible
                    && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                    || keyCode == KeyEvent.KEYCODE_UNKNOWN)) {
                if (errorView != null && errorView.getVisibility() == View.VISIBLE) {
                    retryFromError();
                    return true;
                }
                showOsd();
                return true;
            }
            return false;
        });
    }

    private LinearLayout buildOsd() {
        LinearLayout panel = Ui.column(this);
        panel.setBackground(Glass.panel(this, 22, false));
        panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        panel.setFocusable(false);

        TextView heading = Ui.text(this, "线路选择", 16, Ui.ACCENT, true);
        panel.addView(heading);

        lineHeader = Ui.text(this, "", 11, Ui.MUTED, false);
        LinearLayout.LayoutParams headerLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.topMargin = Ui.dp(this, 4);
        headerLp.bottomMargin = Ui.dp(this, 10);
        panel.addView(lineHeader, headerLp);

        lockRow = Ui.text(this, "锁定屏幕（防误触）", 13, Ui.alpha(Ui.TEXT, 0xD8), false);
        lockRow.setPadding(Ui.dp(this, 14), Ui.dp(this, 11),
                Ui.dp(this, 14), Ui.dp(this, 11));
        lockRow.setFocusable(true);
        lockRow.setClickable(true);
        lockRow.setBackground(Glass.pill(this, false, false));
        lockRow.setOnFocusChangeListener((v, has) -> {
            lockRow.setTextColor(has ? Ui.ACCENT : Ui.alpha(Ui.TEXT, 0xD8));
            lockRow.setBackground(Glass.pill(this, false, has));
        });
        lockRow.setOnClickListener(v -> lockScreen());
        LinearLayout.LayoutParams lockRowLp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lockRowLp.bottomMargin = Ui.dp(this, 8);
        panel.addView(lockRow, lockRowLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(false);
        lineBox = Ui.column(this);
        rebuildLineRows();
        scroll.addView(lineBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        aspectRow = Ui.text(this, "", 13, Ui.MUTED, false);
        aspectRow.setPadding(Ui.dp(this, 14), Ui.dp(this, 11),
                Ui.dp(this, 14), Ui.dp(this, 11));
        aspectRow.setFocusable(true);
        aspectRow.setClickable(true);
        aspectRow.setOnFocusChangeListener((v, has) -> {
            aspectRow.setTextColor(has ? Ui.ACCENT : Ui.MUTED);
            aspectRow.setBackground(has ? Glass.pill(this, false, true) : null);
        });
        aspectRow.setOnClickListener(v -> toggleAspect());
        panel.addView(aspectRow, Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refreshAspectLabel();

        return panel;
    }

    private void rebuildLineRows() {
        if (lineBox == null) return;
        lineBox.removeAllViews();
        lineRows.clear();
        for (int i = 0; i < lines.size(); i++) {
            final int which = i;
            TextView row = Ui.text(this, (i + 1) + ".  " + lines.get(i).name, 14,
                    Ui.alpha(Ui.TEXT, 0xE0), false);
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 11),
                    Ui.dp(this, 14), Ui.dp(this, 11));
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackground(null);
            row.setOnFocusChangeListener((v, has) -> {
                row.setBackground(has ? Glass.pill(this, false, true) : null);
                row.setTextColor(has ? Ui.ACCENT : Ui.alpha(Ui.TEXT, 0xE0));
            });
            row.setOnClickListener(v -> selectLine(which));
            row.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN
                        && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                    selectLine(which);
                    return true;
                }
                return false;
            });
            LinearLayout.LayoutParams rowLp = Ui.lp(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Ui.dp(this, 2);
            lineBox.addView(row, rowLp);
            lineRows.add(row);
        }
    }

    private void buildPlayer() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Referer", "http://WJiZxLXA2.com/");
        headers.put("Accept", "*/*");
        headers.put("Accept-Language", "zh-CN,zh;q=0.9");

        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(UA)
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(20_000)
                .setAllowCrossProtocolRedirects(true);

        hlsFactory = new HlsMediaSource.Factory(http).setAllowChunklessPreparation(true);
        progressiveFactory = new ProgressiveMediaSource.Factory(http);

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 60_000, 2_500, 4_000)
                .setTargetBufferBytes(96 * 1024 * 1024)
                .build();
        ExoPlayer.Builder builder = new ExoPlayer.Builder(this)
                .setLoadControl(loadControl);
        Mp2Support.configure(builder, this);
        player = builder.build();
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override
            public void onVideoInputFormatChanged(EventTime eventTime, Format format,
                                                  DecoderReuseEvaluation reuse) {
                final int token = playToken;
                boolean direct = CodecPolicy.directOnly(format);
                Log.d("tyzb", "video " + CodecPolicy.describe(format)
                        + " direct=" + direct);
                runOnUiThread(() -> {
                    if (token != playToken) return;
                    highResDirect = direct;
                    videoFormat = format;
                    refreshMediaInfo();
                });
            }

            @Override
            public void onAudioInputFormatChanged(EventTime eventTime, Format format,
                                                  DecoderReuseEvaluation reuse) {
                final int token = playToken;
                Log.d("tyzb", "audio " + format.sampleMimeType + " ch=" + format.channelCount
                        + " rate=" + format.sampleRate);
                runOnUiThread(() -> {
                    if (token != playToken) return;
                    audioFormat = format;
                    refreshMediaInfo();
                });
            }

            @Override
            public void onVideoDecoderInitialized(EventTime eventTime, String decoderName,
                                                  long initializedTimestampMs,
                                                  long initializationDurationMs) {
                final int token = playToken;
                Log.d("tyzb", "video decoder=" + decoderName);
                runOnUiThread(() -> {
                    if (token != playToken) return;
                    videoDecoderName = decoderName == null ? "" : decoderName;
                    refreshMediaInfo();
                });
            }

            @Override
            public void onAudioDecoderInitialized(EventTime eventTime, String decoderName,
                                                  long initializedTimestampMs,
                                                  long initializationDurationMs) {
                Log.d("tyzb", "audio decoder=" + decoderName);
            }
        });
        player.setAudioAttributes(AudioAttributes.DEFAULT, true);
        player.setHandleAudioBecomingNoisy(true);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING || state == Player.STATE_IDLE) {
                    showSpinner(true);
                } else if (state == Player.STATE_READY) {
                    showSpinner(false);
                    hideError();
                    retries = 0;
                    switches = 0;
                    handler.removeCallbacks(allowLineRefreshTask);
                    handler.postDelayed(allowLineRefreshTask, 30_000L);
                    rememberLine(index);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                showSpinner(false);
                handleError(error);
            }
        });
        playerView.setPlayer(player);
    }

    private void start(int which, boolean reset) {
        if (which < 0 || which >= lines.size()) return;
        if (reset) retries = 0;
        index = which;
        playToken++;
        Models.Line line = lines.get(which);
        highResDirect = looksHighRes(title) || looksHighRes(line.name);
        resetMediaInfo();
        MediaItem.Builder builder = new MediaItem.Builder().setUri(line.url);
        if (line.url.contains("/live/")) {
            builder.setLiveConfiguration(new MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(2_500)
                    .setMinPlaybackSpeed(0.96f)
                    .setMaxPlaybackSpeed(1.05f)
                    .build());
        }
        MediaItem item = builder.build();
        MediaSource source = isHls(line.url)
                ? hlsFactory.createMediaSource(item)
                : progressiveFactory.createMediaSource(item);
        player.setMediaSource(source);
        player.prepare();
        player.play();
        topTitle.setText(title);
        topLine.setText(line.name + "  ·  " + (which + 1) + "/" + lines.size()
                + (lines.size() > 1 ? "  ·  OK 换线路" : ""));
        showTopChrome();
        scheduleChromeHide(4_500);
        showSpinner(true);
        refreshSelection();
    }

    private boolean isHls(String url) {
        String lower = url.toLowerCase();
        return lower.contains(".m3u8") || lower.contains("/live/");
    }

    private void switchChannel(int delta) {
        if (channels.size() < 2 || channelIndex < 0) return;
        int which = (channelIndex + delta + channels.size()) % channels.size();
        channelIndex = which;
        Channel channel = channels.get(which);
        int keep = index >= 0 && index < channel.lines.size() ? index : 0;
        title = channel.title;
        lines.clear();
        lines.addAll(channel.lines);
        rebuildLineRows();
        switches = 0;
        lineRefreshTried = false;
        Log.d("tyzb", "channel " + (which + 1) + "/" + channels.size() + " " + channel.title);
        Toast.makeText(this, channel.title + "  " + (which + 1) + "/" + channels.size(),
                Toast.LENGTH_SHORT).show();
        start(keep, true);
    }

    private void handleError(PlaybackException error) {
        Log.e("tyzb", "player error code=" + error.errorCode, error);
        boolean dead = isDeadUrl(error);
        if (!dead && retries < 2) {
            retries++;
            showError("信号中断，正在重连 (" + retries + "/2)");
            handler.postDelayed(() -> start(index, false), 1_500L * retries);
        } else if (lines.size() > 1 && switches < lines.size() - 1) {
            switches++;
            showError(dead ? "该线路已失效，切换中…" : "切换备用线路…");
            handler.postDelayed(() -> start((index + 1) % lines.size(), true), dead ? 350 : 800);
        } else if (matchId > 0 && !lineRefreshTried) {
            lineRefreshTried = true;
            refreshLines(false);
        } else {
            if (highResDirect) {
                showError("此设备硬件不支持该 4K/HDR 编码\n请切换高清频道");
            } else if (matchId > 0) {
                showError("线路已失效，重新拉取失败\n按 OK 重试");
            } else {
                showError("所有线路暂不可用，按 OK 重试");
            }
        }
    }

    private void retryFromError() {
        if (matchId > 0) {
            lineRefreshTried = false;
            refreshLines(true);
            return;
        }
        retries = 0;
        switches = 0;
        start(index, true);
    }

    private void refreshLines(boolean manual) {
        if (matchId <= 0 || lineRefreshing) return;
        lineRefreshing = true;
        final long mid = matchId;
        final String preferred = index >= 0 && index < lines.size()
                ? lines.get(index).name : "";
        showError(manual ? "正在重新拉取线路…" : "线路已失效，正在重新拉取…");
        io.execute(() -> {
            final List<Models.Line> fresh = new ArrayList<>();
            String failure = "";
            try {
                JSONObject env = new JSONObject(NativeCore.detail(mid));
                if (env.optBoolean("ok")) {
                    JSONObject data = env.optJSONObject("data");
                    JSONArray arr = data == null ? null : data.optJSONArray("lines");
                    for (int i = 0; arr != null && i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String url = item.optString("url");
                        if (url.isEmpty()) continue;
                        Models.Line line = new Models.Line();
                        line.name = item.optString("name", "线路" + (i + 1));
                        line.url = url;
                        fresh.add(line);
                    }
                } else {
                    failure = env.optString("error");
                }
            } catch (Exception e) {
                failure = e.getMessage() == null ? "" : e.getMessage();
            }
            final String errorText = failure;
            runOnUiThread(() -> {
                lineRefreshing = false;
                if (isFinishing() || isDestroyed() || mid != matchId) return;
                if (fresh.isEmpty()) {
                    Log.w("tyzb", "detail refresh failed mid=" + mid + " " + errorText);
                    showError("重新拉取线路失败\n按 OK 重试");
                    return;
                }
                int keep = preferredLineIndex(fresh, preferred);
                lines.clear();
                lines.addAll(fresh);
                rebuildLineRows();
                switches = 0;
                retries = 0;
                Log.d("tyzb", "detail refreshed mid=" + mid + " lines=" + fresh.size());
                showError("线路已刷新，正在连接…");
                start(keep, true);
            });
        });
    }

    private int preferredLineIndex(List<Models.Line> fresh, String preferred) {
        if (preferred == null || preferred.isEmpty()) return 0;
        for (int i = 0; i < fresh.size(); i++) {
            if (preferred.equals(fresh.get(i).name)) return i;
        }
        String preferredKind = lineKindKey(preferred);
        if (!preferredKind.isEmpty()) {
            for (int i = 0; i < fresh.size(); i++) {
                if (preferredKind.equals(lineKindKey(fresh.get(i).name))) return i;
            }
        }
        return 0;
    }

    private String lineKindKey(String name) {
        if (name == null) return "";
        String lower = name.toLowerCase();
        if (lower.contains("中文") || lower.contains("解说")) return "commentary";
        if (lower.contains("原声") || lower.contains("英文")
                || lower.contains("外语") || lower.contains("海外")) return "original";
        if (lower.contains("直播")) return "live";
        return "";
    }

    /** A 404/410 means the CDN dropped the channel, so retrying it is pointless. */
    private boolean isDeadUrl(PlaybackException error) {
        Throwable cause = error.getCause();
        for (int depth = 0; cause != null && depth < 6; depth++) {
            if (cause instanceof HttpDataSource.InvalidResponseCodeException) {
                int code = ((HttpDataSource.InvalidResponseCodeException) cause).responseCode;
                return code == 404 || code == 410 || code == 403;
            }
            cause = cause.getCause();
        }
        return false;
    }

    private void selectLine(int which) {
        switches = 0;
        start(which, true);
        hideOsd();
    }

    private int savedLineIndex() {
        if (matchId == 0) return 0;
        int saved = getSharedPreferences("lines", MODE_PRIVATE)
                .getInt("line_" + matchId, 0);
        return saved >= 0 && saved < lines.size() ? saved : 0;
    }

    private void rememberLine(int which) {
        if (matchId == 0) return;
        getSharedPreferences("lines", MODE_PRIVATE)
                .edit().putInt("line_" + matchId, which).apply();
    }

    private void showTopChrome() {
        if (topBar == null || locked) return;
        handler.removeCallbacks(hideChromeTask);
        topBar.setVisibility(View.VISIBLE);
        topBar.animate().alpha(1f).setDuration(140).start();
        if (mediaBadge != null && videoFormat != null) {
            mediaBadge.setVisibility(View.VISIBLE);
            mediaBadge.animate().alpha(1f).setDuration(140).start();
        }
    }

    private void scheduleChromeHide(long delayMs) {
        handler.removeCallbacks(hideChromeTask);
        handler.postDelayed(hideChromeTask, delayMs);
    }

    private void hideTopChrome() {
        if (topBar == null || osdVisible) return;
        handler.removeCallbacks(hideChromeTask);
        topBar.animate().alpha(0f).setDuration(220)
                .withEndAction(() -> {
                    if (topBar.getAlpha() <= 0.01f) {
                        topBar.setVisibility(View.GONE);
                    }
                }).start();
        if (mediaBadge != null && mediaBadge.getVisibility() == View.VISIBLE) {
            mediaBadge.animate().alpha(0f).setDuration(220)
                    .withEndAction(() -> mediaBadge.setVisibility(View.GONE)).start();
        }
    }

    private void toggleAspect() {
        fill = !fill;
        playerView.setResizeMode(fill
                ? AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                : AspectRatioFrameLayout.RESIZE_MODE_FIT);
        refreshAspectLabel();
    }

    private static boolean looksHighRes(String value) {
        return value != null && value.matches("(?i).*(4k|uhd|超高清).*");
    }
    private void lockScreen() {
        if (locked) return;
        locked = true;
        hideOsd();
        if (mediaBadge != null) mediaBadge.setVisibility(View.GONE);
        handler.removeCallbacks(hideChromeTask);
        topBar.animate().cancel();
        topBar.setAlpha(0f);
        topBar.setVisibility(View.GONE);
        lockOverlay.setVisibility(View.VISIBLE);
        lockBadge.setVisibility(View.VISIBLE);
        lockBadge.setAlpha(1f);
        if (Mode.TV) {
            lockBadge.requestFocus();
        }
        handler.postDelayed(() -> {
            if (locked) {
                lockBadge.animate().alpha(0.35f).setDuration(400).start();
            }
        }, 3_500);
    }

    private void unlockScreen() {
        if (!locked) return;
        locked = false;
        lockOverlay.setVisibility(View.GONE);
        lockBadge.setVisibility(View.GONE);
        lockBadge.setAlpha(1f);
        if (rootView != null) {
            rootView.requestFocus();
        }
        showTopChrome();
        scheduleChromeHide(2_000);
    }

    private boolean isConfirmKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_MENU;
    }

    private void refreshAspectLabel() {
        if (aspectRow == null) return;
        aspectRow.setText("画面比例：" + (fill ? "铺满" : "适应") + "   (OK 切换)");
    }

    private void resetMediaInfo() {
        videoFormat = null;
        audioFormat = null;
        videoDecoderName = "";
        refreshMediaInfo();
    }

    private void refreshMediaInfo() {
        String video = PlaybackInfo.videoLine(videoFormat, videoDecoderName);
        String audio = PlaybackInfo.audioLine(audioFormat);
        if (mediaVideoInfo != null) {
            mediaVideoInfo.setText(video);
        }
        if (mediaAudioInfo != null) {
            mediaAudioInfo.setText(audio);
            mediaAudioInfo.setVisibility(audio.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (mediaBadge != null) {
            boolean show = videoFormat != null && topBar != null
                    && topBar.getVisibility() == View.VISIBLE
                    && topBar.getAlpha() > 0.05f && !locked;
            if (show) {
                mediaBadge.setVisibility(View.VISIBLE);
                mediaBadge.setAlpha(1f);
            } else {
                mediaBadge.setVisibility(View.GONE);
            }
        }
        if (videoFormat != null && topBar != null && !osdVisible && !locked
                && topBar.getVisibility() == View.VISIBLE) {
            scheduleChromeHide(4_500);
        }
    }

    private void positionMediaBadge(boolean osdOpen) {
        if (mediaBadgeLp == null) return;
        int margin = Ui.dp(this, Mode.TV ? 22 : 12);
        if (osdOpen) {
            margin += Ui.dp(this, Mode.TV ? 380 : 300)
                    + Ui.dp(this, Mode.TV ? 16 : 10) + Ui.dp(this, 14);
        }
        mediaBadgeLp.rightMargin = margin;
        if (mediaBadge != null) mediaBadge.setLayoutParams(mediaBadgeLp);
    }

    private void refreshSelection() {
        if (lineHeader != null) {
            lineHeader.setText("当前：" + (index + 1) + "/" + lines.size()
                    + " · " + lines.get(index).name);
        }
        for (int i = 0; i < lineRows.size() && i < lines.size(); i++) {
            TextView row = lineRows.get(i);
            boolean active = i == index;
            row.setText((active ? "\u25B8  " : "   ") + (i + 1) + ".  " + lines.get(i).name);
            if (!row.hasFocus()) {
                row.setTextColor(active ? Ui.ACCENT : Ui.alpha(Ui.TEXT, 0xE0));
            }
        }
    }

    private void showSpinner(boolean show) {
        spinner.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        errorView.setVisibility(View.GONE);
    }

    private void showOsd() {
        if (locked) return;
        osdVisible = true;
        showTopChrome();
        positionMediaBadge(true);
        osd.setVisibility(View.VISIBLE);
        osd.setAlpha(0f);
        osd.animate().alpha(1f).setDuration(140).start();
        refreshSelection();
        if (!lineRows.isEmpty()) {
            lineRows.get(index).requestFocus();
        }
        handler.removeCallbacks(hideOsdTask);
        handler.removeCallbacks(hideChromeTask);
        handler.postDelayed(hideOsdTask, 12_000);
    }

    private void hideOsd() {
        if (!osdVisible) return;
        osdVisible = false;
        positionMediaBadge(false);
        handler.removeCallbacks(hideOsdTask);
        osd.animate().alpha(0f).setDuration(140)
                .withEndAction(() -> osd.setVisibility(View.GONE)).start();
        scheduleChromeHide(1_200);
        if (rootView != null) {
            rootView.requestFocus();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            lockScreen();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (osdVisible) {
                hideOsd();
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        if (osdVisible && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            hideOsd();
            return true;
        }
        if (!osdVisible && (keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN)) {
            if (event.getRepeatCount() == 0) {
                boolean previous = keyCode == KeyEvent.KEYCODE_DPAD_UP
                        || keyCode == KeyEvent.KEYCODE_CHANNEL_UP;
                switchChannel(previous ? -1 : 1);
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (locked) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_VOLUME_UP
                    || code == KeyEvent.KEYCODE_VOLUME_DOWN
                    || code == KeyEvent.KEYCODE_VOLUME_MUTE
                    || code == KeyEvent.KEYCODE_POWER) {
                return super.dispatchKeyEvent(event);
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && event.getRepeatCount() == 0
                    && isConfirmKey(code)) {
                unlockScreen();
                return true;
            }
            return true;
        }
        if (osdVisible && event.getAction() == KeyEvent.ACTION_DOWN) {
            handler.removeCallbacks(hideOsdTask);
            handler.postDelayed(hideOsdTask, 12_000);
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) {
            player.pause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        if (player != null && player.getPlaybackState() == Player.STATE_READY) {
            player.play();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
