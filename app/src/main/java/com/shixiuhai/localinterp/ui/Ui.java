package com.shixiuhai.localinterp.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Programmatic UI kit: adaptive light/dark palette, rounded surfaces, icons and ripples. */
public final class Ui {

    public static int BG;
    public static int SURFACE;
    public static int SURFACE_2;
    public static int TEXT;
    public static int MUTED;
    public static int ACCENT;
    public static int ACCENT_SOFT;
    public static int ON_ACCENT;
    public static int DANGER;
    public static int DANGER_SOFT;
    public static int BORDER;
    public static boolean DARK;

    private Ui() {
    }

    /** Resolve the palette from the system night-mode setting. Call before building views. */
    public static void init(Context c) {
        Configuration cfg = c.getResources().getConfiguration();
        DARK = (cfg.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (DARK) {
            BG = 0xFF0B0F14;
            SURFACE = 0xFF141A22;
            SURFACE_2 = 0xFF1E2733;
            TEXT = 0xFFF2F5F8;
            MUTED = 0xFF8B98A9;
            ACCENT = 0xFF2DD4BF;
            ACCENT_SOFT = 0xFF0E3B38;
            ON_ACCENT = 0xFF042F2C;
            DANGER = 0xFFF87171;
            DANGER_SOFT = 0xFF3A1717;
            BORDER = 0xFF243041;
        } else {
            BG = 0xFFF4F6F8;
            SURFACE = 0xFFFFFFFF;
            SURFACE_2 = 0xFFEEF1F5;
            TEXT = 0xFF101828;
            MUTED = 0xFF667085;
            ACCENT = 0xFF0F766E;
            ACCENT_SOFT = 0xFFE0F2F0;
            ON_ACCENT = 0xFFFFFFFF;
            DANGER = 0xFFD92D20;
            DANGER_SOFT = 0xFFFEE4E2;
            BORDER = 0xFFE4E7EC;
        }
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable d = round(c, fill, radiusDp);
        d.setStroke(Math.max(1, dp(c, 0.8f)), stroke);
        return d;
    }

    public static GradientDrawable ringStroke(Context c, int fill, int stroke, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(c, strokeDp)), stroke);
        return d;
    }

    public static GradientDrawable roundTop(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        float r = dp(c, radiusDp);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return d;
    }

    public static Drawable ripple(Context c, Drawable content, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
    }

    public static int rippleColor() {
        return DARK ? 0x33FFFFFF : 0x1F000000;
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(dp(c, 2), 1.0f);
        if (bold) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    public static ImageView iconView(Context c, int resId, int color, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(resId);
        iv.setColorFilter(color);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setLayoutParams(new FrameLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp), Gravity.CENTER));
        return iv;
    }

    /** Circular (or rounded) icon button with ripple, touch target sizeDp. */
    public static FrameLayout iconButton(Context c, int resId, int tint, int bgColor,
                                         int sizeDp, int iconDp, boolean stroke) {
        FrameLayout box = new FrameLayout(c);
        Drawable shape = stroke ? roundStroke(c, bgColor, BORDER, 999) : round(c, bgColor, 999);
        box.setBackground(ripple(c, shape, rippleColor()));
        box.addView(iconView(c, resId, tint, iconDp));
        box.setClickable(true);
        box.setFocusable(true);
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return box;
    }

    public static TextView button(Context c, String label, boolean primary) {
        TextView v = text(c, label, 15, primary ? ON_ACCENT : TEXT, true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 18), dp(c, 12), dp(c, 18), dp(c, 12));
        Drawable shape = primary ? round(c, ACCENT, 16) : roundStroke(c, SURFACE_2, BORDER, 16);
        v.setBackground(ripple(c, shape, rippleColor()));
        v.setClickable(true);
        v.setFocusable(true);
        return v;
    }

    public static TextView chip(Context c, String label, boolean selected) {
        TextView v = text(c, label, 13, selected ? (DARK ? ACCENT : ON_ACCENT) : MUTED, selected);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        Drawable shape = selected
                ? (DARK ? round(c, ACCENT_SOFT, 999) : round(c, ACCENT, 999))
                : (DARK ? round(c, SURFACE_2, 999) : round(c, SURFACE_2, 999));
        v.setBackground(ripple(c, shape, rippleColor()));
        v.setClickable(true);
        v.setFocusable(true);
        return v;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        l.setBackground(roundStroke(c, SURFACE, BORDER, 22));
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, int l, int t, int r, int b) {
        p.setMargins(l, t, r, b);
        return p;
    }

    public static View spacer(Context c, int hDp) {
        View v = new View(c);
        v.setLayoutParams(lp(LinearLayout.LayoutParams.MATCH_PARENT, dp(c, hDp)));
        return v;
    }

    public static View hSpacer(Context c, float weight) {
        View v = new View(c);
        v.setLayoutParams(lp(0, 1, weight));
        return v;
    }
}
