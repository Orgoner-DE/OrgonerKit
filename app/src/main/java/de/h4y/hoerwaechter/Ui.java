package de.h4y.hoerwaechter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Ruhiges, modernes Design: dunkles Grau, ein Akzent-Blau, Statusfarben nur wo sie etwas bedeuten. */
public final class Ui {
    private Ui() {}

    public static final int BG = Color.parseColor("#0F1115");
    public static final int CARD = Color.parseColor("#181B21");
    public static final int LINE = Color.parseColor("#262A33");
    public static final int ACCENT = Color.parseColor("#4F8CFF");
    // Alte Namen bleiben für bestehenden Code – jetzt dezent statt Neon
    public static final int CYAN = ACCENT;
    public static final int MAGENTA = Color.parseColor("#8A94A8");
    public static final int TEXT = Color.parseColor("#F1F3F7");
    public static final int DIM = Color.parseColor("#8E96A6");
    public static final int OK = Color.parseColor("#22C55E");
    public static final int BAD = Color.parseColor("#EF4444");
    public static final int WARN = Color.parseColor("#F59E0B");

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    public static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(MEDIUM);
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    /** Überschriften (früher Monospace) – jetzt klare Sans-Schrift. */
    public static TextView mono(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color, true);
        t.setLetterSpacing(0.01f);
        return t;
    }

    public static GradientDrawable frame(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, Math.max(radiusDp, 10)));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static LinearLayout card(Context c, int accent) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 18);
        l.setPadding(p, p, p, p);
        l.setBackground(frame(c, CARD, LINE, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(c, 12));
        l.setLayoutParams(lp);
        return l;
    }

    /** Sanfter Button: getönte Fläche, Ripple beim Antippen. */
    public static TextView button(Context c, String label, int color, View.OnClickListener on) {
        TextView b = text(c, label, 14, color, true);
        b.setAllCaps(false);
        if (label.equals(label.toUpperCase()) && label.length() > 3) { b.setTextSize(13); b.setLetterSpacing(0.04f); }
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 16), pv = dp(c, 12);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(color, 0x40)), frame(c, alpha(color, 0x1F), 0, 12), null));
        b.setOnClickListener(on);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 8), dp(c, 8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** Hauptaktion: gefüllt in Akzentfarbe. */
    public static TextView primary(Context c, String label, View.OnClickListener on) {
        TextView b = text(c, label, 15, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 18), pv = dp(c, 14);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), frame(c, ACCENT, 0, 14), null));
        b.setOnClickListener(on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(c, 14), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    public static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    public static View gap(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dp)));
        return v;
    }

    /** Kleine Status-Pille. */
    public static TextView chip(Context c, String label, boolean on) {
        return pill(c, label, on ? OK : DIM);
    }

    public static TextView pill(Context c, String label, int color) {
        TextView t = text(c, label, 12, color, true);
        int p = dp(c, 10);
        t.setPadding(p, dp(c, 4), p, dp(c, 4));
        t.setBackground(frame(c, alpha(color, 0x22), 0, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 6), dp(c, 6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** Farbiger Punkt. */
    public static View dot(Context c, int color, int sizeDp) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMargins(0, 0, dp(c, 12), 0);
        v.setLayoutParams(lp);
        return v;
    }
}
