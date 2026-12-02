package com.dbc14.controller;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen multi-touch Xbox-style gamepad, laid out for Don Bradman Cricket 14.
 * Every finger is bound to the control it first touched until it lifts.
 */
public class GamepadView extends View {

    private final NetClient net;
    private final Vibrator vibrator;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Control> controls = new ArrayList<>();
    private final SparseArray<Control> pointers = new SparseArray<>();
    private boolean connected;

    public GamepadView(Context ctx, NetClient net) {
        super(ctx);
        this.net = net;
        this.vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        stroke.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setHapticFeedbackEnabled(true);
    }

    public void setConnected(boolean c) {
        connected = c;
        invalidate();
    }

    public void releaseAll() {
        for (int i = 0; i < pointers.size(); i++) pointers.valueAt(i).up(pointers.keyAt(i));
        pointers.clear();
        invalidate();
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        controls.clear();
        float W = w, H = h;
        float u = Math.min(H, W * 0.5f);

        // Shoulder row
        float ty = H * 0.03f, th = H * 0.15f;
        controls.add(new Btn("LT", "LT", "Trigger", rect(W * 0.02f, ty, W * 0.17f, ty + th), Color.rgb(90, 90, 100)).trigger('L'));
        controls.add(new Btn("LB", "LB", "Bumper", rect(W * 0.19f, ty, W * 0.34f, ty + th), Color.rgb(70, 70, 80)));
        controls.add(new Btn("RB", "RB", "Bumper", rect(W * 0.66f, ty, W * 0.81f, ty + th), Color.rgb(70, 70, 80)));
        controls.add(new Btn("RT", "RT", "Trigger", rect(W * 0.83f, ty, W * 0.98f, ty + th), Color.rgb(90, 90, 100)).trigger('R'));

        // Centre: Back / Start / stick clicks
        float pr = u * 0.065f;
        controls.add(new Btn("BACK", "BACK", null, rect(W * 0.40f - pr * 1.5f, H * 0.11f - pr, W * 0.40f + pr * 1.5f, H * 0.11f + pr), Color.rgb(60, 60, 60)));
        controls.add(new Btn("START", "START", "Pause", rect(W * 0.60f - pr * 1.5f, H * 0.11f - pr, W * 0.60f + pr * 1.5f, H * 0.11f + pr), Color.rgb(60, 60, 60)));
        controls.add(new Btn("LS", "L3", null, W * 0.42f, H * 0.36f, u * 0.065f, Color.rgb(55, 75, 95)));
        controls.add(new Btn("RS", "R3", null, W * 0.58f, H * 0.36f, u * 0.065f, Color.rgb(55, 75, 95)));

        // Sticks + D-pad
        controls.add(new Stick(0, "LEFT STICK", W * 0.17f, H * 0.62f, u * 0.23f));
        controls.add(new DPad(W * 0.38f, H * 0.72f, u * 0.18f));
        controls.add(new Stick(1, "RIGHT STICK", W * 0.62f, H * 0.72f, u * 0.19f));

        // Face buttons (Xbox layout)
        float fx = W * 0.85f, fy = H * 0.58f, off = u * 0.16f, br = u * 0.085f;
        controls.add(new Btn("Y", "Y", null, fx, fy - off, br, Color.rgb(230, 180, 30)));
        controls.add(new Btn("A", "A", null, fx, fy + off, br, Color.rgb(60, 170, 60)));
        controls.add(new Btn("X", "X", null, fx - off, fy, br, Color.rgb(40, 110, 220)));
        controls.add(new Btn("B", "B", null, fx + off, fy, br, Color.rgb(210, 50, 50)));
    }

    private static RectF rect(float l, float t, float r, float b) {
        return new RectF(l, t, r, b);
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int id = e.getPointerId(idx);
                float x = e.getX(idx), y = e.getY(idx);
                Control c = find(x, y);
                if (c != null) {
                    pointers.put(id, c);
                    c.down(id, x, y);
                    buzz();
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    Control c = pointers.get(e.getPointerId(i));
                    if (c != null) c.move(e.getPointerId(i), e.getX(i), e.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = e.getPointerId(idx);
                Control c = pointers.get(id);
                if (c != null) {
                    c.up(id);
                    pointers.remove(id);
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
        }
        invalidate();
        return true;
    }

    private Control find(float x, float y) {
        Control best = null;
        float bestD = Float.MAX_VALUE;
        for (Control c : controls) {
            float d = c.distance(x, y);
            if (d < bestD) { bestD = d; best = c; }
        }
        return bestD <= 0 ? best : null;
    }

    private void buzz() {
        if (vibrator == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(12);
            }
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ draw

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        // Cricket pitch backdrop
        fill.setColor(Color.rgb(14, 58, 32));
        c.drawRect(0, 0, w, h, fill);
        fill.setColor(Color.rgb(18, 70, 38));
        for (int i = 0; i < 10; i += 2) c.drawRect(w * i / 10f, 0, w * (i + 1) / 10f, h, fill);
        fill.setColor(Color.argb(60, 220, 200, 140));
        c.drawRect(w * 0.47f, h * 0.22f, w * 0.53f, h, fill);

        text.setTextSize(h * 0.035f);
        text.setColor(connected ? Color.rgb(140, 240, 140) : Color.rgb(255, 160, 110));
        c.drawText(connected ? "CONNECTED" : "NOT CONNECTED", w * 0.5f, h * 0.27f, text);

        for (Control ctl : controls) ctl.draw(c);
    }

    // ------------------------------------------------------------------ controls

    abstract class Control {
        /** Negative/zero when (x,y) is inside the touch area. */
        abstract float distance(float x, float y);
        abstract void down(int id, float x, float y);
        void move(int id, float x, float y) { }
        abstract void up(int id);
        abstract void draw(Canvas c);
    }

    class Btn extends Control {
        final String name, label, sub;
        final RectF rect;
        final float cx, cy, r;
        final int color;
        char trigger;
        boolean pressed;

        Btn(String name, String label, String sub, RectF rect, int color) {
            this.name = name; this.label = label; this.sub = sub; this.rect = rect; this.color = color;
            this.cx = rect.centerX(); this.cy = rect.centerY(); this.r = 0;
        }

        Btn(String name, String label, String sub, float cx, float cy, float r, int color) {
            this.name = name; this.label = label; this.sub = sub; this.color = color;
            this.cx = cx; this.cy = cy; this.r = r; this.rect = null;
        }

        Btn trigger(char side) { trigger = side; return this; }

        float distance(float x, float y) {
            if (rect != null) {
                float pad = rect.height() * 0.15f;
                return (x >= rect.left - pad && x <= rect.right + pad && y >= rect.top - pad && y <= rect.bottom + pad) ? -1 : 1;
            }
            float d = (float) Math.hypot(x - cx, y - cy);
            return d - r * 1.25f;
        }

        void down(int id, float x, float y) { set(true); }
        void up(int id) { set(false); }

        void set(boolean p) {
            if (pressed == p) return;
            pressed = p;
            if (trigger != 0) net.send("T " + trigger + " " + (p ? 255 : 0));
            else net.send("B " + name + " " + (p ? 1 : 0));
        }

        void draw(Canvas c) {
            fill.setColor(pressed ? lighten(color) : color);
            stroke.setColor(Color.argb(200, 255, 255, 255));
            stroke.setStrokeWidth(pressed ? 5 : 2);
            if (rect != null) {
                float rr = rect.height() * 0.3f;
                c.drawRoundRect(rect, rr, rr, fill);
                c.drawRoundRect(rect, rr, rr, stroke);
                text.setColor(Color.WHITE);
                text.setTextSize(rect.height() * (sub == null ? 0.42f : 0.38f));
                float ty = sub == null ? rect.centerY() + text.getTextSize() * 0.35f : rect.centerY();
                c.drawText(label, rect.centerX(), ty, text);
                if (sub != null) {
                    text.setTextSize(rect.height() * 0.22f);
                    text.setColor(Color.argb(190, 255, 255, 255));
                    c.drawText(sub, rect.centerX(), rect.centerY() + rect.height() * 0.32f, text);
                }
            } else {
                c.drawCircle(cx, cy, r, fill);
                c.drawCircle(cx, cy, r, stroke);
                text.setColor(Color.WHITE);
                text.setTextSize(r * 0.9f);
                c.drawText(label, cx, cy + text.getTextSize() * 0.35f, text);
            }
        }
    }

    class Stick extends Control {
        final int side;
        final String label;
        final float cx, cy, r;
        float kx, ky;
        boolean active;

        Stick(int side, String label, float cx, float cy, float r) {
            this.side = side; this.label = label; this.cx = cx; this.cy = cy; this.r = r;
        }

        float distance(float x, float y) {
            return (float) Math.hypot(x - cx, y - cy) - r * 1.35f;
        }

        void down(int id, float x, float y) { active = true; move(id, x, y); }

        void move(int id, float x, float y) {
            float dx = (x - cx) / r, dy = (y - cy) / r;
            float len = (float) Math.hypot(dx, dy);
            if (len > 1f) { dx /= len; dy /= len; }
            if (dx == kx && dy == ky) return;
            kx = dx; ky = dy;
            net.stick(side, kx, -ky); // up = positive Y, like a real pad
        }

        void up(int id) {
            active = false;
            kx = 0; ky = 0;
            net.stick(side, 0, 0);
        }

        void draw(Canvas c) {
            fill.setColor(Color.argb(150, 0, 0, 0));
            c.drawCircle(cx, cy, r, fill);
            stroke.setStrokeWidth(3);
            stroke.setColor(Color.argb(150, 255, 255, 255));
            c.drawCircle(cx, cy, r, stroke);
            stroke.setStrokeWidth(1);
            c.drawLine(cx - r, cy, cx + r, cy, stroke);
            c.drawLine(cx, cy - r, cx, cy + r, stroke);
            fill.setColor(active ? Color.rgb(250, 250, 250) : Color.rgb(200, 200, 205));
            c.drawCircle(cx + kx * r, cy + ky * r, r * 0.42f, fill);
            fill.setColor(Color.rgb(150, 150, 160));
            c.drawCircle(cx + kx * r, cy + ky * r, r * 0.28f, fill);
            text.setColor(Color.argb(170, 255, 255, 255));
            text.setTextSize(r * 0.16f);
            c.drawText(label, cx, cy + r + text.getTextSize() * 1.2f, text);
        }
    }

    class DPad extends Control {
        final float cx, cy, s;
        boolean up, down, left, right;

        DPad(float cx, float cy, float s) { this.cx = cx; this.cy = cy; this.s = s; }

        float distance(float x, float y) {
            return Math.max(Math.abs(x - cx), Math.abs(y - cy)) - s * 1.1f;
        }

        void down(int id, float x, float y) { move(id, x, y); }

        void move(int id, float x, float y) {
            float dx = x - cx, dy = y - cy;
            float dead = s * 0.25f;
            boolean nu = false, nd = false, nl = false, nr = false;
            if (Math.hypot(dx, dy) > dead) {
                double a = Math.toDegrees(Math.atan2(-dy, dx)); // 0 = right, 90 = up
                if (a < 0) a += 360;
                // 8 sectors of 45 degrees -> allows diagonals
                nr = a < 67.5 || a >= 292.5;
                nu = a >= 22.5 && a < 157.5;
                nl = a >= 112.5 && a < 247.5;
                nd = a >= 202.5 && a < 337.5;
            }
            apply(nu, nd, nl, nr);
        }

        void up(int id) { apply(false, false, false, false); }

        void apply(boolean nu, boolean nd, boolean nl, boolean nr) {
            if (nu != up) { up = nu; net.send("B UP " + (nu ? 1 : 0)); }
            if (nd != down) { down = nd; net.send("B DOWN " + (nd ? 1 : 0)); }
            if (nl != left) { left = nl; net.send("B LEFT " + (nl ? 1 : 0)); }
            if (nr != right) { right = nr; net.send("B RIGHT " + (nr ? 1 : 0)); }
        }

        void draw(Canvas c) {
            float a = s / 3f;
            drawArm(c, cx - a, cy - s, cx + a, cy - a, up);
            drawArm(c, cx - a, cy + a, cx + a, cy + s, down);
            drawArm(c, cx - s, cy - a, cx - a, cy + a, left);
            drawArm(c, cx + a, cy - a, cx + s, cy + a, right);
            fill.setColor(Color.rgb(50, 50, 55));
            c.drawRect(cx - a, cy - a, cx + a, cy + a, fill);
            text.setColor(Color.argb(170, 255, 255, 255));
            text.setTextSize(s * 0.2f);
            c.drawText("D-PAD", cx, cy + s + text.getTextSize() * 1.3f, text);
        }

        void drawArm(Canvas c, float l, float t, float r, float b, boolean on) {
            fill.setColor(on ? Color.rgb(160, 160, 170) : Color.rgb(50, 50, 55));
            c.drawRoundRect(new RectF(l, t, r, b), 6, 6, fill);
            stroke.setStrokeWidth(2);
            stroke.setColor(Color.argb(160, 255, 255, 255));
            c.drawRoundRect(new RectF(l, t, r, b), 6, 6, stroke);
        }
    }

    private static int lighten(int c) {
        return Color.rgb(Math.min(255, Color.red(c) + 80), Math.min(255, Color.green(c) + 80), Math.min(255, Color.blue(c) + 80));
    }
}
