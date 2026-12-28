// Draw the touch controls and follow fingers on the UI thread.
// Send button changes immediately and sample the accumulated drag on a timer.
// In the layout editor the same buttons move instead of firing, and the places
// the player chooses are kept for the next game.
package io.github.kirklandsig.halo2port;

import android.content.Context;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.*;
import java.util.Collections;

import static io.github.kirklandsig.halo2port.Touch.*;

final class Overlay extends View implements DisplayManager.DisplayListener {
    private final Touch touch = new Touch();
    private final Layout saved;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String[][] labels;
    private final DisplayManager displays;
    private final Runnable read = this::sample;
    private long previous;
    private int rotation;
    private int grabbed = -1;
    private int grabbedPointer = -1;
    private boolean hints = true;
    private boolean editing;
    private float unit;
    private float safeTop;
    // The developer switch lives on the touch layer itself, so it shows up
    // wherever the controls show up, above the game surface.
    private Runnable dev;
    private boolean devPressed;
    private float devX, devY, devR;

    Overlay(Context context) {
        super(context);
        displays = context.getSystemService(DisplayManager.class);
        saved = new Layout(context);
        String[] controls = getResources().getStringArray(R.array.controls);
        labels = new String[controls.length][];
        for (int i = 0; i < controls.length; i++)
            labels[i] = controls[i].split("\n");
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        setVisibility(INVISIBLE);
    }

    void enable(boolean on) {
        if (on == (getVisibility() == VISIBLE))
            return;
        setVisibility(on ? VISIBLE : INVISIBLE);
        reset();
    }

    // Move the buttons instead of pressing them. Leaving the editor keeps the
    // layout the player built.
    void edit(boolean on) {
        if (editing == on)
            return;
        editing = on;
        grabbed = -1;
        grabbedPointer = -1;
        if (!on)
            saved.save();
        reset();
        invalidate();
    }

    boolean editing() { return editing; }

    // The switch that opens and closes the developer panel. It is drawn with
    // the touch controls and handled by the same touch events, so it cannot be
    // hidden behind the game surface the way a separate view can.
    void dev(Runnable action) {
        dev = action;
        invalidate();
    }

    // Forget every moved button and put the controls back where the port wants them.
    void resetLayout() {
        saved.reset();
        arrange(getRootWindowInsets());
    }

    // How far the same finger speed turns the view, saved with the layout so
    // the next game starts with the same feel.
    void lookSensitivity(float value) {
        saved.sensitivity(value);
        saved.save();
        touch.sensitivity(value);
        invalidate();
    }

    float lookSensitivity() { return saved.sensitivity(); }

    // Put the fire button on the left thumb or back on the right one.
    void fireSide(boolean left) {
        if (left)
            saved.put(Touch.FIRE, .344f, .467f);
        else
            saved.clear(Touch.FIRE);
        saved.save();
        arrange(getRootWindowInsets());
    }

    private void reset() {
        removeCallbacks(read);
        previous = 0;
        grabbed = -1;
        touch.cancel();
        if (getVisibility() == VISIBLE) {
            Bridge.pad(0, touch.snapshot(0));
            invalidate();
        }
    }

    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        rotation = getDisplay().getRotation();
        displays.registerDisplayListener(this, null);
    }

    protected void onDetachedFromWindow() {
        displays.unregisterDisplayListener(this);
        reset();
        super.onDetachedFromWindow();
    }

    // Resets the touch controls and requests fresh insets when the display rotates.
    // A half-turn can move the cutout without changing the view's size.
    public void onDisplayChanged(int id) {
        if (getDisplay() != null && rotation != getDisplay().getRotation()) {
            rotation = getDisplay().getRotation();
            reset();
            requestApplyInsets();
        }
    }

    public void onDisplayAdded(int id) {}
    public void onDisplayRemoved(int id) {}

    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused)
            reset();
    }

    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        arrange(insets);
        return insets;
    }

    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        arrange(getRootWindowInsets());
    }

    private void arrange(WindowInsets insets) {
        reset();
        // Thumbs start at the edges, where the system waits for its Back gesture.
        setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, getWidth(), getHeight())));
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float dpi = metrics.xdpi > 0 ? metrics.xdpi : metrics.densityDpi;
        float pixelsPerMm = dpi / 25.4f;
        Insets edges = Insets.NONE;
        float corner = 3 * pixelsPerMm;
        if (insets != null) {
            edges = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemGestures()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.systemBars());
            if (Build.VERSION.SDK_INT >= 31) {
                // A quarter circle meets its diagonal about 0.293 radii
                // from either edge. Keep the whole button inside it.
                for (int i = 0; i < 4; i++) {
                    RoundedCorner c = insets.getRoundedCorner(i);
                    if (c != null)
                        corner = Math.max(corner, .3f * c.getRadius());
                }
            }
        }
        float left = Math.max(edges.left, corner);
        float top = Math.max(edges.top, corner);
        float right = getWidth() - Math.max(edges.right, corner);
        float bottom = getHeight() - Math.max(edges.bottom, corner);
        unit = left < right && top < bottom ? touch.layout(left, top, right, bottom, pixelsPerMm) : 0;
        safeTop = top;
        if (unit > 0) {
            touch.applyLayout(saved);
            touch.sensitivity(saved.sensitivity());
        }
    }

    public boolean onTouchEvent(MotionEvent event) {
        if (getVisibility() != VISIBLE || !hasWindowFocus() || unit == 0)
            return false;
        int action = event.getActionMasked();
        // The developer switch takes the whole gesture: nothing that starts on
        // it may reach the game, and its release ends the press.
        if (devPressed) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_UP) {
                devPressed = false;
                invalidate();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN && dev != null
                && Math.hypot(event.getX() - devX, event.getY() - devY) <= devR * 1.2f) {
            devPressed = true;
            reset();
            invalidate();
            dev.run();
            return true;
        }
        if (editing)
            return drag(event);
        boolean canceled = false;
        if (Build.VERSION.SDK_INT >= 33)
            canceled = (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
        if (action == MotionEvent.ACTION_CANCEL || (action == MotionEvent.ACTION_UP && canceled)) {
            reset();
            return true;
        }

        // A missing finger means we lost its release. A new gesture must
        // also clear any fingers left over from the previous one.
        int present = 0;
        for (int i = 0; i < event.getPointerCount(); i++)
            present |= 1 << event.getPointerId(i);
        if (touch.missing(action == MotionEvent.ACTION_DOWN ? 0 : present)) {
            reset();
            if (action != MotionEvent.ACTION_DOWN)
                return true;
        }

        long now = SystemClock.uptimeMillis();
        int index = event.getActionIndex();
        int id = event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN)
            touch.down(id, event.getX(index), event.getY(index), now);
        // The latest position includes the net travel of a batch.
        // An up event can carry the last part of a drag.
        for (int i = 0; i < event.getPointerCount(); i++)
            if (!canceled || i != index)
                touch.move(event.getPointerId(i), event.getX(i), event.getY(i));
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
            touch.up(id, canceled);
        if (touch.places[MOVE].owner >= 0 || touch.places[LOOK].owner >= 0)
            hints = false;
        send(now);
        if (action != MotionEvent.ACTION_MOVE || touch.places[MOVE].owner >= 0)
            invalidate();
        return true;
    }

    // The layout editor: one finger picks up the button under it and moves it.
    // The new place is written down as soon as the finger lifts, so a game that
    // ends before the editor is closed still keeps the change.
    private boolean drag(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        float x = event.getX(index), y = event.getY(index);
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            // One button per gesture: the first finger that lands on a button
            // owns it until it lifts, so a second finger cannot steal the drag.
            if (grabbed >= 0)
                return true;
            grabbed = touch.nearest(x, y);
            if (grabbed < 0)
                return true;
            grabbedPointer = event.getPointerId(index);
            hints = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (grabbed < 0)
                return true;
            // Follow the finger that picked the button up, not the button index:
            // the pointer id and the button index are different numbers.
            for (int i = 0; i < event.getPointerCount(); i++)
                if (event.getPointerId(i) == grabbedPointer)
                    touch.dragPlace(grabbed, event.getX(i), event.getY(i));
        }
        if (grabbed >= 0) {
            saved.put(grabbed, touch.fractionX(grabbed), touch.fractionY(grabbed));
            invalidate();
        }
        boolean lifted = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        if (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(index) == grabbedPointer)
            lifted = true;
        if (lifted) {
            // Written down as soon as the finger lifts, so a game that ends
            // before the editor closes still keeps the change.
            if (grabbed >= 0) {
                saved.put(grabbed, touch.fractionX(grabbed), touch.fractionY(grabbed));
                saved.save();
            }
            grabbed = -1;
            grabbedPointer = -1;
            invalidate();
        }
        return true;
    }

    // Sends the current touch controls to the game and schedules the next sample if needed.
    // Button presses go through immediately. Each drag sample lasts about one game frame.
    // A nonzero previous marks the start of a pending sample.
    private void send(long now) {
        Bridge.pad(0, touch.snapshot(now));
        if (previous == 0 && touch.needsSample(now)) {
            previous = now;
            postDelayed(read, 33);
        }
    }

    private void sample() {
        long now = SystemClock.uptimeMillis();
        touch.sample((now - previous) / 1000f);
        previous = 0;
        send(now);
    }

    private static final int INK = 0xff142934, MINT = 0xff7de0ce, GOLD = 0xffffcd7a;

    private void disc(Canvas canvas, float x, float y, float r, int color, boolean pressed) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(pressed ? color : INK);
        paint.setAlpha(pressed ? 213 : 140);
        canvas.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.26f * unit);
        paint.setColor(color);
        paint.setAlpha(pressed ? 255 : 172);
        canvas.drawCircle(x, y, r, paint);
    }

    private void text(Canvas canvas, String label, float x, float y, float size, float width, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size * unit);
        float measured = paint.measureText(label);
        if (measured > width)
            paint.setTextSize(paint.getTextSize() * width / measured);
        canvas.drawText(label, x, y - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void hint(Canvas canvas, Place p, int message) {
        float w = 10 * unit, h = 2.6f * unit;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        paint.setAlpha(170);
        canvas.drawRoundRect(p.x - w, p.y - h, p.x + w, p.y + h, h, h, paint);
        text(canvas, getResources().getString(message), p.x, p.y, 2.2f, 1.7f * w, MINT);
    }

    // Mark every button while the layout editor is open, and say what to do.
    private void editMarks(Canvas canvas) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.28f * unit);
        paint.setColor(GOLD);
        paint.setAlpha(200);
        paint.setPathEffect(new DashPathEffect(new float[] {1.4f * unit, .9f * unit}, 0));
        for (int i = 0; i < BUTTONS; i++) {
            Place p = touch.places[i];
            canvas.drawCircle(p.x, p.y, p.radius + .7f * unit, paint);
        }
        paint.setPathEffect(null);
        float w = 26 * unit, h = 2.6f * unit;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        paint.setAlpha(200);
        canvas.drawRoundRect(cx - w, cy - h, cx + w, cy + h, h, h, paint);
        text(canvas, getResources().getString(R.string.dev_edit_hint), cx, cy, 2.2f, 1.8f * w, GOLD);
    }

    // The round switch at the top centre, clear of both thumbs and of the
    // buttons at the corners.
    private void devButton(Canvas canvas) {
        if (dev == null) {
            devR = 0;
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        devR = 24 * density;
        devX = getWidth() / 2f;
        devY = safeTop + devR + 18 * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(devPressed ? GOLD : INK);
        paint.setAlpha(devPressed ? 235 : 170);
        canvas.drawCircle(devX, devY, devR, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.6f * density, .22f * unit));
        paint.setColor(GOLD);
        paint.setAlpha(devPressed ? 255 : 205);
        canvas.drawCircle(devX, devY, devR, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTextSize(devR * .72f);
        canvas.drawText("DEV", devX, devY - (paint.ascent() + paint.descent()) / 2, paint);
    }

    private void button(Canvas canvas, int index, String[] label, int accent) {
        Place p = touch.places[index];
        boolean pressed = p.owner >= 0;
        disc(canvas, p.x, p.y, p.radius - .3f * unit, accent, pressed);
        float width = 1.5f * p.radius;
        int color = pressed ? INK : Color.WHITE;
        if (label.length == 1) {
            text(canvas, label[0], p.x, p.y, index <= RIGHT ? 3.2f : 2.3f, width, color);
        } else {
            boolean face = index >= A && index <= Touch.Y;
            text(canvas, label[0], p.x, p.y - 1.1f * unit, face ? 3.6f : 2, width, pressed ? INK : accent);
            text(canvas, label[1], p.x, p.y + (face ? 1.7f : 1.2f) * unit, face ? 1.7f : 2.7f, width, color);
        }
    }

    protected void onDraw(Canvas canvas) {
        if (unit == 0)
            return;
        for (int i = 0; i < MOVE; i++)
            button(canvas, i, labels[i], i >= GRENADE ? GOLD : MINT);
        // The left-hand mirrors wear the labels of the triggers they copy.
        button(canvas, LEFT_FIRE, labels[FIRE], GOLD);
        button(canvas, LEFT_GRENADE, labels[GRENADE], GOLD);
        Place stick = touch.places[MOVE];
        if (stick.owner >= 0) {
            float dx = stick.lastX - stick.x, dy = stick.lastY - stick.y;
            float scale = (float)Math.max(1, Math.hypot(dx, dy) / stick.radius);
            disc(canvas, stick.x, stick.y, stick.radius, MINT, false);
            disc(canvas, stick.x + dx / scale, stick.y + dy / scale, 3.5f * unit, MINT, true);
        }
        if (editing) {
            editMarks(canvas);
        } else if (hints) {
            hint(canvas, stick, R.string.move);
            hint(canvas, touch.places[LOOK], R.string.look);
        }
        devButton(canvas);
    }
}
