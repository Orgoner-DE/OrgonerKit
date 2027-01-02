package de.h4y.hoerwaechter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Liquid-Glass-Design (ab 1.8): weicher Farbverlauf als Hintergrund, Milchglas-Karten mit hellem Rand.
 * Hell (Vorschlag 2A) oder Dunkel (2B) – automatisch nach Handy-Einstellung.
 */
public final class Ui {
    private Ui() {}

    public static boolean DARK;
    /** Schriftfaktor: 1.0 normal, 1.15 „Große Schrift“ (zusätzlich zur System-Schriftgröße). */
    public static float SCALE = 1f;
    private static boolean ANIM = true;
    public static int BG, CARD, LINE, ACCENT, CYAN, MAGENTA, TEXT, DIM, OK, BAD, WARN, ON_PRIMARY, PRIMARY_BG;

    static { apply(true); }

    /** Einmal pro Activity-Start aufrufen. */
    public static void init(Context c) {
        int m = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        apply(m == Configuration.UI_MODE_NIGHT_YES);
        SCALE = Prefs.bigText(c) ? 1.15f : 1f;
        ANIM = animationsAllowed(c);
    }

    private static void apply(boolean dark) {
        DARK = dark;
        TEXT = Color.WHITE;
        if (dark) {
            BG = Color.parseColor("#070A14");
            CARD = 0x14FFFFFF;
            LINE = 0x2EFFFFFF;
            DIM = 0xB3FFFFFF;
            OK = Color.parseColor("#34D399");
            ACCENT = Color.parseColor("#8FB4FF");
            PRIMARY_BG = 0x29FFFFFF;
            ON_PRIMARY = Color.WHITE;
        } else {
            BG = Color.parseColor("#5B7CFA");
            CARD = 0x38FFFFFF;
            LINE = 0x73FFFFFF;
            DIM = 0xE6FFFFFF;
            OK = Color.parseColor("#C6FFE1");
            ACCENT = Color.WHITE;
            PRIMARY_BG = 0xEBFFFFFF;
            ON_PRIMARY = Color.parseColor("#3347C9");
        }
        CYAN = ACCENT;
        MAGENTA = DIM;
        BAD = Color.parseColor(dark ? "#FF8A8A" : "#FFD6D6");
        WARN = Color.parseColor(dark ? "#FCD34D" : "#FFEBAD");
    }

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    public static int alpha(int color, int a) { return (color & 0x00FFFFFF) | (a << 24); }

    /** Farbverlauf hinter allem – hell: Blau/Violett/Grün, dunkel: Nacht mit Blau/Violett/Türkis. */
    public static Drawable background() {
        final boolean dark = DARK;
        final int base = BG;
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas cv) {
                Rect b = getBounds();
                float w = b.width(), h = b.height(), r = Math.max(w, h) * 0.55f;
                cv.drawColor(base);
                int[][] blobs = dark
                        ? new int[][]{{80, 8, 0xFF2C6BFF}, {10, 58, 0xFF7B2CFF}, {92, 92, 0xFF00B3A4}}
                        : new int[][]{{20, 14, 0xFF7FD1FF}, {86, 40, 0xFFB794FF}, {30, 86, 0xFF6EE7B7}};
                for (int[] bl : blobs) {
                    float x = w * bl[0] / 100f, y = h * bl[1] / 100f;
                    p.setShader(new RadialGradient(x, y, r, bl[2], bl[2] & 0x00FFFFFF, Shader.TileMode.CLAMP));
                    cv.drawCircle(x, y, r, p);
                }
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp * SCALE);
        t.setTextColor(color);
        if (bold) t.setTypeface(sp >= 20 ? BOLD : MEDIUM);
        t.setLineSpacing(0, 1.25f);
        // Weich, aber scharf: feiner Schatten hebt weiße Schrift vom hellen Verlauf ab
        if (!DARK) t.setShadowLayer(dp(c, 2), 0, dp(c, 0.5f), 0x33203070);
        t.setIncludeFontPadding(true);
        return t;
    }

    public static TextView mono(Context c, CharSequence s, float sp, int color) { return text(c, s, sp, color, true); }

    // ---- Animationen: sanft, kurz, und aus bei Energiesparen oder wenn Android-Animationen aus sind ----

    public static boolean animationsAllowed(Context c) {
        try {
            if (!Prefs.anim(c)) return false;
            float scale = android.provider.Settings.Global.getFloat(c.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
            return scale > 0f && (pm == null || !pm.isPowerSaveMode());
        } catch (Exception e) { return true; }
    }

    /** Leichtes Eindrücken beim Antippen. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    public static void press(View v) {
        v.setOnTouchListener((x, e) -> {
            if (!ANIM) return false;
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) x.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) x.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            return false;
        });
    }

    /** Karten nacheinander sanft einblenden (nur beim Seitenwechsel). */
    public static void reveal(android.view.ViewGroup g) {
        if (!ANIM) return;
        float dy = g.getResources().getDisplayMetrics().density * 14;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dy);
            v.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(i, 6) * 45L).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    /** Ruhiges Pulsieren (z. B. während neu verbunden wird). Rückgabe zum Stoppen. */
    public static android.animation.ObjectAnimator pulse(View v) {
        if (!ANIM) return null;
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, "alpha", 1f, 0.55f);
        a.setDuration(900);
        a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.start();
        return a;
    }

    public static GradientDrawable glass(Context c, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dp(c, 1), LINE);
        return g;
    }

    public static GradientDrawable frame(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, Math.max(radiusDp, 12)));
        if (stroke != 0) g.setStroke(dp(c, 1), stroke);
        return g;
    }

    public static LinearLayout card(Context c, int accent) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 20);
        l.setPadding(p, dp(c, 18), p, dp(c, 18));
        l.setBackground(glass(c, 26));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(c, 12));
        l.setLayoutParams(lp);
        return l;
    }

    public static TextView button(Context c, String label, int color, View.OnClickListener on) {
        TextView b = text(c, label, 14, TEXT, true);
        b.setAllCaps(false);
        if (label.equals(label.toUpperCase()) && label.length() > 3) { b.setTextSize(13); b.setLetterSpacing(0.04f); }
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 16), pv = dp(c, 11);
        b.setPadding(ph, pv, ph, pv);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), glass(c, 18), null));
        b.setOnClickListener(on);
        b.setClickable(true);
        b.setMinHeight(dp(c, 48));
        press(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 8), dp(c, 8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    public static TextView primary(Context c, String label, View.OnClickListener on) {
        TextView b = text(c, label, 16, ON_PRIMARY, true);
        b.setGravity(Gravity.CENTER);
        int ph = dp(c, 18), pv = dp(c, 16);
        b.setPadding(ph, pv, ph, pv);
        GradientDrawable g = frame(c, PRIMARY_BG, DARK ? LINE : 0, 22);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(DARK ? 0x40FFFFFF : 0x333347C9), g, null));
        b.setOnClickListener(on);
        b.setMinHeight(dp(c, 56));
        press(b);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(c, 4), 0, dp(c, 12));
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

    public static TextView chip(Context c, String label, boolean on) { return pill(c, label, on ? OK : DIM); }

    public static TextView pill(Context c, String label, int color) {
        TextView t = text(c, label, 13, color, true);
        int p = dp(c, 10);
        t.setPadding(p, dp(c, 4), p, dp(c, 4));
        t.setBackground(frame(c, alpha(color, 0x2A), 0, 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, dp(c, 6), dp(c, 6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    public static View dot(Context c, int color, int sizeDp) {
        View v = new View(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMargins(0, 0, dp(c, 10), 0);
        v.setLayoutParams(lp);
        return v;
    }

    /** Statuskreis wie im Entwurf 2B. */
    public static TextView badge(Context c, String symbol, int color, int sizeDp) {
        TextView t = text(c, symbol, sizeDp * 0.42f, color, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(alpha(color, 0x40));
        g.setStroke(dp(c, 1.5f), alpha(color, 0x99));
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMargins(0, 0, dp(c, 16), 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** Bluetooth-Symbol als sauberer Vektor (statt Schriftzeichen) in einem getönten Kreis. */
    public static View btBadge(Context c, int color, int sizeDp) {
        final int col = color;
        View v = new View(c);
        v.setBackground(new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas cv) {
                Rect b = getBounds();
                float w = b.width(), cx = b.exactCenterX(), cy = b.exactCenterY(), r = w / 2f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(alpha(col, 0x40));
                cv.drawCircle(cx, cy, r - w * 0.01f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.022f);
                p.setColor(alpha(col, 0x99));
                cv.drawCircle(cx, cy, r - w * 0.02f, p);
                // Rune
                float hh = w * 0.27f, dx = w * 0.13f, x0 = cx - w * 0.02f;
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(x0 - dx, cy - hh * 0.5f);
                path.lineTo(x0 + dx, cy + hh * 0.5f);
                path.lineTo(x0, cy + hh);
                path.lineTo(x0, cy - hh);
                path.lineTo(x0 + dx, cy - hh * 0.5f);
                path.lineTo(x0 - dx, cy + hh * 0.5f);
                p.setColor(col);
                p.setStrokeWidth(w * 0.065f);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                cv.drawPath(path, p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        lp.gravity = Gravity.CENTER;
        lp.setMargins(0, 0, dp(c, 16), 0);
        v.setLayoutParams(lp);
        return v;
    }

    public static void check(CheckBox cb) {
        cb.setButtonTintList(ColorStateList.valueOf(Color.WHITE));
        cb.setTextColor(TEXT);
        cb.setTextSize(cb.getTextSize() / cb.getResources().getDisplayMetrics().scaledDensity * SCALE);
        cb.setMinHeight(dp(cb.getContext(), 48));
        if (!DARK) cb.setShadowLayer(dp(cb.getContext(), 2), 0, dp(cb.getContext(), 0.5f), 0x33203070);
    }
}
