package de.h4y.hoerwaechter;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 2HARD4YOU-Look: dunkel, Neon-Cyan/Magenta, HUD-Rahmen. */
public final class Ui {
    private Ui() {}

    public static final int BG = Color.parseColor("#07070D");
    public static final int CARD = Color.parseColor("#10101C");
    public static final int CYAN = Color.parseColor("#00F0FF");
    public static final int MAGENTA = Color.parseColor("#FF2BD6");
    public static final int TEXT = Color.parseColor("#E8E8F2");
    public static final int DIM = Color.parseColor("#8A8AA3");
    public static final int OK = Color.parseColor("#39FF88");
    public static final int BAD = Color.parseColor("#FF3B5C");
    public static final int WARN = Color.parseColor("#FFC23B");

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    public static TextView mono(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color, true);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setLetterSpacing(0.06f);
        return t;
    }

    public static GradientDrawable frame(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static LinearLayout card(Context c, int accent) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        l.setBackground(frame(c, CARD, (accent & 0x00FFFFFF) | 0x88000000, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(c, 12));
        l.setLayoutParams(lp);
        return l;
    }

    public static TextView button(Context c, String label, int color, View.OnClickListener on) {
        TextView b = mono(c, label, 13, color);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 12), pv = dp(c, 10);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(frame(c, (color & 0x00FFFFFF) | 0x18000000, color, 4));
        b.setOnClickListener(on);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 6), dp(c, 8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** Zeile, die umbricht – einfache Reihung von Buttons. */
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

    public static TextView chip(Context c, String label, boolean on) {
        TextView t = mono(c, (on ? "● " : "○ ") + label, 11, on ? OK : DIM);
        int p = dp(c, 6);
        t.setPadding(p, dp(c, 3), p, dp(c, 3));
        t.setBackground(frame(c, on ? 0x1839FF88 : 0x108A8AA3, on ? OK : 0x558A8AA3, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 6), dp(c, 6), 0);
        t.setLayoutParams(lp);
        return t;
    }
}
