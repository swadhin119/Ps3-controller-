package com.dbc14.controller;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen multi-touch Xbox-style gamepad for Don Bradman Cricket 14.
 *
 * Play mode: every finger is bound to the control it first touched until it lifts.
 * Edit mode: drag a control to move it, pinch (or use -/+) to resize, hide it or give it
 * your own label. The layout is saved on the phone.
 */
public class GamepadView extends View {

    public interface EditListener {
        void onSelectionChanged(String name, boolean visible);
    }

    private static final float MIN_SCALE = 0.4f, MAX_SCALE = 2.5f;

    private final NetClient net;
    private final Vibrator vibrator;
    private final SharedPreferences prefs;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Control> controls = new ArrayList<>();
    private final SparseArray<Control> pointers = new SparseArray<>();
    private boolean connected;
    private final RectF tmpRect = new RectF();
    private Bitmap background;
    /** Stick dead zone (fraction of radius) - stops jitter when the thumb rests near the centre. */
    private static final float DEAD_ZONE = 0.08f;

    // edit mode state
    private boolean editMode;
    private EditListener editListener;
    private Control selected;
    private int dragPointer = -1;
    private float dragOffX, dragOffY;
    private boolean pinching;
    private float pinchStartDist, pinchStartScale;

    public GamepadView(Context ctx, NetClient net, SharedPreferences prefs) {
        super(ctx);
        this.net = net;
        this.prefs = prefs;
        this.vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        stroke.setStyle(Paint.Style.STROKE);
        dash.setStyle(Paint.Style.STROKE);
        dash.setStrokeWidth(3);
        dash.setPathEffect(new DashPathEffect(new float[]{14, 10}, 0));
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setLayerType(LAYER_TYPE_HARDWARE, null);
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

    // ------------------------------------------------------------------ edit API

    public void setEditListener(EditListener l) { editListener = l; }

    public boolean isEditMode() { return editMode; }

    public void setEditMode(boolean on) {
        releaseAll();
        editMode = on;
        dragPointer = -1;
        pinching = false;
        select(null);
        invalidate();
    }

    public void scaleSelected(float factor) {
        if (selected == null) return;
        selected.scale = clamp(selected.scale * factor, MIN_SCALE, MAX_SCALE);
        save(selected);
        invalidate();
    }

    public void toggleSelectedVisible() {
        if (selected == null) return;
        selected.visible = !selected.visible;
        save(selected);
        select(selected);
        invalidate();
    }

    public boolean hasSelection() { return selected != null; }

    public String selectedLabel() {
        return selected == null ? null : selected.customLabel;
    }

    public void setSelectedLabel(String label) {
        if (selected == null) return;
        label = label == null ? "" : label.replace(';', ',').replace('\n', ' ').trim();
        selected.customLabel = label.isEmpty() ? null : label;
        save(selected);
        invalidate();
    }

    public void resetLayout() {
        SharedPreferences.Editor e = prefs.edit();
        for (Control c : controls) e.remove("L_" + c.key);
        e.apply();
        buildLayout(getWidth(), getHeight());
        select(null);
        invalidate();
    }

    private void select(Control c) {
        selected = c;
        if (editListener != null) {
            editListener.onSelectionChanged(c == null ? null : c.title, c == null || c.visible);
        }
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        buildLayout(w, h);
        background = null;
        if (w > 0 && h > 0) {
            background = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            drawBackground(new Canvas(background), w, h);
        }
    }

    private void drawBackground(Canvas c, int w, int h) {
        fill.setColor(Color.rgb(14, 58, 32));
        c.drawRect(0, 0, w, h, fill);
        fill.setColor(Color.rgb(18, 70, 38));
        for (int i = 0; i < 10; i += 2) c.drawRect(w * i / 10f, 0, w * (i + 1) / 10f, h, fill);
        fill.setColor(Color.argb(60, 220, 200, 140));
        c.drawRect(w * 0.47f, h * 0.22f, w * 0.53f, h, fill);
    }

    private void buildLayout(int w, int h) {
        controls.clear();
        if (w == 0 || h == 0) return;
        float W = w, H = h;
        float u = Math.min(H, W * 0.5f);

        // Shoulder row
        float sw = W * 0.075f, sh = H * 0.075f, sy = H * 0.105f;
        controls.add(new Btn("LT", "LT", "Trigger", W * 0.095f, sy, sw, sh, Color.rgb(90, 90, 100)).trigger('L'));
        controls.add(new Btn("LB", "LB", "Bumper", W * 0.265f, sy, sw, sh, Color.rgb(70, 70, 80)));
        controls.add(new Btn("RB", "RB", "Bumper", W * 0.735f, sy, sw, sh, Color.rgb(70, 70, 80)));
        controls.add(new Btn("RT", "RT", "Trigger", W * 0.905f, sy, sw, sh, Color.rgb(90, 90, 100)).trigger('R'));

        // Centre: Back / Start / stick clicks
        float pr = u * 0.065f;
        controls.add(new Btn("BACK", "BACK", null, W * 0.40f, H * 0.11f, pr * 1.5f, pr, Color.rgb(60, 60, 60)));
        controls.add(new Btn("START", "START", "Pause", W * 0.60f, H * 0.11f, pr * 1.5f, pr, Color.rgb(60, 60, 60)));
        controls.add(new Btn("LS", "L3", null, W * 0.42f, H * 0.36f, u * 0.065f, Color.rgb(55, 75, 95)));
        controls.add(new Btn("RS", "R3", null, W * 0.58f, H * 0.36f, u * 0.065f, Color.rgb(55, 75, 95)));

        // Sticks + D-pad
        controls.add(new Stick(0, "LSTICK", "LEFT STICK", W * 0.17f, H * 0.62f, u * 0.23f));
        controls.add(new DPad(W * 0.38f, H * 0.72f, u * 0.18f));
        controls.add(new Stick(1, "RSTICK", "RIGHT STICK", W * 0.62f, H * 0.72f, u * 0.19f));

        // Face buttons (Xbox layout)
        float fx = W * 0.85f, fy = H * 0.58f, off = u * 0.16f, br = u * 0.085f;
        controls.add(new Btn("Y", "Y", null, fx, fy - off, br, Color.rgb(230, 180, 30)));
        controls.add(new Btn("A", "A", null, fx, fy + off, br, Color.rgb(60, 170, 60)));
        controls.add(new Btn("X", "X", null, fx - off, fy, br, Color.rgb(40, 110, 220)));
        controls.add(new Btn("B", "B", null, fx + off, fy, br, Color.rgb(210, 50, 50)));

        // Apply the user's saved layout
        for (Control c : controls) load(c, W, H);
    }

    private void load(Control c, float W, float H) {
        String s = prefs.getString("L_" + c.key, null);
        if (s == null) return;
        try {
            String[] p = s.split(";", -1);
            c.cx = clamp(Float.parseFloat(p[0]), 0f, 1f) * W;
            c.cy = clamp(Float.parseFloat(p[1]), 0f, 1f) * H;
            c.scale = clamp(Float.parseFloat(p[2]), MIN_SCALE, MAX_SCALE);
            c.visible = !"0".equals(p[3]);
            c.customLabel = p.length > 4 && !p[4].isEmpty() ? p[4] : null;
        } catch (Exception ignored) { }
    }

    private void save(Control c) {
        float W = getWidth(), H = getHeight();
        if (W == 0 || H == 0) return;
        String s = (c.cx / W) + ";" + (c.cy / H) + ";" + c.scale + ";" + (c.visible ? "1" : "0") + ";"
                + (c.customLabel == null ? "" : c.customLabel);
        prefs.edit().putString("L_" + c.key, s).apply();
    }

    // ------------------------------------------------------------------ touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (editMode) {
            editTouch(e);
            invalidate();
            return true;
        }
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN && Build.VERSION.SDK_INT >= 30) {
            // Deliver touches at the full touchscreen rate instead of once per frame -> lower latency.
            requestUnbufferedDispatch(e);
        }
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

    private void editTouch(MotionEvent e) {
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                float x = e.getX(idx), y = e.getY(idx);
                Control c = findForEdit(x, y);
                select(c);
                if (c != null) {
                    dragPointer = e.getPointerId(idx);
                    dragOffX = c.cx - x;
                    dragOffY = c.cy - y;
                    buzz();
                } else {
                    dragPointer = -1;
                }
                pinching = false;
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (selected != null && e.getPointerCount() == 2) {
                    pinching = true;
                    pinchStartDist = Math.max(1f, spacing(e));
                    pinchStartScale = selected.scale;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (selected == null) break;
                if (pinching && e.getPointerCount() >= 2) {
                    selected.scale = clamp(pinchStartScale * spacing(e) / pinchStartDist, MIN_SCALE, MAX_SCALE);
                } else if (!pinching && dragPointer != -1) {
                    int pi = e.findPointerIndex(dragPointer);
                    if (pi >= 0) {
                        selected.cx = clamp(e.getX(pi) + dragOffX, 0, getWidth());
                        selected.cy = clamp(e.getY(pi) + dragOffY, 0, getHeight());
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (pinching && e.getPointerCount() <= 2) {
                    pinching = false;
                    dragPointer = -1; // lift both fingers before dragging again
                    if (selected != null) save(selected);
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (selected != null) save(selected);
                dragPointer = -1;
                pinching = false;
                break;
        }
    }

    private static float spacing(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1), dy = e.getY(0) - e.getY(1);
        return (float) Math.hypot(dx, dy);
    }

    private Control find(float x, float y) {
        Control best = null;
        float bestD = Float.MAX_VALUE;
        for (Control c : controls) {
            if (!c.visible) continue;
            float d = c.distance(x, y);
            if (d < bestD) { bestD = d; best = c; }
        }
        return bestD <= 0 ? best : null;
    }

    /** In edit mode pick the smallest control under the finger (so small buttons on a stick can be grabbed). */
    private Control findForEdit(float x, float y) {
        Control best = null;
        float bestArea = Float.MAX_VALUE;
        for (Control c : controls) {
            float hw = c.halfW() * 1.1f + 12, hh = c.halfH() * 1.1f + 12;
            if (Math.abs(x - c.cx) <= hw && Math.abs(y - c.cy) <= hh) {
                float area = hw * hh;
                if (area < bestArea) { bestArea = area; best = c; }
            }
        }
        return best;
    }

    private void buzz() {
        if (performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)) return;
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
        if (background != null) c.drawBitmap(background, 0, 0, null);
        else drawBackground(c, w, h);

        text.setTextSize(h * 0.035f);
        if (editMode) {
            text.setColor(Color.rgb(255, 230, 90));
            c.drawText("EDIT LAYOUT - drag to move, pinch to resize", w * 0.5f, h * 0.27f, text);
        } else {
            text.setColor(connected ? Color.rgb(140, 240, 140) : Color.rgb(255, 160, 110));
            c.drawText(connected ? "CONNECTED" : "NOT CONNECTED", w * 0.5f, h * 0.27f, text);
        }

        for (Control ctl : controls) {
            if (!ctl.visible && !editMode) continue;
            if (editMode && !ctl.visible) {
                c.saveLayerAlpha(null, 70);
                ctl.draw(c);
                c.restore();
            } else {
                ctl.draw(c);
            }
            if (editMode) {
                boolean sel = ctl == selected;
                dash.setColor(sel ? Color.rgb(255, 230, 60) : Color.argb(140, 255, 255, 255));
                dash.setStrokeWidth(sel ? 5 : 2);
                float hw = ctl.halfW() + 6, hh = ctl.halfH() + 6;
                c.drawRect(ctl.cx - hw, ctl.cy - hh, ctl.cx + hw, ctl.cy + hh, dash);
                if (!ctl.visible) {
                    text.setColor(Color.rgb(255, 120, 120));
                    text.setTextSize(Math.max(18, hh * 0.35f));
                    c.drawText("HIDDEN", ctl.cx, ctl.cy - hh + text.getTextSize(), text);
                }
            }
        }
    }

    // ------------------------------------------------------------------ controls

    abstract class Control {
        final String key, title;
        float cx, cy;
        float scale = 1f;
        boolean visible = true;
        String customLabel;

        Control(String key, String title, float cx, float cy) {
            this.key = key; this.title = title; this.cx = cx; this.cy = cy;
        }

        abstract float halfW();
        abstract float halfH();
        /** Negative/zero when (x,y) is inside the touch area. */
        abstract float distance(float x, float y);
        abstract void down(int id, float x, float y);
        void move(int id, float x, float y) { }
        abstract void up(int id);
        abstract void draw(Canvas c);
    }

    class Btn extends Control {
        final String name, label, sub;
        final boolean round;
        final float bw, bh, br; // base half-width/half-height, or base radius
        final int color;
        char trigger;
        boolean pressed;

        /** Rounded rectangle button. */
        Btn(String name, String label, String sub, float cx, float cy, float hw, float hh, int color) {
            super(name, label, cx, cy);
            this.name = name; this.label = label; this.sub = sub; this.color = color;
            this.round = false; this.bw = hw; this.bh = hh; this.br = 0;
        }

        /** Round button. */
        Btn(String name, String label, String sub, float cx, float cy, float r, int color) {
            super(name, label, cx, cy);
            this.name = name; this.label = label; this.sub = sub; this.color = color;
            this.round = true; this.bw = r; this.bh = r; this.br = r;
        }

        Btn trigger(char side) { trigger = side; return this; }

        float halfW() { return bw * scale; }
        float halfH() { return bh * scale; }

        float distance(float x, float y) {
            if (!round) {
                float pad = halfH() * 0.3f;
                return (Math.abs(x - cx) <= halfW() + pad && Math.abs(y - cy) <= halfH() + pad) ? -1 : 1;
            }
            return (float) Math.hypot(x - cx, y - cy) - br * scale * 1.25f;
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
            String subText = customLabel != null ? customLabel : sub;
            if (!round) {
                RectF rect = tmpRect;
                rect.set(cx - halfW(), cy - halfH(), cx + halfW(), cy + halfH());
                float rr = rect.height() * 0.3f;
                c.drawRoundRect(rect, rr, rr, fill);
                c.drawRoundRect(rect, rr, rr, stroke);
                text.setColor(Color.WHITE);
                text.setTextSize(rect.height() * (subText == null ? 0.42f : 0.38f));
                float ty = subText == null ? rect.centerY() + text.getTextSize() * 0.35f : rect.centerY();
                c.drawText(label, rect.centerX(), ty, text);
                if (subText != null) {
                    text.setTextSize(rect.height() * 0.22f);
                    text.setColor(Color.argb(210, 255, 255, 255));
                    c.drawText(subText, rect.centerX(), rect.centerY() + rect.height() * 0.32f, text);
                }
            } else {
                float r = br * scale;
                c.drawCircle(cx, cy, r, fill);
                c.drawCircle(cx, cy, r, stroke);
                text.setColor(Color.WHITE);
                text.setTextSize(r * 0.9f);
                c.drawText(label, cx, cy + text.getTextSize() * 0.35f, text);
                if (subText != null) {
                    text.setTextSize(Math.max(16, r * 0.38f));
                    text.setColor(Color.rgb(255, 240, 200));
                    c.drawText(subText, cx, cy + r + text.getTextSize() * 1.05f, text);
                }
            }
        }
    }

    class Stick extends Control {
        final int side;
        final String label;
        final float br;
        float kx, ky, outX, outY;
        boolean active;

        Stick(int side, String key, String label, float cx, float cy, float r) {
            super(key, label, cx, cy);
            this.side = side; this.label = label; this.br = r;
        }

        float r() { return br * scale; }
        float halfW() { return r(); }
        float halfH() { return r(); }

        float distance(float x, float y) {
            return (float) Math.hypot(x - cx, y - cy) - r() * 1.35f;
        }

        void down(int id, float x, float y) { active = true; move(id, x, y); }

        void move(int id, float x, float y) {
            float r = r();
            float dx = (x - cx) / r, dy = (y - cy) / r;
            float len = (float) Math.hypot(dx, dy);
            if (len > 1f) { dx /= len; dy /= len; len = 1f; }
            kx = dx; ky = dy; // knob follows the finger exactly
            // Output: dead zone, then rescale so the full range is still reachable.
            float ox = 0, oy = 0;
            if (len > DEAD_ZONE) {
                float k = (len - DEAD_ZONE) / (1f - DEAD_ZONE) / len;
                ox = dx * k;
                oy = dy * k;
            }
            if (ox == outX && oy == outY) return;
            outX = ox; outY = oy;
            net.stick(side, ox, -oy); // up = positive Y, like a real pad
        }

        void up(int id) {
            active = false;
            kx = 0; ky = 0; outX = 0; outY = 0;
            net.stick(side, 0, 0);
        }

        void draw(Canvas c) {
            float r = r();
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
            text.setColor(customLabel != null ? Color.rgb(255, 240, 200) : Color.argb(170, 255, 255, 255));
            text.setTextSize(Math.max(16, r * 0.16f));
            c.drawText(customLabel != null ? customLabel : label, cx, cy + r + text.getTextSize() * 1.2f, text);
        }
    }

    class DPad extends Control {
        final float bs;
        boolean up, down, left, right;

        DPad(float cx, float cy, float s) {
            super("DPAD", "D-PAD", cx, cy);
            this.bs = s;
        }

        float s() { return bs * scale; }
        float halfW() { return s(); }
        float halfH() { return s(); }

        float distance(float x, float y) {
            return Math.max(Math.abs(x - cx), Math.abs(y - cy)) - s() * 1.1f;
        }

        void down(int id, float x, float y) { move(id, x, y); }

        void move(int id, float x, float y) {
            float dx = x - cx, dy = y - cy;
            float dead = s() * 0.25f;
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
            float s = s(), a = s / 3f;
            drawArm(c, cx - a, cy - s, cx + a, cy - a, up);
            drawArm(c, cx - a, cy + a, cx + a, cy + s, down);
            drawArm(c, cx - s, cy - a, cx - a, cy + a, left);
            drawArm(c, cx + a, cy - a, cx + s, cy + a, right);
            fill.setColor(Color.rgb(50, 50, 55));
            c.drawRect(cx - a, cy - a, cx + a, cy + a, fill);
            text.setColor(customLabel != null ? Color.rgb(255, 240, 200) : Color.argb(170, 255, 255, 255));
            text.setTextSize(Math.max(16, s * 0.2f));
            c.drawText(customLabel != null ? customLabel : "D-PAD", cx, cy + s + text.getTextSize() * 1.3f, text);
        }

        void drawArm(Canvas c, float l, float t, float r, float b, boolean on) {
            fill.setColor(on ? Color.rgb(160, 160, 170) : Color.rgb(50, 50, 55));
            tmpRect.set(l, t, r, b);
            c.drawRoundRect(tmpRect, 6, 6, fill);
            stroke.setStrokeWidth(2);
            stroke.setColor(Color.argb(160, 255, 255, 255));
            c.drawRoundRect(tmpRect, 6, 6, stroke);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int lighten(int c) {
        return Color.rgb(Math.min(255, Color.red(c) + 80), Math.min(255, Color.green(c) + 80), Math.min(255, Color.blue(c) + 80));
    }
}
