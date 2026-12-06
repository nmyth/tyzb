package com.tyzb.player;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final int BG = 0xFF0B0E14;
    static final int CARD = 0xFF151A24;
    static final int CARD_FOCUS = 0xFF1B2433;
    static final int ACCENT = 0xFF22D3EE;
    static final int TEXT = 0xFFF8FAFC;
    static final int MUTED = 0xFF94A3B8;
    static final int LIVE = 0xFFF43F5E;
    static final int STROKE = 0xFF2A3446;

    private Ui() {}

    static int dp(Context c, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable rounded(int color, int radiusPx, int strokeColor, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0) {
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    static GradientDrawable cardBg(Context c, boolean focused) {
        return rounded(focused ? CARD_FOCUS : CARD, dp(c, 14),
                focused ? ACCENT : STROKE, dp(c, focused ? 2.5f : 1f));
    }

    static GradientDrawable pill(Context c, boolean focused) {
        return rounded(focused ? 0xFF17202E : 0x00000000, dp(c, 12),
                focused ? ACCENT : STROKE, dp(c, focused ? 2f : 1f));
    }

    static TextView text(Context c, String value, float sp, int color, boolean bold) {
        TextView tv = new TextView(c);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) {
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        tv.setIncludeFontPadding(false);
        return tv;
    }

    static LinearLayout column(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    static LinearLayout row(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }

    static View flexible(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }
}
