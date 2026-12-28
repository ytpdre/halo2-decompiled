package io.github.kirklandsig.halo2port;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.method.ScrollingMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

// The developer overlay drawn over a running game. It folds down to a small
// round "DEV" button that can be dragged out of the way, and opens into a
// panel that scrolls, so every command and every cheat stays reachable on a
// small screen. The panel also owns the touch-control switches: show or hide
// the controls, remap them with the layout editor, reset them and put the fire
// button under either thumb.
final class DeveloperPanel extends LinearLayout {
    interface Actions {
        void toggleTouch(boolean visible);
        void editTouch(boolean on);
        void resetTouchLayout();
        void fireSide(boolean left);
        void lookSensitivity(float value);
        void rememberPanel(boolean open);
        void sendButton(int index);
        void shareLog();
        void exportLog();
        void openMenu();
        void showFps(boolean on);
        void showConsole(boolean on);
        void toggleCheat(int mask, boolean on);
        void autoUnlock(boolean on);
    }

    // The panel sits in a dialog window of its own, so dragging it moves the
    // window instead of a layout margin. The window hands this in; layouts that
    // still hold the panel directly keep the margin path below.
    interface Mover {
        void startDrag();

        void drag(float dx, float dy);

        void endDrag();
    }

    private Mover mover;

    // The gamepad inputs, in Pad/Touch key-bit order.
    private static final String[] KEYS = {
        "\u25B2", "\u25BC", "\u25C0", "\u25B6", "Start", "Back", "Crouch", "Zoom",
        "A", "B", "X", "Y", "Next", "Light", "LT", "RT"
    };

    // The developer cheats, one bit each (see port/cheats/cheat.h). The panel
    // flips the bit and repaints the label; the port layer applies it on the
    // game's own frame. The last entry flips them all at once.
    private static final String[] CHEATS = {
        "God", "Shield", "Ammo", "1-Hit", "Camo", "Noclip", "Kill all", "Skip level", "All"
    };
    private static final int[] CHEAT_BITS = {1, 2, 4, 8, 128, 16, 32, 64, 0xff};
    // The slide factor runs from a quarter of the port's own turn rate to four
    // times it, in steps of five percent.
    private static final int LOOK_STEPS = 75;
    private final Button[] cheatButtons = new Button[CHEATS.length];
    private int cheatMask;

    private final Actions actions;
    private final Button folded;
    private final LinearLayout expanded;
    private final TextView status;
    private final TextView console;
    private final Button touch;
    private final Button edit;
    private final Button fire;
    private final SeekBar look;
    private final TextView lookValue;
    private final Button unlock;
    // The frame rate and the console are switches with their own buttons, so the
    // panel remembers both the view and the state each one is in.
    private final Button fpsSwitch;
    private final Button logSwitch;
    private final ScrollView logView;
    private boolean fpsOn;
    private boolean logOn;
    private boolean seeding;
    private boolean open;
    private boolean left;
    private boolean moving;
    private boolean unlocked;

    DeveloperPanel(Context context, Actions actions, boolean open, boolean showFps, boolean showConsole) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);

        folded = new Button(context);
        folded.setText("DEV");
        folded.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        folded.setAllCaps(true);
        folded.setTextColor(0xff7de0ce);
        folded.setPadding(0, 0, 0, 0);
        GradientDrawable bubble = new GradientDrawable();
        bubble.setShape(GradientDrawable.OVAL);
        bubble.setColor(0xcc142934);
        bubble.setStroke(dp(context, 1), 0xff7de0ce);
        folded.setBackground(bubble);
        folded.setOnClickListener(v -> expand());
        folded.setOnTouchListener(dragger());
        addView(folded, new LayoutParams(dp(context, 48), dp(context, 48)));

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
        int width = Math.min(screenWidth - dp(context, 16), dp(context, 320));
        int height = Math.max(dp(context, 190), Math.round(screenHeight * .56f));
        int pad = dp(context, 8);

        expanded = new LinearLayout(context);
        expanded.setOrientation(VERTICAL);
        expanded.setBackgroundColor(0xF2141F28);
        expanded.setPadding(pad, pad, pad, pad);

        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(context, "Developer", 15, Color.parseColor("#7DE0CE"), true);
        title.setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8));
        title.setOnTouchListener(dragger());
        bar.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(smallButton(context, context.getString(R.string.dev_hide), v -> collapse()));
        expanded.addView(bar);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(VERTICAL);

        content.addView(label(context, context.getString(R.string.dev_panel_hint), 10,
                Color.parseColor("#B8C7D0"), false));

        // The frame rate and the console are switches, not fixtures: one button
        // each puts them on screen or takes them away, and the choice is kept.
        content.addView(label(context, context.getString(R.string.dev_views), 11,
                Color.parseColor("#7DE0CE"), true));
        LinearLayout viewRow = new LinearLayout(context);
        viewRow.setOrientation(HORIZONTAL);
        fpsSwitch = smallButton(context, "", v -> toggleFps());
        viewRow.addView(fpsSwitch, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        logSwitch = smallButton(context, "", v -> toggleLog());
        viewRow.addView(logSwitch, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(viewRow);

        status = label(context, "FPS --", 12, Color.WHITE, true);
        status.setPadding(0, dp(context, 2), 0, dp(context, 2));
        status.setVisibility(showFps ? VISIBLE : GONE);
        content.addView(status);

        
content.addView(label(context, context.getString(R.string.dev_cheats), 11,
                Color.parseColor("#F0B27A"), true));
        // The cheats sit on one strip that slides sideways: a phone screen is too
        // narrow for eight buttons, and a strip keeps every last one reachable
        // instead of drawing them off the edge.
        HorizontalScrollView cheatStrip = new HorizontalScrollView(context);
        cheatStrip.setHorizontalScrollBarEnabled(true);
        LinearLayout cheatRow = new LinearLayout(context);
        cheatRow.setOrientation(HORIZONTAL);
        for (int i = 0; i < CHEATS.length; i++) {
            final int index = i;
            Button view = smallButton(context, cheatLabel(index), v -> toggleCheat(index));
            view.setMinWidth(dp(context, 68));
            view.setSingleLine(true);
            cheatButtons[index] = view;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            params.rightMargin = dp(context, 4);
            cheatRow.addView(view, params);
        }
        cheatStrip.addView(cheatRow, new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        content.addView(cheatStrip,
                new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        content.addView(label(context, context.getString(R.string.dev_commands), 11,
                Color.parseColor("#7DE0CE"), true));
        LinearLayout row = null;
        for (int i = 0; i < KEYS.length; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(context);
                row.setOrientation(HORIZONTAL);
                content.addView(row);
            }
            final int index = i;
            row.addView(smallButton(context, KEYS[i], v -> actions.sendButton(index)),
                    new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        }



        content.addView(label(context, context.getString(R.string.dev_save_title), 11,
                Color.parseColor("#7DE0CE"), true));
        LinearLayout unlockRow = new LinearLayout(context);
        unlockRow.setOrientation(HORIZONTAL);
        unlock = smallButton(context, context.getString(R.string.dev_unlock_on), v -> toggleUnlock());
        unlockRow.addView(unlock, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(unlockRow);

        content.addView(label(context, context.getString(R.string.dev_touch_title), 11,
                Color.parseColor("#7DE0CE"), true));
        LinearLayout touchRow = new LinearLayout(context);
        touchRow.setOrientation(HORIZONTAL);
        touch = smallButton(context, context.getString(R.string.dev_touch_hide), v -> { });
        touchRow.addView(touch, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        edit = smallButton(context, context.getString(R.string.dev_edit_touch), v -> toggleEdit());
        touchRow.addView(edit, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(touchRow);

        LinearLayout layoutRow = new LinearLayout(context);
        layoutRow.setOrientation(HORIZONTAL);
        fire = smallButton(context, context.getString(R.string.dev_fire_right), v -> fireSide());
        layoutRow.addView(fire, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        layoutRow.addView(smallButton(context, context.getString(R.string.dev_reset_touch),
                        v -> actions.resetTouchLayout()),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(layoutRow);

        LinearLayout lookRow = new LinearLayout(context);
        lookRow.setOrientation(HORIZONTAL);
        lookRow.setGravity(Gravity.CENTER_VERTICAL);
        lookRow.addView(label(context, context.getString(R.string.dev_look_sensitivity), 11,
                        Color.parseColor("#7DE0CE"), true),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        lookValue = label(context, lookText(1), 11, Color.WHITE, true);
        lookRow.addView(lookValue,
                new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        content.addView(lookRow);

        look = new SeekBar(context);
        look.setMax(LOOK_STEPS);
        look.setProgress(lookProgress(1));
        look.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int step, boolean fromUser) {
                float value = lookFactor(step);
                lookValue.setText(lookText(value));
                if (fromUser && !seeding)
                    actions.lookSensitivity(value);
            }

            public void onStartTrackingTouch(SeekBar bar) {}

            public void onStopTrackingTouch(SeekBar bar) {}
        });
        content.addView(look);

        // The game's own pause menu and the log export keep the buttons the first
        // panel had, next to the fold buttons instead of behind them.
        LinearLayout gameRow = new LinearLayout(context);
        gameRow.setOrientation(HORIZONTAL);
        gameRow.addView(smallButton(context, context.getString(R.string.dev_menu), v -> actions.openMenu()),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        gameRow.addView(smallButton(context, context.getString(R.string.dev_export), v -> actions.exportLog()),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(gameRow);

        LinearLayout lastRow = new LinearLayout(context);
        lastRow.setOrientation(HORIZONTAL);
        lastRow.addView(smallButton(context, context.getString(R.string.dev_close), v -> collapse()),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        lastRow.addView(smallButton(context, context.getString(R.string.dev_share), v -> actions.shareLog()),
                new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        content.addView(lastRow);

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(content, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        expanded.addView(scroll, new LayoutParams(width, height));

        console = label(context, "", 9, Color.parseColor("#B8C7D0"), false);
        console.setTypeface(Typeface.MONOSPACE);
        console.setMovementMethod(new ScrollingMovementMethod());
        ScrollView logScroll = new ScrollView(context);
        logScroll.addView(console, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        logScroll.setVisibility(showConsole ? VISIBLE : GONE);
        expanded.addView(logScroll, new LayoutParams(width, dp(context, 70)));
        logView = logScroll;

        addView(expanded, new LayoutParams(width, LayoutParams.WRAP_CONTENT));
        this.open = open;
        setAutoUnlock(true);
        setFpsVisible(showFps);
        setConsoleVisible(showConsole);
        folded.setVisibility(open ? GONE : VISIBLE);
        expanded.setVisibility(open ? VISIBLE : GONE);
    }

    private void expand() {
        if (open)
            return;
        open = true;
        folded.setVisibility(GONE);
        expanded.setVisibility(VISIBLE);
        actions.rememberPanel(true);
    }

    private void collapse() {
        if (!open)
            return;
        open = false;
        expanded.setVisibility(GONE);
        folded.setVisibility(VISIBLE);
        actions.rememberPanel(false);
    }

    void setStatus(String fps, String log) {
        status.setText(fps);
        console.setText(log);
    }

    // Point the two switches at the state the activity kept, without calling
    // back, so the panel and the saved choices never disagree on a start.
    void setFpsVisible(boolean visible) {
        fpsOn = visible;
        fpsSwitch.setText(visible ? R.string.dev_fps_on : R.string.dev_fps_off);
        fpsSwitch.setTextColor(visible ? Color.parseColor("#7DE0CE") : Color.WHITE);
        status.setVisibility(visible ? VISIBLE : GONE);
    }

    void setConsoleVisible(boolean visible) {
        logOn = visible;
        logSwitch.setText(visible ? R.string.dev_log_on : R.string.dev_log_off);
        logSwitch.setTextColor(visible ? Color.parseColor("#7DE0CE") : Color.WHITE);
        logView.setVisibility(visible ? VISIBLE : GONE);
    }

    private void toggleFps() {
        boolean next = !fpsOn;
        actions.showFps(next);
        setFpsVisible(next);
    }

    private void toggleLog() {
        boolean next = !logOn;
        actions.showConsole(next);
        setConsoleVisible(next);
    }

    // Point the touch button at the given state and flip it on each tap.
    void setTouch(boolean visible) {
        touch.setText(visible ? R.string.dev_touch_hide : R.string.dev_touch_show);
        touch.setOnClickListener(v -> {
            boolean next = !visible;
            actions.toggleTouch(next);
            setTouch(next);
        });
    }

    // The layout editor is a mode: the same button closes it again.
    void setEditing(boolean editing) {
        moving = editing;
        edit.setText(editing ? R.string.dev_edit_done : R.string.dev_edit_touch);
        edit.setTextColor(editing ? Color.parseColor("#F0B27A") : Color.WHITE);
    }

    private void toggleEdit() {
        boolean next = !moving;
        actions.editTouch(next);
        setEditing(next);
    }

    // Point the slider at the factor the touch layer holds, without calling
    // back into the activity.
    void setLookSensitivity(float value) {
        seeding = true;
        look.setProgress(lookProgress(value));
        lookValue.setText(lookText(value));
        seeding = false;
    }

    private static float lookFactor(int step) { return .25f + step * .05f; }

    private static int lookProgress(float value) {
        int step = Math.round((value - .25f) / .05f);
        return Math.max(0, Math.min(LOOK_STEPS, step));
    }

    private static String lookText(float value) { return Math.round(value * 100) + "%"; }

    // The full unlock is on from the first start; the button reports it and can
    // stop it. Switching it off does not take back progress a profile already has.
    void setAutoUnlock(boolean on) {
        unlocked = on;
        unlock.setText(on ? R.string.dev_unlock_on : R.string.dev_unlock_off);
        unlock.setTextColor(on ? Color.parseColor("#7DE0CE") : Color.WHITE);
    }

    private void toggleUnlock() {
        boolean next = !unlocked;
        actions.autoUnlock(next);
        setAutoUnlock(next);
    }

    void setFireSide(boolean left) {
        this.left = left;
        fire.setText(left ? R.string.dev_fire_left : R.string.dev_fire_right);
    }

    private void fireSide() {
        boolean next = !left;
        actions.fireSide(next);
        setFireSide(next);
    }

    // Repaint the cheat labels from the mask the port layer reports, so the
    // panel and the running game never disagree about a switch.
    void setCheats(int mask) {
        if (mask == cheatMask)
            return;
        cheatMask = mask;
        for (int i = 0; i < cheatButtons.length; i++) {
            if (cheatButtons[i] != null)
                cheatButtons[i].setText(cheatLabel(i));
        }
    }

    private String cheatLabel(int index) {
        int bit = CHEAT_BITS[index];
        boolean on = bit == 0x7f ? cheatMask == 0x7f : (cheatMask & bit) != 0;
        return (on ? "\u25CF " : "\u25CB ") + CHEATS[index];
    }

    private void toggleCheat(int index) {
        int bit = CHEAT_BITS[index];
        boolean on;
        if (bit == 0x7f) {
            on = cheatMask != 0x7f;
            cheatMask = on ? 0x7f : 0;
        } else {
            on = (cheatMask & bit) == 0;
            cheatMask = on ? (cheatMask | bit) : (cheatMask & ~bit);
        }
        actions.toggleCheat(bit, on);
        setCheats(cheatMask);
    }

    void setMover(Mover mover) {
        this.mover = mover;
    }

    // A long press on the ball or the title drags the whole panel, so the
    // player can put it where the game shows least. A tap still opens or
    // closes it.
    private View.OnTouchListener dragger() {
        return new View.OnTouchListener() {
            private float downX, downY;
            private int startLeft, startTop;
            private boolean moved;

            public boolean onTouch(View view, MotionEvent event) {
                Mover drag = mover;
                if (drag == null && !(getLayoutParams() instanceof FrameLayout.LayoutParams))
                    return false;
                FrameLayout.LayoutParams box = drag != null ? null
                        : (FrameLayout.LayoutParams) getLayoutParams();
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startLeft = getLeft();
                        startTop = getTop();
                        moved = false;
                        if (drag != null)
                            drag.startDrag();
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                        if (!moved && Math.hypot(dx, dy) < dp(getContext(), 8))
                            return true;
                        moved = true;
                        if (drag != null) {
                            drag.drag(dx, dy);
                            return true;
                        }
                        box.gravity = Gravity.TOP | Gravity.LEFT;
                        box.leftMargin = clamp(startLeft + (int) dx, getWidth(), true);
                        box.topMargin = clamp(startTop + (int) dy, getHeight(), false);
                        setLayoutParams(box);
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (!moved && event.getActionMasked() == MotionEvent.ACTION_UP)
                            view.performClick();
                        if (drag != null)
                            drag.endDrag();
                        return true;
                    default:
                        return false;
                }
            }
        };
    }

    private int clamp(int value, int size, boolean horizontal) {
        View parent = (View) getParent();
        if (parent == null || size <= 0)
            return Math.max(0, value);
        int limit = (horizontal ? parent.getWidth() : parent.getHeight()) - size;
        if (limit < 0)
            limit = 0;
        return Math.max(0, Math.min(limit, value));
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    private static TextView label(Context context, String text, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        if (bold)
            view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private static Button smallButton(Context context, String text, View.OnClickListener listener) {
        Button view = new Button(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        view.setAllCaps(false);
        view.setPadding(dp(context, 2), dp(context, 2), dp(context, 2), dp(context, 2));
        view.setOnClickListener(listener);
        return view;
    }
}
