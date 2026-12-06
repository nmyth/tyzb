package com.tyzb.player;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

/**
 * "Liquid glass" surface toolkit: a soft aurora backdrop plus translucent,
 * hairline-rimmed panels. Everything is cheap to draw (no live blur), which
 * matters on low-end projector boxes.
 */
final class Glass {
    private Glass() {}

    static final int INK = 0xFF070A12;
    static final int ACCENT = 0xFF22D3EE;
    static final int RIM = 0x33FFFFFF;
    static final int RIM_FOCUS = 0xE622D3EE;

    /** Low-res aurora painted once, then upscaled with bilinear filtering. */
    static Drawable backdrop(Context context, int widthPx, int heightPx) {
        int w = Math.max(48, Math.min(220, widthPx / 8));
        int h = Math.max(48, Math.min(220, heightPx / 8));
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(INK);

        blob(canvas, w * 0.12f, h * 0.10f, Math.max(w, h) * 0.62f, 0x4A22D3EE);
        blob(canvas, w * 0.92f, h * 0.22f, Math.max(w, h) * 0.66f, 0x3D8B5CF6);
        blob(canvas, w * 0.70f, h * 0.96f, Math.max(w, h) * 0.72f, 0x33F43F5E);
        blob(canvas, w * 0.02f, h * 0.88f, Math.max(w, h) * 0.58f, 0x2910B981);
        blob(canvas, w * 0.44f, h * 0.46f, Math.max(w, h) * 0.50f, 0x24FFFFFF);

        BitmapDrawable drawable = new BitmapDrawable(context.getResources(), bitmap);
        drawable.setFilterBitmap(true);
        return drawable;
    }

    private static void blob(Canvas canvas, float cx, float cy, float radius, int color) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(cx, cy, radius,
                color, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, radius, paint);
    }

    /** Frosted panel: a diagonal sheen, translucent body and a 1px rim. */
    static GradientDrawable panel(Context context, float radiusDp, boolean focused) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                focused
                        ? new int[]{0x3D22D3EE, 0x1A22D3EE, 0x0F0EA5A8}
                        : new int[]{0x24FFFFFF, 0x12FFFFFF, 0x0AFFFFFF});
        d.setCornerRadius(Ui.dp(context, radiusDp));
        d.setStroke(Ui.dp(context, focused ? 2f : 1f),
                focused ? RIM_FOCUS : RIM);
        return d;
    }

    /** Glass pill for tabs / small chips. */
    static GradientDrawable pill(Context context, boolean active, boolean focused) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                active
                        ? new int[]{0x3B22D3EE, 0x1410B981}
                        : new int[]{0x1FFFFFFF, 0x0DFFFFFF});
        d.setCornerRadius(Ui.dp(context, 999));
        d.setStroke(Ui.dp(context, focused ? 2f : 1f),
                focused ? RIM_FOCUS : (active ? 0x8822D3EE : RIM));
        return d;
    }

    /** Thin glass bar used behind player chrome. */
    static GradientDrawable chrome(Context context, float radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xD90B0E14, 0xB30B0E14});
        d.setCornerRadius(Ui.dp(context, radiusDp));
        d.setStroke(Ui.dp(context, 1f), 0x26FFFFFF);
        return d;
    }

    /** Soft accent glow drawn under a focused card. */
    static GradientDrawable glow(Context context) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0x5522D3EE, 0x00000000});
        d.setCornerRadius(Ui.dp(context, 26));
        return d;
    }

    static LinearGradient specular(int widthPx, int heightPx) {
        return new LinearGradient(0, 0, 0, heightPx,
                0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    }
}
