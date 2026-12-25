package de.h4y.stufenlos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** Großer Schieberegler. Relatives Ziehen: Antippen springt nicht – kein versehentliches "volle Pulle". */
public class FaderView extends View {
    public interface OnMove { void move(float pos); }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private Shader fill;
    private float pos, startY, startPos;
    private boolean drag, compact;
    private OnMove on;

    public FaderView(Context c) {
        super(c);
        setFocusable(true);
        setContentDescription("Lautstärke-Regler");
    }

    public void setOnMove(OnMove o) { on = o; }
    /** Schmale Fassung ohne Skala für den Regler über allen Apps. */
    public void setCompact() { compact = true; }
    public boolean dragging() { return drag; }
    public void setPos(float v) { if (v != pos) { pos = v; invalidate(); } }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float top() { return dp(22); }
    private float len() { return Math.max(1, getHeight() - dp(44)); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        fill = new LinearGradient(0, h - dp(22), 0, dp(22), Ui.CYAN, Ui.MAGENTA, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), t = top(), l = len(), y = t + l * (1 - pos);
        float half = compact ? w / 2 - dp(10) : Math.min(w * 0.22f, dp(56)), cx = w / 2;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        r.set(cx - half, t, cx + half, t + l);
        p.setColor(Ui.CARD);
        c.drawRoundRect(r, dp(6), dp(6), p);
        if (pos > 0) {
            c.save();
            c.clipRect(cx - half, y, cx + half, t + l);
            p.setShader(fill);
            p.setAlpha(150);
            c.drawRoundRect(r, dp(6), dp(6), p);
            p.setShader(null);
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        p.setColor(0x558A8AA3);
        c.drawRoundRect(r, dp(6), dp(6), p);
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(dp(12));
        for (int i = 0; i <= 20 && !compact; i++) {
            float ty = t + l * i / 20f, tick = i % 5 == 0 ? dp(14) : dp(7);
            p.setColor(i % 5 == 0 ? Ui.DIM : 0x558A8AA3);
            c.drawRect(cx + half + dp(12), ty - dp(0.5f), cx + half + dp(12) + tick, ty + dp(0.5f), p);
            c.drawRect(cx - half - dp(12) - tick, ty - dp(0.5f), cx - half - dp(12), ty + dp(0.5f), p);
            if (i % 5 == 0) c.drawText(String.valueOf(100 - i * 5), cx + half + dp(32), ty + dp(4), p);
        }
        // Griff
        r.set(cx - half - dp(8), y - dp(13), cx + half + dp(8), y + dp(13));
        p.setColor(drag ? 0xFF24243A : 0xFF1A1A2A);
        c.drawRoundRect(r, dp(5), dp(5), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(2));
        p.setColor(drag ? Ui.MAGENTA : Ui.CYAN);
        c.drawRoundRect(r, dp(5), dp(5), p);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(cx - half + dp(6), y - dp(1), cx + half - dp(6), y + dp(1), p);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                requestUnbufferedDispatch(e); // Finger ohne Bildtakt-Verzögerung
                drag = true; startY = e.getY(); startPos = pos; invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                float raw = startPos + (startY - e.getY()) / len();
                float v = Math.max(0, Math.min(1, raw));
                if (v != raw) { startY = e.getY(); startPos = v; } // am Anschlag: Umkehren greift sofort
                if (v != pos) { pos = v; invalidate(); if (on != null) on.move(v); }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = false; invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    // TalkBack: wie ein normaler Schieberegler bedienbar
    @Override public CharSequence getAccessibilityClassName() { return "android.widget.SeekBar"; }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n) {
        super.onInitializeAccessibilityNodeInfo(n);
        n.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_PERCENT, 0, 100, pos * 100));
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int a, Bundle b) {
        float d = a == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 0.02f
                : a == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -0.02f : 0;
        if (d == 0) return super.performAccessibilityAction(a, b);
        if (on != null) on.move(Math.max(0, Math.min(1, pos + d)));
        return true;
    }
}
