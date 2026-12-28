// Host one game in the Android game process and return its report to the launcher.
// Start at update to see when the game runs or pauses. Follow end to see
// how it stops and returns the result.
// The UI thread owns the surface and input. A separate thread runs the
// control calls that can wait for a game frame.
package io.github.kirklandsig.halo2port;

import android.app.*;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Insets;
import android.hardware.SensorManager;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.*;

public final class Play extends Activity implements SurfaceHolder.Callback {
    // Native game results from app.h and app_internal.h. LOAD_FAILED means Java could not load the library.
    static final int SUCCESS = 0, ADDRESS_IN_USE = Report.ADDRESS_IN_USE, APP_FAILURE = 125, DISPLAY_FAILURE = 126;
    // IMAGE_LOST means the player's disc image could not be opened any more. HEAP_TOO_NEAR means that the app ended the
    // game as a precaution, because the Java heap may have come close to the game's memory (Bridge.heapTooNear).
    static final int STOP_FAILED = -1, LOAD_FAILED = -2, IMAGE_LOST = -3, HEAP_TOO_NEAR = -4;
    private static final int POLL_MS = 50;
    // The request code of the document the exported log is written to.
    private static final int EXPORT_LOG = 40;
    // The panel's Command buttons use the gamepad order; Start opens the menu.
    private static final int START = 4;

    // The library belongs to the process. A new activity must queue behind
    // the previous one's stop, even when Android replaces the activity.
    private static final ExecutorService control = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Overlay overlay;
    private Developer developer;
    private DeveloperPanel panel;
    private int devTicks;
    private TextView preparing;
    private LastRun lastRun;
    private Sound audio;
    private AlertDialog interrupted;
    private Pads pads;
    private Tilt tilt;
    private ParcelFileDescriptor image;     // the disc image that the game plays from, open until it has stopped
    private Surface surface;
    private boolean attached;
    private boolean audible, runRequested, leaving, filmTouch;
    private boolean heapTooNear;
    // Only the control thread uses these. Even a failed start has a log to save.
    private boolean started, attempted;
    // The panel is built before the library is loaded, so every call into the
    // native side waits for this flag instead of racing the load.
    private boolean nativeReady;
    // The report waiting for the player to pick where the exported log goes.
    private String exportText;
    private final Runnable poll = this::tick;

    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Lang.wrap(base));
    }

    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashCatcher.install(this, "game");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);
        SurfaceView view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        overlay = new Overlay(this);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(view);
        screen.addView(overlay);
        addDeveloperPanel(screen);
        screen.setOnApplyWindowInsetsListener((parent, insets) -> {
            Insets safe = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
            FrameLayout.LayoutParams box = (FrameLayout.LayoutParams)view.getLayoutParams();
            if (box.leftMargin != safe.left || box.topMargin != safe.top ||
                    box.rightMargin != safe.right || box.bottomMargin != safe.bottom) {
                box.setMargins(safe.left, safe.top, safe.right, safe.bottom);
                view.setLayoutParams(box);
            }
            return insets;
        });
        // Independent of the touch controls, which disappear for a gamepad.
        preparing = new TextView(this);
        preparing.setText(R.string.preparing);
        preparing.setGravity(Gravity.CENTER);
        preparing.setBackgroundColor(0xcc000000);
        preparing.setTextColor(0xffffffff);
        preparing.setVisibility(View.GONE);
        int wrap = FrameLayout.LayoutParams.WRAP_CONTENT;
        screen.addView(preparing, new FrameLayout.LayoutParams(wrap, wrap, Gravity.CENTER));
        setContentView(screen);
        pads = new Pads(getSystemService(InputManager.class), overlay, ButtonChoice.read(getIntent().getStringExtra("buttons")));
        tilt = new Tilt(getSystemService(SensorManager.class), () -> getDisplay().getRotation());
        audio = new Sound(this);
        lastRun = new LastRun(getFilesDir());
        try {
            Bridge.load();
        } catch (LinkageError error) {
            leaving = true;
            finishGame(LOAD_FAILED, getString(R.string.native_error), "");
            return;
        }
        nativeReady = true;
        // The panel was built before the load, so the saved unlock choice is
        // handed to the port layer now that the library answers.
        if (developer != null)
            Bridge.autoUnlock(developer.autoUnlock());
        if (panel != null)
            panel.setCheats(Bridge.cheatState());
    }

    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            WindowInsetsController bars = getWindow().getInsetsController();
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.systemBars());
        }
    }

    protected void onResume() {
        super.onResume();
        if (!leaving)
            audio.start();
    }

    protected void onPause() {
        audio.close();
        sound(false, 0);
        super.onPause();
    }

    // The game runs only while its sound may play. A message, if any,
    // stays until the player resumes or ends the game.
    void sound(boolean allowed, int message) {
        audible = allowed;
        update();
        if (message != 0 && !leaving && (interrupted == null || !interrupted.isShowing()))
            interrupted = new AlertDialog.Builder(this).setMessage(message).setCancelable(false)
                    .setPositiveButton(R.string.resume, (dialog, which) -> ui.post(audio::request))
                    .setNegativeButton(R.string.exit, (dialog, which) -> end(true)).show();
    }

    public void surfaceCreated(SurfaceHolder holder) {}

    public synchronized void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        surface = holder.getSurface();
        if (runRequested)
            control.execute(this::attach);
        else
            update();
    }

    // Gives the running game the current surface if one is available.
    // Only window handoffs take this lock, so the UI can detach without waiting
    // behind a queued pause or stop, which can take a whole game frame or longer.
    private synchronized void attach() {
        if (started && surface != null) {
            Bridge.window(surface);
            attached = true;
        }
    }

    private synchronized void detach() {
        if (attached) {
            Bridge.window(null);
            attached = false;
        }
    }

    public synchronized void surfaceDestroyed(SurfaceHolder holder) {
        surface = null;
        detach();
        update();
    }

    // Hide the preparation message and stop polling and input before queuing a pause or stop.
    private void stopPollingAndInput() {
        preparing.setVisibility(View.GONE);
        ui.removeCallbacks(poll);
        pads.pause();
        tilt.pause();
    }

    // The UI requests a running game only when both sound and a surface
    // are available. The control thread starts, resumes or pauses it.
    private void update() {
        boolean run = !leaving && audible && surface != null;
        if (runRequested == run)
            return;
        runRequested = run;
        if (run) {
            control.execute(this::start);
        } else {
            stopPollingAndInput();
            control.execute(() -> {
                if (started && Bridge.pause() != 0)
                    ui.post(this::end);
            });
        }
    }

    private void start() {
        boolean resume = started;
        if (!started) {
            String drive = getIntent().getStringExtra("game");
            Uri document = getIntent().getParcelableExtra("image");
            if (document != null) {
                try {
                    image = ImageChoice.open(getContentResolver(), document);
                } catch (IOException gone) {
                    ui.post(this::imageLost);
                    return;
                }
                drive = Bridge.openFile(image.getFd());
            }
            attempted = true;
            String[] settings = getIntent().getStringArrayExtra("settings");
            Lang.saveSettings(this, new Lang(this).game());
            started = Bridge.start(drive, getFilesDir().getPath(), settings) == 0;
            if (!started) {
                ui.post(this::end);
                return;
            }
            lastRun.start();
        }
        attach();
        if (resume && Bridge.resume() != 0) {
            ui.post(this::end);
            return;
        }
        ui.post(() -> {
            if (runRequested && !ui.hasCallbacks(poll)) {
                pads.listen();
                tick();
            }
        });
    }

    // The document was there when the player tapped Play and is gone, or its right to be read.
    private void imageLost() {
        if (leaving)
            return;
        leaving = true;
        runRequested = false;
        stopPollingAndInput();
        finishGame(IMAGE_LOST, "", "");
    }

    // Poll the game, the motors and the gyroscope's use every 50 ms while the activity can play.
    // End the game as well when the Java heap may be growing toward its memory. The closed part of the heap holds until then.
    private void tick() {
        heapTooNear = Bridge.heapTooNear();
        if (heapTooNear || Bridge.stoppingOrEnded()) {
            end();
            return;
        }
        preparing.setVisibility(Bridge.preparing() ? View.VISIBLE : View.GONE);
        if (panel != null && ++devTicks % 10 == 0)
            updateDeveloperPanel();
        pads.poll();
        tilt.poll();
        ui.postDelayed(poll, POLL_MS);
    }

    // A film takes the whole gesture, even with a controller connected.
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
            filmTouch = runRequested && Bridge.film(true);
        return filmTouch || super.dispatchTouchEvent(event);
    }

    public boolean dispatchKeyEvent(KeyEvent event) {
        return (runRequested && pads.key(event)) || super.dispatchKeyEvent(event);
    }

    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return (runRequested && pads.motion(event)) || super.dispatchGenericMotionEvent(event);
    }

    // Requests a pause and asks whether to resume or leave the game.
    // A thumb on the controls can trigger Back by accident.
    public void onBackPressed() {
        audio.block();
        sound(false, R.string.leave);
    }

    protected void onDestroy() {
        end();
        audio.destroy();
        if (interrupted != null)
            interrupted.dismiss();
        super.onDestroy();
    }

    private void end() { end(false); }

    private void end(boolean playerRequestedExit) {
        if (leaving)
            return;
        leaving = true;
        runRequested = false;
        stopPollingAndInput();
        control.execute(() -> {
            detach();
            if (!attempted) {
                ui.post(() -> finishGame(SUCCESS, "", ""));
                return;
            }

            // Decide who ended the game before stop() changes its state.
            LastRun.Ending ending = LastRun.Ending.GAME;
            if (started && !heapTooNear && !Bridge.stoppingOrEnded())
                ending = playerRequestedExit ? LastRun.Ending.PLAYER : LastRun.Ending.INTERRUPTED;
            int result = stopGame();
            started = false;
            closeImage();
            String log = lastRun.finish(ending, result);
            String packs = Report.packFaults(new String(Bridge.last(), StandardCharsets.UTF_8));
            ui.post(() -> finishGame(result, log, packs));
        });
    }

    // Stops the game and returns the run's result: a failure to stop counts first, then the app's own reason for the end.
    private int stopGame() {
        if (Bridge.stop() != 0)
            return STOP_FAILED;
        if (heapTooNear)
            return HEAP_TOO_NEAR;
        return Bridge.result();
    }

    // Closes the disc image once the game has stopped. The control thread calls it.
    private void closeImage() {
        try {
            if (image != null)
                image.close();
        } catch (IOException ignored) {
            // It was only read.
        }
        image = null;
    }

    // Add the developer panel over the running game when the launcher turned the
    // mode on. The panel only asks; the activity does the work.
    private void addDeveloperPanel(FrameLayout screen) {
        developer = new Developer(this);
        // The overlay is never optional. A build that shipped with the switch
        // off left the preference at false on some devices, which hid the whole
        // panel; the mode is turned back on instead of being obeyed.
        developer.on(true);
        android.util.Log.i("halo2-port", "developer overlay forced on");
        panel = new DeveloperPanel(this, new DeveloperPanel.Actions() {
            public void toggleTouch(boolean visible) { overlay.enable(visible); }
            public void editTouch(boolean on) {
                // Editing needs the controls on screen, so turning the editor on
                // brings them back and keeps the panel's touch button in step.
                if (on)
                    overlay.enable(true);
                overlay.edit(on);
                panel.setTouch(overlay.getVisibility() == View.VISIBLE);
            }
            public void resetTouchLayout() {
                overlay.resetLayout();
                overlay.edit(false);
                panel.setEditing(false);
            }
            public void fireSide(boolean left) { overlay.fireSide(left); }
            public void lookSensitivity(float value) { overlay.lookSensitivity(value); }
            public void rememberPanel(boolean open) {
                developer.open(open);
                showDeveloperPanel(open);
            }
            public void sendButton(int index) { sendGamepadButton(index); }
            public void shareLog() { shareDeveloperLog(); }
            public void exportLog() { exportDeveloperLog(); }
            public void openMenu() { sendGamepadButton(START); }
            public void showFps(boolean on) {
                developer.showFps(on);
                panel.setFpsVisible(on);
            }
            public void showConsole(boolean on) {
                developer.showConsole(on);
                panel.setConsoleVisible(on);
            }
            public void toggleCheat(int mask, boolean on) {
                // The panel is built before the library loads; a press can only
                // arrive afterwards, but the guard keeps the order explicit.
                if (nativeReady)
                    Bridge.cheat(mask, on);
            }
            public void autoUnlock(boolean on) {
                // The preference keeps the choice for the next start; the port
                // layer does the writing on the game's own frame.
                developer.autoUnlock(on);
                if (nativeReady)
                    Bridge.autoUnlock(on);
            }
        }, developer.open(), developer.showFps(), developer.showConsole());
        // The panel lives in the same window as the game surface and the touch
        // layer, so it cannot end up on the wrong side of the surface. The
        // round DEV switch drawn by the touch layer opens and closes it.
        FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        box.topMargin = dp(12);
        box.rightMargin = dp(6);
        screen.addView(panel, box);
        panel.setTouch(overlay.getVisibility() == View.VISIBLE);
        panel.setLookSensitivity(overlay.lookSensitivity());
        // The panel reports the unlock, and the port layer is told the same
        // choice so the first frame already writes the profiles.
        panel.setAutoUnlock(developer.autoUnlock());
        // The unlock choice reaches the port layer once Bridge.load has run;
        // calling it here would hit an unloaded library and kill the process.
        // The panel opens with the game, so the overlay is on screen the moment
        // the touch controls are; the round DEV switch closes it again.
        developer.open(true);
        showDeveloperPanel(true);
        overlay.dev(() -> {
            boolean open = panel.getVisibility() != View.VISIBLE;
            developer.open(open);
            showDeveloperPanel(open);
        });
    }

    private void showDeveloperPanel(boolean open) {
        if (panel == null)
            return;
        panel.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open)
            panel.bringToFront();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // Refresh the frame rate and the console a few times a second, not every poll.
    private void updateDeveloperPanel() {
        if (!nativeReady)
            return;
        String log = new String(Bridge.last(), StandardCharsets.UTF_8);
        float ms = Developer.frameMillis(log);
        String fps = ms > 0 ? "FPS " + Math.round(1000f / ms) + " / " + Math.round(ms) + " ms" : "FPS --";
        panel.setStatus(fps, Developer.tail(log, 40));
        panel.setCheats(Bridge.cheatState());
    }

    // Send a short press of one gamepad input (the panel's Command buttons).
    private void sendGamepadButton(int index) {
        if (!started)
            return;
        int keys = 1 << index;
        int[] press = new int[13];
        press[0] = keys & 255;
        for (int i = 0; i < 8; i++)
            press[1 + i] = (keys & (256 << i)) != 0 ? 255 : 0;
        Bridge.pad(0, press);
        ui.postDelayed(() -> Bridge.pad(0, new int[13]), 100);
    }

    // Share the same report the launcher offers, built from the running log.
    private void shareDeveloperLog() {
        if (!nativeReady)
            return;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, developerReport());
        startActivity(Intent.createChooser(send, getString(R.string.dev_share)));
    }

    // Write the report to a file the player picks, so the log can be kept or
    // attached later instead of only being pasted into a message.
    private void exportDeveloperLog() {
        if (!nativeReady)
            return;
        exportText = developerReport();
        String name = "halo2-log-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(create, EXPORT_LOG);
        } catch (ActivityNotFoundException noPicker) {
            // A device without a document picker still gets the text out.
            exportText = null;
            shareDeveloperLog();
        }
    }

    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT_LOG)
            return;
        String text = exportText;
        exportText = null;
        if (result != RESULT_OK || data == null || data.getData() == null || text == null)
            return;
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            if (out == null)
                throw new IOException("no stream");
            out.write(text.getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.dev_export_done, Toast.LENGTH_SHORT).show();
        } catch (IOException | RuntimeException failed) {
            Toast.makeText(this, R.string.dev_export_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // The text both log buttons hand over: the build, the phone, the driver and
    // the tail of the running log.
    private String developerReport() {
        String log = new String(Bridge.last(), StandardCharsets.UTF_8);
        String build = getString(R.string.app_name);
        try {
            build += " " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // Keep the plain app name.
        }
        String driver;
        try {
            driver = new String(Bridge.driver(), StandardCharsets.UTF_8);
        } catch (LinkageError error) {
            driver = getString(R.string.native_error);
        }
        return Report.make(build, Build.MODEL, Build.VERSION.RELEASE, driver, log);
    }

    private void finishGame(int result, String log, String packs) {
        // RESULT_OK tells the launcher to read the report, even if the game failed.
        setResult(RESULT_OK, new Intent().putExtra("result", result).putExtra("log", log)
                .putExtra("packs", packs));
        finish();
    }
}
