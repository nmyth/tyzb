package com.tyzb.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements HomeAdapter.Listener {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService iptvIo = Executors.newSingleThreadExecutor();
    private final List<Models.MatchGroup> liveData = new ArrayList<>();
    private final List<Models.MatchGroup> channelList = new ArrayList<>();
    private final Map<String, Long> freshAt = new ConcurrentHashMap<>();
    private volatile String channelCache;
    private volatile long channelCacheAt;
    private volatile boolean channelFetching;

    private static final long LIVE_TTL_MS = 60_000;
    private static final long CHANNEL_TTL_MS = 10 * 60_000L;
    private static final long LIVE_TICK_MS = 60_000;
    private static final long UPDATE_START_DELAY_MS = 3_000L;
    private static final long UPDATE_CHECK_INTERVAL_MS = 30 * 60_000L;

    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable liveTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) {
                return;
            }
            if (!"tv".equals(kind)) {
                adapter.tickElapsed(grid);
                if (!loading && hasLiveMatch()) {
                    loadLive(true, true);
                }
            }
            ticker.postDelayed(this, LIVE_TICK_MS);
        }
    };
    private final Runnable updateTick = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) {
                return;
            }
            autoCheckUpdate();
            ticker.postDelayed(this, LIVE_TICK_MS);
        }
    };

    private RecyclerView grid;
    private SwipeRefreshLayout swipe;
    private HomeAdapter adapter;
    private TextView stateView;
    private TextView statusChip;
    private TextView aboutChip;
    private boolean updateChecking;
    private boolean updateDialogShowing;
    private boolean resumed;
    private long updateCheckedAt;
    private String updatePromptTag = "";
    private UpdateManager.Info pendingUpdate;
    private LinearLayout chipRow;
    private final List<TextView> chips = new ArrayList<>();

    private static final String[][] FILTERS = BuildConfig.CHANNELS_ONLY
            ? new String[][]{{"电视", "tv"}}
            : new String[][]{{"热门", "hot"}, {"NBA", "nba"}, {"足球", "1"}, {"篮球", "2"},
                    {"电视", "tv"}};

    private String kind = BuildConfig.CHANNELS_ONLY ? "tv" : "hot";
    private int tokenSeq = 0;
    private int detailSeq = 0;
    private boolean loading = false;
    private boolean loadedOnce = false;
    private long refreshStartedAt = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        NativeCore.init(getFilesDir().getAbsolutePath());
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (!loadedOnce && !loading) {
            reload(false);
        }
        ticker.removeCallbacks(liveTick);
        ticker.postDelayed(liveTick, LIVE_TICK_MS);
        ticker.removeCallbacks(updateTick);
        ticker.postDelayed(updateTick, UPDATE_START_DELAY_MS);
        if (pendingUpdate != null) {
            UpdateManager.Info info = pendingUpdate;
            pendingUpdate = null;
            ticker.postDelayed(() -> showUpdate(info), 500L);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        ticker.removeCallbacks(liveTick);
        ticker.removeCallbacks(updateTick);
        super.onPause();
    }

    private boolean hasLiveMatch() {
        for (Models.MatchGroup g : liveData) {
            if (g.isLive()) {
                return true;
            }
        }
        return false;
    }

    private void buildUi() {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;

        FrameLayout shell = new FrameLayout(this);
        View backdrop = new View(this);
        backdrop.setBackground(Glass.backdrop(this, screenW, screenH));
        shell.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = Ui.column(this);
        int padX = Ui.dp(this, Mode.TV ? 22 : 12);
        root.setPadding(padX, Ui.dp(this, Mode.TV ? 16 : 10),
                padX, Ui.dp(this, Mode.TV ? 10 : 8));

        LinearLayout header = Ui.row(this);
        header.setBackground(Glass.panel(this, Mode.TV ? 24 : 20, false));
        header.setPadding(Ui.dp(this, Mode.TV ? 18 : 12), Ui.dp(this, Mode.TV ? 12 : 9),
                Ui.dp(this, Mode.TV ? 18 : 12), Ui.dp(this, Mode.TV ? 12 : 9));

        LinearLayout titles = Ui.column(this);
        TextView brand = Ui.text(this, "体育直播",
                Mode.TV ? 22 : 18, Ui.TEXT, true);
        titles.addView(brand);
        LinearLayout.LayoutParams titlesLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titlesLp.leftMargin = Ui.dp(this, 2);
        header.addView(titles, titlesLp);

        header.addView(Ui.flexible(this));

        aboutChip = Ui.text(this, "关于", Mode.TV ? 11 : 10, Ui.ACCENT, false);
        aboutChip.setPadding(Ui.dp(this, 8), Ui.dp(this, 4),
                Ui.dp(this, 8), Ui.dp(this, 4));
        aboutChip.setFocusable(true);
        aboutChip.setFocusableInTouchMode(Mode.TV);
        aboutChip.setClickable(true);
        aboutChip.setBackground(Glass.pill(this, false, false));
        aboutChip.setOnClickListener(v -> showAbout());
        aboutChip.setOnFocusChangeListener((v, has) -> {
            aboutChip.setTextColor(has ? Ui.TEXT : Ui.ACCENT);
            aboutChip.setBackground(Glass.pill(this, false, has));
        });
        LinearLayout.LayoutParams aboutLp = Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aboutLp.rightMargin = Ui.dp(this, 10);
        header.addView(aboutChip, aboutLp);

        statusChip = Ui.text(this, "", Mode.TV ? 11 : 10, Ui.alpha(Ui.MUTED, 0xD0), false);
        statusChip.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        header.addView(statusChip, Ui.lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(header, Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams chipsLp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = Ui.dp(this, Mode.TV ? 10 : 6);
        root.addView(buildChipRow(), chipsLp);

        FrameLayout content = new FrameLayout(this);
        grid = new RecyclerView(this);
        grid.setLayoutManager(new GridLayoutManager(this, Mode.columns(
                getResources().getConfiguration().screenWidthDp)));
        grid.setClipToPadding(false);
        grid.setPadding(Ui.dp(this, Mode.TV ? 8 : 4), Ui.dp(this, Mode.TV ? 6 : 4),
                Ui.dp(this, Mode.TV ? 8 : 4), Ui.dp(this, Mode.TV ? 6 : 4));
        grid.addItemDecoration(new HomeAdapter.Spacing(Ui.dp(this, Mode.TV ? 16 : 11)));
        grid.setItemAnimator(null);
        grid.setFocusable(false);
        grid.setVerticalScrollBarEnabled(false);
        adapter = new HomeAdapter(this, this);
        grid.setAdapter(adapter);
        content.addView(grid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        stateView = Ui.text(this, "加载中…", Mode.TV ? 15 : 13, Ui.alpha(Ui.MUTED, 0xE6), false);
        stateView.setGravity(Gravity.CENTER);
        stateView.setFocusable(true);
        stateView.setClickable(true);
        stateView.setBackground(Glass.panel(this, 22, false));
        stateView.setOnClickListener(v -> {
            if (!loading) reload(true);
        });
        FrameLayout.LayoutParams stateLp = new FrameLayout.LayoutParams(
                Ui.dp(this, Mode.TV ? 420 : 280), ViewGroup.LayoutParams.WRAP_CONTENT);
        stateLp.gravity = Gravity.CENTER;
        content.addView(stateView, stateLp);

        LinearLayout.LayoutParams contentLp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        contentLp.topMargin = Ui.dp(this, Mode.TV ? 10 : 6);
        root.addView(content, contentLp);

        if (Mode.TV) {
            TextView hint = Ui.text(this,
                    "OK 播放/展开    ↑↓←→ 选择    MENU 刷新", 11, Ui.alpha(Ui.MUTED, 0x99), false);
            hint.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams hintLp = Ui.lp(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hintLp.topMargin = Ui.dp(this, 8);
            root.addView(hint, hintLp);
        }

        swipe = new SwipeRefreshLayout(this);
        swipe.setColorSchemeColors(Ui.ACCENT);
        swipe.setProgressBackgroundColorSchemeColor(0xFF151A24);
        swipe.setDistanceToTriggerSync(Ui.dp(this, 48));
        swipe.setProgressViewOffset(false, 0, Ui.dp(this, 64));
        swipe.setOnChildScrollUpCallback((parent, child) -> grid.canScrollVertically(-1));
        swipe.setOnRefreshListener(() -> {
            refreshStartedAt = SystemClock.elapsedRealtime();
            reload(true);
        });
        swipe.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shell.addView(swipe, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(shell);
        grid.post(this::focusFirstIfIdle);
    }

    private void autoCheckUpdate() {
        long now = SystemClock.elapsedRealtime();
        if (updateChecking || updateDialogShowing) return;
        if (updateCheckedAt > 0 && now - updateCheckedAt < UPDATE_CHECK_INTERVAL_MS) return;
        updateCheckedAt = now;
        checkUpdate(false);
    }

    private void checkUpdate(boolean manual) {
        if (updateChecking) return;
        updateChecking = true;
        updateCheckedAt = SystemClock.elapsedRealtime();
        if (manual) setChip("检查更新…");
        UpdateManager.check(this, (info, error) -> {
            updateChecking = false;
            if (manual) setChip("已更新");
            if (error != null) {
                if (manual) toast("检查失败：" + error);
                return;
            }
            if (info == null || info.versionCode <= BuildConfig.VERSION_CODE) {
                if (manual) toast("已是最新版本");
                return;
            }
            if (!manual && info.versionCode <= ignoredUpdateCode()) return;
            if (!manual && info.tag.equals(updatePromptTag)) return;
            if (isFinishing() || isDestroyed()) return;
            if (resumed) {
                showUpdate(info);
            } else {
                pendingUpdate = info;
            }
        });
    }

    private void showUpdate(UpdateManager.Info info) {
        if (isFinishing() || updateDialogShowing) return;
        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.length() > 800) {
            notes = notes.substring(0, 800) + "…";
        }
        String message = "当前版本：" + BuildConfig.VERSION_NAME
                + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "最新版本：" + info.tag;
        if (!notes.isEmpty()) {
            message += "\n\n" + notes;
        }
        updatePromptTag = info.tag;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("发现新版本")
                .setMessage(message)
                .setPositiveButton("立即更新", (ignored, which) -> {
                    if (UpdateManager.ensureInstallPermission(this)) {
                        UpdateManager.downloadAndInstall(this, info);
                    }
                })
                .setNeutralButton("稍后", null)
                .setNegativeButton("忽略此版本", (ignored, which) -> ignoreUpdate(info))
                .create();
        updateDialogShowing = true;
        dialog.setOnShowListener(ignored -> {
            if (Mode.TV) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
            }
        });
        dialog.setOnDismissListener(ignored -> updateDialogShowing = false);
        dialog.show();
    }

    private int ignoredUpdateCode() {
        return getSharedPreferences("update", MODE_PRIVATE)
                .getInt("ignored_version_code", 0);
    }

    private void ignoreUpdate(UpdateManager.Info info) {
        getSharedPreferences("update", MODE_PRIVATE).edit()
                .putInt("ignored_version_code", info.versionCode).apply();
        updatePromptTag = info.tag;
        toast("已忽略 " + info.tag + " 的更新提示");
    }

    private void showAbout() {
        String message = "版本：" + BuildConfig.VERSION_NAME
                + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "包名：" + getPackageName() + "\n"
                + "内核：Rust + Media3\n"
                + "更新源：" + BuildConfig.UPDATE_REPO;
        new AlertDialog.Builder(this)
                .setTitle("关于 tyzb")
                .setMessage(message)
                .setPositiveButton("检查更新", (dialog, which) -> checkUpdate(true))
                .setNegativeButton("关闭", null)
                .show();
    }

    private LinearLayout buildChipRow() {
        chipRow = Ui.row(this);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);

        LinearLayout inner = Ui.row(this);
        inner.setPadding(Ui.dp(this, Mode.TV ? 4 : 2), 0,
                Ui.dp(this, Mode.TV ? 4 : 2), 0);
        for (String[] filter : FILTERS) {
            final String label = filter[0];
            final String key = filter[1];
            TextView chip = Ui.text(this, label, Mode.TV ? 13 : 12, Ui.MUTED, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, Mode.TV ? 18 : 14), Ui.dp(this, Mode.TV ? 8 : 6),
                    Ui.dp(this, Mode.TV ? 18 : 14), Ui.dp(this, Mode.TV ? 8 : 6));
            chip.setFocusable(true);
            chip.setFocusableInTouchMode(Mode.TV);
            chip.setClickable(true);
            chip.setTag(key);
            chip.setBackground(Glass.pill(this, key.equals(kind), false));
            chip.setOnClickListener(v -> selectKind(key));
            chip.setOnFocusChangeListener((v, has) -> paintChip(chip));
            LinearLayout.LayoutParams chipLp = Ui.lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = Ui.dp(this, Mode.TV ? 10 : 7);
            inner.addView(chip, chipLp);
            chips.add(chip);
        }
        scroll.addView(inner, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chipRow.addView(scroll, Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chipRow.setVisibility(View.VISIBLE);
        return chipRow;
    }

    private void paintChip(TextView chip) {
        boolean active = String.valueOf(chip.getTag()).equals(kind);
        boolean focused = chip.hasFocus();
        chip.setTextColor(focused || active ? Ui.ACCENT : Ui.alpha(Ui.MUTED, 0xE6));
        chip.setBackground(Glass.pill(this, active, focused));
    }

    private void selectKind(String next) {
        if (next.equals(kind)) return;
        kind = next;
        for (TextView chip : chips) {
            paintChip(chip);
        }
        loadLive(false);
    }

    private void focusActiveChip() {
        for (TextView chip : chips) {
            if (String.valueOf(chip.getTag()).equals(kind)) {
                chip.requestFocus();
                return;
            }
        }
    }

    private void reload(boolean force) {
        loadLive(force);
    }

    private void loadLive(boolean force) {
        loadLive(force, false);
    }

    private void loadLive(boolean force, boolean quiet) {
        if ("tv".equals(kind)) {
            loadChannels(force);
            return;
        }
        final int token = ++tokenSeq;
        final boolean wantFresh = force || SystemClock.elapsedRealtime()
                - freshAt.getOrDefault(kind, 0L) > LIVE_TTL_MS;
        loading = true;
        if (adapter.getItemCount() == 0) {
            setState("正在加载直播…", true);
        }
        if (!quiet) {
            setChip("刷新中");
        }
        io.execute(() -> {
            try {
                long started = SystemClock.elapsedRealtime();
                String firstRaw = NativeCore.home(force ? 0 : 86_400, !force, kind);
                Log.d("tyzb", "home " + kind + " force=" + force
                        + " first=" + (SystemClock.elapsedRealtime() - started) + "ms");
                Models.Home first = Models.parseHome(firstRaw);
                if (!first.cached) {
                    freshAt.put(kind, SystemClock.elapsedRealtime());
                }
                runOnUiThread(() -> {
                    if (token != tokenSeq) return;
                    applyLive(first.groups);
                    loadedOnce = true;
                });
                if (first.cached && wantFresh) {
                    long freshStarted = SystemClock.elapsedRealtime();
                    String freshRaw = NativeCore.home(0, true, kind);
                    Log.d("tyzb", "home " + kind + " fresh="
                            + (SystemClock.elapsedRealtime() - freshStarted) + "ms");
                    Models.Home fresh = Models.parseHome(freshRaw);
                    freshAt.put(kind, SystemClock.elapsedRealtime());
                    runOnUiThread(() -> {
                        if (token != tokenSeq) return;
                        applyLive(fresh.groups);
                    });
                }
                runOnUiThread(() -> {
                    if (token == tokenSeq) {
                        loading = false;
                        if (!quiet) {
                            setChip("已更新");
                        }
                        finishRefresh();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (token != tokenSeq) return;
                    loading = false;
                    finishRefresh();
                    if (liveData.isEmpty()) {
                        setState("加载失败：" + e.getMessage() + "\n点击重试", true);
                        if (!quiet) {
                            setChip("离线");
                        }
                    } else if (!quiet) {
                        setChip("更新失败");
                    }
                });
            }
        });
    }

    private void loadChannels(boolean force) {
        final int token = ++tokenSeq;
        final boolean needNetwork = force || channelCache == null
                || SystemClock.elapsedRealtime() - channelCacheAt > CHANNEL_TTL_MS;
        if (adapter.getItemCount() == 0) {
            setState("正在加载电视频道…", true);
        }
        setChip(needNetwork ? "刷新中" : "已更新");
        loading = needNetwork && adapter.getItemCount() == 0;
        iptvIo.execute(() -> {
            String text = channelCache;
            if (text == null) {
                text = Iptv.local(this);
                if (text != null) {
                    channelCache = text;
                }
            }
            final List<Models.MatchGroup> local = text == null
                    ? new ArrayList<>() : Models.parseM3u(text);
            if (!local.isEmpty()) {
                runOnUiThread(() -> {
                    if (token != tokenSeq) return;
                    loading = false;
                    applyChannels(local);
                    setChip(needNetwork ? "更新中" : "已更新");
                    if (!needNetwork) {
                        finishRefresh();
                    }
                });
            }
            if (!needNetwork) {
                if (local.isEmpty()) {
                    runOnUiThread(() -> {
                        if (token != tokenSeq) return;
                        loading = false;
                        setState("电视频道加载失败：内置列表不可用\n点击重试", true);
                        setChip("离线");
                    });
                }
                return;
            }
            if (channelFetching) {
                runOnUiThread(() -> {
                    if (token == tokenSeq && !local.isEmpty()) finishRefresh();
                });
                return;
            }
            channelFetching = true;
            try {
                String fresh = Iptv.fetch();
                List<Models.MatchGroup> channels = Models.parseM3u(fresh);
                if (channels.isEmpty()) {
                    throw new IllegalStateException("订阅列表为空");
                }
                Iptv.save(this, fresh);
                channelCache = fresh;
                channelCacheAt = SystemClock.elapsedRealtime();
                runOnUiThread(() -> {
                    if (token != tokenSeq) return;
                    applyChannels(channels);
                    loading = false;
                    setChip("已更新");
                    finishRefresh();
                });
            } catch (Exception e) {
                channelCacheAt = SystemClock.elapsedRealtime();
                runOnUiThread(() -> {
                    if (token != tokenSeq) return;
                    loading = false;
                    finishRefresh();
                    if (adapter.getItemCount() == 0) {
                        setState("电视频道加载失败：" + e.getMessage() + "\n点击重试", true);
                        setChip("离线");
                    } else {
                        setChip("更新失败");
                    }
                });
            } finally {
                channelFetching = false;
            }
        });
    }

    private void applyChannels(List<Models.MatchGroup> channels) {
        boolean wasEmpty = adapter.getItemCount() == 0;
        int keep = focusedPosition();
        useListLayout();
        adapter.setChannels(channels);
        channelList.clear();
        channelList.addAll(channels);
        afterApply(channels.isEmpty(), "暂无频道", wasEmpty, keep);
    }

    private void applyLive(List<Models.MatchGroup> groups) {
        boolean wasEmpty = adapter.getItemCount() == 0;
        int keep = focusedPosition();
        useGridLayout();
        liveData.clear();
        liveData.addAll(groups);
        adapter.setLive(liveData);
        afterApply(groups.isEmpty(), "暂无直播", wasEmpty, keep);
    }

    private void useGridLayout() {
        if (grid.getLayoutManager() instanceof GridLayoutManager) {
            return;
        }
        grid.setLayoutManager(new GridLayoutManager(this, Mode.columns(
                getResources().getConfiguration().screenWidthDp)));
    }

    private void useListLayout() {
        RecyclerView.LayoutManager lm = grid.getLayoutManager();
        if (lm instanceof LinearLayoutManager && !(lm instanceof GridLayoutManager)) {
            return;
        }
        grid.setLayoutManager(new LinearLayoutManager(this));
    }

    private void afterApply(boolean empty, String emptyText, boolean wasEmpty, int keep) {
        if (empty) {
            setState(emptyText, true);
            return;
        }
        setState("", false);
        if (!Mode.TV) {
            return;
        }
        final int target = keep >= 0 && keep < adapter.getItemCount() ? keep : 0;
        if (wasEmpty) {
            grid.post(() -> focusPos(0));
        } else if (keep >= 0) {
            grid.post(() -> focusPos(target));
        }
    }

    private int focusedPosition() {
        if (!Mode.TV) return -1;
        View focused = grid.getFocusedChild();
        if (focused == null) return -1;
        int pos = grid.getChildAdapterPosition(focused);
        return pos == RecyclerView.NO_POSITION ? -1 : pos;
    }

    private void focusPos(int position) {
        focusPos(position, 0);
    }

    private void focusPos(int position, int attempt) {
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(position);
        if (vh != null) {
            vh.itemView.requestFocus();
        } else if (attempt < 6) {
            grid.post(() -> focusPos(position, attempt + 1));
        }
    }

    private void focusFirstIfIdle() {
        if (!Mode.TV) return;
        if (grid.getChildCount() == 0) return;
        View focused = getCurrentFocus();
        if (focused == null || focused == grid) {
            focusPos(0);
        }
    }

    private void showCurrent() {
        adapter.setLive(liveData);
        if (liveData.isEmpty()) {
            setState("正在加载直播…", true);
        } else {
            setState("", false);
            if (Mode.TV) {
                grid.post(() -> focusPos(0));
            }
        }
    }

    private void setState(String message, boolean visible) {
        stateView.setText(message);
        stateView.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible && Mode.TV) {
            stateView.requestFocus();
        }
    }

    private void setChip(String text) {
        if (statusChip != null) {
            statusChip.setText(text);
        }
    }

    private void finishRefresh() {
        if (swipe == null || !swipe.isRefreshing()) return;
        long elapsed = SystemClock.elapsedRealtime() - refreshStartedAt;
        long remain = 550 - elapsed;
        if (remain <= 0) {
            swipe.setRefreshing(false);
            return;
        }
        final long started = refreshStartedAt;
        swipe.postDelayed(() -> {
            if (started == refreshStartedAt) {
                swipe.setRefreshing(false);
            }
        }, remain);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (!loading) reload(true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // On TV, UP from the first card row should land on the active filter chip
        // instead of whatever happens to be geometrically closest.
        if (Mode.TV
                && event.getAction() == KeyEvent.ACTION_DOWN
                && chipRow != null && chipRow.getVisibility() == View.VISIBLE) {
            View focused = getCurrentFocus();
            if (aboutChip != null && focused == aboutChip) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
                    focusActiveChip();
                    return true;
                }
                if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
                    return true;
                }
            }
            if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_UP) {
                return super.dispatchKeyEvent(event);
            }
            View card = grid.getFocusedChild();
            // Only ask RecyclerView for a position when the focused view really is
            // one of its children; otherwise RecyclerView throws ClassCastException.
            if (card != null && card == focused) {
                int pos = grid.getChildAdapterPosition(card);
                RecyclerView.LayoutManager lm = grid.getLayoutManager();
                int span = lm instanceof GridLayoutManager
                        ? ((GridLayoutManager) lm).getSpanCount() : 1;
                if (pos >= 0 && pos < span) {
                    focusActiveChip();
                    return true;
                }
            } else if (aboutChip != null && focused != null && chips.contains(focused)) {
                // A second UP from the filter row reaches the header's About action.
                aboutChip.requestFocus();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onOpenLive(Models.MatchGroup group) {
        final int token = ++detailSeq;
        if (group.channel) {
            JSONArray lines = new JSONArray();
            for (Models.Line line : group.lines) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("name", line.name);
                    o.put("url", line.url);
                    lines.put(o);
                } catch (Exception ignored) {
                }
            }
            setChip("已更新");
            if (lines.length() == 0) {
                toast("该频道暂无直播源");
                return;
            }
            JSONArray all = new JSONArray();
            int found = -1;
            for (Models.MatchGroup channel : channelList) {
                if (channel.lines.isEmpty()) continue;
                JSONArray items = new JSONArray();
                for (Models.Line line : channel.lines) {
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", line.name);
                        o.put("url", line.url);
                        items.put(o);
                    } catch (Exception ignored) {
                    }
                }
                if (items.length() == 0) continue;
                try {
                    JSONObject entry = new JSONObject();
                    entry.put("t", channel.title());
                    entry.put("l", items);
                    if (channel == group) found = all.length();
                    all.put(entry);
                } catch (Exception ignored) {
                }
            }
            startPlayer(group.title(), lines.toString(), 0,
                    found >= 0 ? all.toString() : null, found);
            return;
        }
        setChip("加载线路…");
        io.execute(() -> {
            JSONArray lines = new JSONArray();
            try {
                JSONObject env = new JSONObject(NativeCore.detail(group.matchId));
                if (env.optBoolean("ok")) {
                    JSONObject data = env.optJSONObject("data");
                    JSONArray arr = data == null ? null : data.optJSONArray("lines");
                    for (int i = 0; arr != null && i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        String url = item.optString("url");
                        if (url.isEmpty()) continue;
                        JSONObject o = new JSONObject();
                        o.put("name", item.optString("name", "线路" + (i + 1)));
                        o.put("url", url);
                        lines.put(o);
                    }
                }
            } catch (Exception ignored) {
            }
            final boolean detailFresh = lines.length() > 0;
            if (lines.length() == 0) {
                for (Models.Line line : group.lines) {
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", line.displayName());
                        o.put("url", line.url);
                        lines.put(o);
                    } catch (Exception ignored) {
                    }
                }
            }
            final String json = lines.toString();
            runOnUiThread(() -> {
                if (token != detailSeq) return;
                setChip(detailFresh ? "已更新" : "使用缓存线路");
                if (lines.length() == 0) {
                    toast("该场次还未开赛，暂无直播源");
                    return;
                }
                startPlayer(group.title(), json, group.matchId);
            });
        });
    }

    @Override
    public void onOpenRecording(Models.Recording recording) {
        toast("仅支持瓜子直播");
    }

    private void startPlayer(String title, String linesJson, long matchId) {
        startPlayer(title, linesJson, matchId, null, -1);
    }

    private void startPlayer(String title, String linesJson, long matchId,
                             String channelsJson, int channelIndex) {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_TITLE, title);
        intent.putExtra(PlayerActivity.EXTRA_LINES, linesJson);
        intent.putExtra(PlayerActivity.EXTRA_MATCH_ID, matchId);
        if (channelsJson != null) {
            intent.putExtra(PlayerActivity.EXTRA_CHANNELS, channelsJson);
            intent.putExtra(PlayerActivity.EXTRA_CHANNEL_INDEX, channelIndex);
        }
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        iptvIo.shutdownNow();
    }
}
