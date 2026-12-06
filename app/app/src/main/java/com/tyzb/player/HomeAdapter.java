package com.tyzb.player;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class HomeAdapter extends RecyclerView.Adapter<HomeAdapter.VH> {
    static final int MODE_LIVE = 0;
    static final int MODE_RECORDINGS = 1;
    static final int MODE_CHANNELS = 2;

    private static final int TYPE_CARD = 0;
    private static final int TYPE_HEADER = 1;
    private static final int TYPE_CHANNEL = 2;

    interface Listener {
        void onOpenLive(Models.MatchGroup group);

        void onOpenRecording(Models.Recording recording);
    }

    private final Context context;
    private final Listener listener;
    private final List<Object> items = new ArrayList<>();
    private final Map<String, List<Models.MatchGroup>> channelGroups = new LinkedHashMap<>();
    private final Set<String> collapsed = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private int mode = MODE_LIVE;
    private boolean treeInitialized = false;

    static final class Row {
        final int type;
        final String group;
        final int count;
        final Models.MatchGroup channel;

        Row(int type, String group, int count, Models.MatchGroup channel) {
            this.type = type;
            this.group = group;
            this.count = count;
            this.channel = channel;
        }
    }

    HomeAdapter(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    void setLive(List<Models.MatchGroup> groups) {
        mode = MODE_LIVE;
        items.clear();
        items.addAll(groups);
        notifyDataSetChanged();
    }

    void setRecordings(List<Models.Recording> recordings) {
        mode = MODE_RECORDINGS;
        items.clear();
        items.addAll(recordings);
        notifyDataSetChanged();
    }

    void setChannels(List<Models.MatchGroup> channels) {
        mode = MODE_CHANNELS;
        channelGroups.clear();
        for (Models.MatchGroup channel : channels) {
            List<Models.MatchGroup> group = channelGroups.get(channel.league);
            if (group == null) {
                group = new ArrayList<>();
                channelGroups.put(channel.league, group);
            }
            group.add(channel);
        }
        if (!treeInitialized) {
            collapsed.addAll(channelGroups.keySet());
            treeInitialized = true;
        }
        rebuildRows();
        notifyDataSetChanged();
    }

    boolean isChannels() {
        return mode == MODE_CHANNELS;
    }

    private void rebuildRows() {
        rows.clear();
        for (Map.Entry<String, List<Models.MatchGroup>> entry : channelGroups.entrySet()) {
            rows.add(new Row(TYPE_HEADER, entry.getKey(), entry.getValue().size(), null));
            if (!collapsed.contains(entry.getKey())) {
                for (Models.MatchGroup channel : entry.getValue()) {
                    rows.add(new Row(TYPE_CHANNEL, entry.getKey(), 0, channel));
                }
            }
        }
    }

    Models.MatchGroup liveAt(int position) {
        Object o = items.get(position);
        return o instanceof Models.MatchGroup ? (Models.MatchGroup) o : null;
    }

    Models.Recording recordingAt(int position) {
        Object o = items.get(position);
        return o instanceof Models.Recording ? (Models.Recording) o : null;
    }

    @Override
    public int getItemCount() {
        return mode == MODE_CHANNELS ? rows.size() : items.size();
    }

    @Override
    public int getItemViewType(int position) {
        if (mode != MODE_CHANNELS) {
            return TYPE_CARD;
        }
        return rows.get(position).type;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_HEADER) {
            return buildGroupHeader();
        }
        if (viewType == TYPE_CHANNEL) {
            return buildChannelRow();
        }
        return buildCard();
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        if (mode == MODE_CHANNELS) {
            Row row = rows.get(position);
            if (row.type == TYPE_HEADER) {
                bindGroupHeader(holder, row);
            } else {
                bindChannelRow(holder, row.channel);
            }
        } else if (mode == MODE_LIVE) {
            Models.MatchGroup g = liveAt(position);
            if (g != null) bindLive(holder, g);
        } else {
            Models.Recording r = recordingAt(position);
            if (r != null) bindRecording(holder, r);
        }
    }

    private VH buildCard() {
        int height = Ui.dp(context, Mode.cardHeightDp());
        FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height));
        root.setFocusable(true);
        // TV boxes and projectors can report a touchscreen; keep focus working there.
        root.setFocusableInTouchMode(Mode.TV);
        root.setBackground(Glass.panel(context, Mode.cardRadiusDp(), false));
        root.setClipToOutline(true);
        root.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);

        LinearLayout col = Ui.column(context);
        col.setPadding(Ui.dp(context, Mode.cardPadXDp()), Ui.dp(context, Mode.cardPadYDp()),
                Ui.dp(context, Mode.cardPadXDp()), Ui.dp(context, Mode.cardPadYDp()));
        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = Ui.row(context);
        TextView league = Ui.text(context, "", Mode.leagueSp(), Ui.ACCENT, true);
        TextView status = Ui.text(context, "", Mode.leagueSp() - 1, Ui.MUTED, true);
        status.setGravity(Gravity.END);
        top.addView(league, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(status);
        col.addView(top);

        TextView teams = Ui.text(context, "", Mode.teamsSp(), Ui.TEXT, true);
        teams.setMaxLines(2);
        teams.setEllipsize(android.text.TextUtils.TruncateAt.END);
        teams.setLineSpacing(Ui.dp(context, 2), 1f);
        LinearLayout.LayoutParams teamsLp = Ui.lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        teamsLp.topMargin = Ui.dp(context, 8);
        col.addView(teams, teamsLp);

        LinearLayout bottom = Ui.row(context);
        TextView score = Ui.text(context, "", Mode.scoreSp(), Ui.TEXT, true);
        TextView meta = Ui.text(context, "", Mode.metaSp(), Ui.MUTED, false);
        meta.setGravity(Gravity.END);
        bottom.addView(score, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bottom.addView(meta);
        col.addView(bottom);

        VH holder = new VH(root);
        holder.league = league;
        holder.status = status;
        holder.teams = teams;
        holder.score = score;
        holder.meta = meta;
        holder.card = col;
        holder.normalBg = Glass.panel(context, Mode.cardRadiusDp(), false);
        holder.focusBg = Glass.panel(context, Mode.cardRadiusDp(), true);

        root.setOnFocusChangeListener((v, hasFocus) -> {
            v.setBackground(hasFocus ? holder.focusBg : holder.normalBg);
            float scale = hasFocus ? (Mode.TV ? 1.045f : 1.02f) : 1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(130).start();
            v.setElevation(hasFocus ? Ui.dp(context, 14) : 0);
        });
        root.setOnClickListener(v -> open(holder));
        root.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                open(holder);
                return true;
            }
            return false;
        });
        return holder;
    }

    private VH buildGroupHeader() {
        int height = Ui.dp(context, Mode.TV ? 54 : 46);
        FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height));
        root.setFocusable(true);
        root.setFocusableInTouchMode(Mode.TV);
        root.setBackground(Glass.panel(context, 14, false));
        root.setClipToOutline(true);
        root.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);

        LinearLayout line = Ui.row(context);
        line.setPadding(Ui.dp(context, Mode.TV ? 16 : 12), 0,
                Ui.dp(context, Mode.TV ? 18 : 12), 0);
        TextView arrow = Ui.text(context, "▸", Mode.TV ? 15 : 13, Ui.ACCENT, true);
        TextView name = Ui.text(context, "", Mode.TV ? 16 : 14, Ui.TEXT, true);
        TextView count = Ui.text(context, "", Mode.TV ? 12 : 11, Ui.MUTED, false);
        count.setGravity(Gravity.END);
        line.addView(arrow, Ui.lp(Ui.dp(context, Mode.TV ? 24 : 20),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(name, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(count);
        root.addView(line, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        VH holder = new VH(root);
        holder.treeArrow = arrow;
        holder.treeName = name;
        holder.treeMeta = count;
        holder.treeRow = true;
        holder.normalBg = Glass.panel(context, 14, false);
        holder.focusBg = Glass.panel(context, 14, true);
        root.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? holder.focusBg : holder.normalBg);
            name.setTextColor(has ? Ui.ACCENT : Ui.TEXT);
        });
        root.setOnClickListener(v -> {
            int pos = holder.getAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                toggleGroup(pos);
            }
        });
        root.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                int pos = holder.getAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    toggleGroup(pos);
                }
                return true;
            }
            return false;
        });
        return holder;
    }

    private VH buildChannelRow() {
        int height = Ui.dp(context, Mode.TV ? 50 : 44);
        FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height));
        root.setFocusable(true);
        root.setFocusableInTouchMode(Mode.TV);
        root.setBackground(null);

        LinearLayout line = Ui.row(context);
        line.setPadding(Ui.dp(context, Mode.TV ? 44 : 32), 0,
                Ui.dp(context, Mode.TV ? 20 : 14), 0);
        TextView name = Ui.text(context, "", Mode.TV ? 15 : 13, Ui.TEXT, false);
        TextView live = Ui.text(context, "直播", Mode.TV ? 11 : 10, Ui.LIVE, true);
        live.setGravity(Gravity.END);
        line.addView(name, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(live);
        root.addView(line, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        VH holder = new VH(root);
        holder.treeName = name;
        holder.treeMeta = live;
        holder.treeRow = true;
        root.setOnFocusChangeListener((v, has) -> {
            v.setBackground(has ? Glass.pill(context, false, true) : null);
            name.setTextColor(has ? Ui.ACCENT : Ui.TEXT);
        });
        root.setOnClickListener(v -> open(holder));
        root.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                    || keyCode == KeyEvent.KEYCODE_ENTER
                    || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                open(holder);
                return true;
            }
            return false;
        });
        return holder;
    }

    private void bindGroupHeader(VH h, Row row) {
        boolean open = !collapsed.contains(row.group);
        h.treeArrow.setText(open ? "▾" : "▸");
        h.treeName.setText(row.group);
        h.treeMeta.setText(row.count + " 个频道");
        h.treeName.setTextColor(h.itemView.hasFocus() ? Ui.ACCENT : Ui.TEXT);
        h.itemView.setBackground(h.itemView.hasFocus() ? h.focusBg : h.normalBg);
    }

    private void bindChannelRow(VH h, Models.MatchGroup channel) {
        if (channel == null) return;
        h.treeName.setText(channel.home);
        h.treeName.setTextColor(h.itemView.hasFocus() ? Ui.ACCENT : Ui.TEXT);
        h.treeMeta.setText("直播");
    }

    private void toggleGroup(int position) {
        Row row = rows.get(position);
        if (row.type != TYPE_HEADER) return;
        List<Models.MatchGroup> group = channelGroups.get(row.group);
        if (group == null || group.isEmpty()) return;
        if (collapsed.remove(row.group)) {
            int start = position + 1;
            List<Row> added = new ArrayList<>(group.size());
            for (Models.MatchGroup channel : group) {
                added.add(new Row(TYPE_CHANNEL, row.group, 0, channel));
            }
            rows.addAll(start, added);
            notifyItemRangeInserted(start, added.size());
        } else {
            collapsed.add(row.group);
            rows.subList(position + 1, position + 1 + group.size()).clear();
            notifyItemRangeRemoved(position + 1, group.size());
        }
        notifyItemChanged(position);
    }

    private void open(VH holder) {
        int pos = holder.getAdapterPosition();
        if (pos == RecyclerView.NO_POSITION) return;
        if (mode == MODE_CHANNELS) {
            Row row = rows.get(pos);
            if (row.type == TYPE_HEADER) {
                toggleGroup(pos);
            } else if (row.channel != null) {
                listener.onOpenLive(row.channel);
            }
        } else if (mode == MODE_LIVE) {
            Models.MatchGroup g = liveAt(pos);
            if (g != null) listener.onOpenLive(g);
        } else {
            Models.Recording r = recordingAt(pos);
            if (r != null) listener.onOpenRecording(r);
        }
    }

    private void bindLive(VH h, Models.MatchGroup g) {
        h.league.setText(g.league);
        h.teams.setTextColor(Ui.TEXT);
        if (g.channel) {
            h.status.setText("直播");
            h.status.setTextColor(Ui.LIVE);
            h.teams.setText(g.home);
            h.score.setText("");
            h.meta.setText("");
            return;
        }
        if (g.isLive()) {
            h.status.setText(g.period == null || g.period.isEmpty() ? "进行中" : g.period);
            h.status.setTextColor(Ui.LIVE);
            h.score.setTextColor(Ui.ACCENT);
        } else if ("upcoming".equals(g.status)) {
            h.status.setText("未开赛");
            h.status.setTextColor(Ui.MUTED);
            h.score.setTextColor(Ui.MUTED);
        } else {
            h.status.setText("已结束");
            h.status.setTextColor(Ui.MUTED);
            h.score.setTextColor(Ui.TEXT);
        }
        h.teams.setText(g.home + "  vs  " + g.away);
        if ("upcoming".equals(g.status)) {
            h.score.setText(g.startText == null || g.startText.isEmpty() ? "VS" : g.startText);
        } else {
            h.score.setText(g.homeScore + " : " + g.awayScore);
        }
        h.meta.setText(g.isLive() ? liveMeta(g) : "");
    }

    /** Elapsed wall-clock time since kick-off, refreshed by the activity ticker. */
    static String liveMeta(Models.MatchGroup g) {
        if (g.startEpoch <= 0) {
            return "";
        }
        long minutes = System.currentTimeMillis() / 1000L - g.startEpoch;
        minutes = Math.max(0L, minutes / 60L);
        if (minutes < 60) {
            return "开赛 " + minutes + " 分钟";
        }
        return "开赛 " + (minutes / 60) + " 小时 " + (minutes % 60) + " 分";
    }

    /** Updates only the elapsed line in already-bound live cards; no rebind, no focus loss. */
    void tickElapsed(RecyclerView rv) {
        if (mode != MODE_LIVE) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            Models.MatchGroup g = liveAt(i);
            if (g == null || !g.isLive()) {
                continue;
            }
            RecyclerView.ViewHolder holder = rv.findViewHolderForAdapterPosition(i);
            if (holder instanceof VH) {
                ((VH) holder).meta.setText(liveMeta(g));
            }
        }
    }

    private void bindRecording(VH h, Models.Recording r) {
        h.league.setText(r.league);
        h.status.setText("已结束");
        h.status.setTextColor(Ui.MUTED);
        h.teams.setText(r.home + "  vs  " + r.away);
        h.score.setTextColor(Ui.TEXT);
        h.score.setText(r.homeScore + " : " + r.awayScore);
        String when = r.startTime == null ? "" : r.startTime;
        h.meta.setText(r.count + " 个回放" + (when.isEmpty() ? "" : " · " + when));
    }

    static final class VH extends RecyclerView.ViewHolder {
        LinearLayout card;
        TextView league;
        TextView status;
        TextView teams;
        TextView score;
        TextView meta;
        TextView treeArrow;
        TextView treeName;
        TextView treeMeta;
        boolean treeRow;
        android.graphics.drawable.GradientDrawable normalBg;
        android.graphics.drawable.GradientDrawable focusBg;

        VH(FrameLayout itemView) {
            super(itemView);
        }
    }

    static final class Spacing extends RecyclerView.ItemDecoration {
        private final int gap;

        Spacing(int gapPx) {
            this.gap = gapPx;
        }

        @Override
        public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view,
                                   @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            boolean tree = false;
            RecyclerView.Adapter<?> adapter = parent.getAdapter();
            if (adapter instanceof HomeAdapter) {
                tree = ((HomeAdapter) adapter).isChannels();
            }
            if (tree) {
                int vertical = Math.max(1, gap / 8);
                outRect.left = gap / 4;
                outRect.right = gap / 4;
                outRect.top = vertical;
                outRect.bottom = vertical;
            } else {
                outRect.left = gap / 2;
                outRect.right = gap / 2;
                outRect.top = gap / 2;
                outRect.bottom = gap / 2;
            }
        }
    }
}
