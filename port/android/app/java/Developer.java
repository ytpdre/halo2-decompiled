package io.github.kirklandsig.halo2port;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Developer mode: an always-available switch in the launcher that shows the
// in-game developer overlay (a small folded "DEV" button by default, one-tap
// gamepad commands, frame rate and console when opened). The choices live here
// so that the launcher and the game process agree on them, and the log helpers
// that the game process needs live here too.
final class Developer {
    // The two diagnostic lines the port writes about how long a frame took.
    // "Time in ms, game 33, vertex ..., drawing ..." and
    // "Pictures 1200, menus 4 mean 33 ms, levels 60 mean 34 ms".
    private static final Pattern GAME_MS = Pattern.compile("Time in ms, game (\\d+)");
    private static final Pattern MEAN_MS = Pattern.compile("Pictures \\d+, menus \\d+ mean (\\d+) ms");

    private final SharedPreferences prefs;

    Developer(Context context) {
        prefs = context.getSharedPreferences("developer", Context.MODE_PRIVATE);
    }

    // On by default: the overlay starts folded, so it never blocks the picture.
    boolean on() { return prefs.getBoolean("on", true); }

    void on(boolean value) { prefs.edit().putBoolean("on", value).apply(); }

    // Whether the developer panel was left open. A fresh install opens it so the
    // player can see the overlaid menu, and closing it is remembered after that.
    boolean open() { return prefs.getBoolean("open", true); }

    void open(boolean value) { prefs.edit().putBoolean("open", value).apply(); }

    boolean showTouch() { return prefs.getBoolean("touch", true); }

    void showTouch(boolean value) { prefs.edit().putBoolean("touch", value).apply(); }

    boolean showFps() { return prefs.getBoolean("fps", true); }

    void showFps(boolean value) { prefs.edit().putBoolean("fps", value).apply(); }

    boolean showConsole() { return prefs.getBoolean("console", true); }

    void showConsole(boolean value) { prefs.edit().putBoolean("console", value).apply(); }

    // The automatic full unlock: on by default, so a fresh install lists every
    // campaign level and every custom game map. Turning it off only stops the
    // port from writing progress; it does not take back what a profile already has.
    boolean autoUnlock() { return prefs.getBoolean("unlock", true); }

    void autoUnlock(boolean value) { prefs.edit().putBoolean("unlock", value).apply(); }

    // The most recent frame time in milliseconds from the game's log, or 0 when
    // the log holds none yet. The per-frame line is preferred, then the mean.
    static float frameMillis(String log) {
        float value = 0;
        try {
            Matcher game = GAME_MS.matcher(log);
            while (game.find())
                value = Float.parseFloat(game.group(1));
            if (value > 0)
                return value;
            Matcher mean = MEAN_MS.matcher(log);
            while (mean.find())
                value = Float.parseFloat(mean.group(1));
        } catch (RuntimeException unreadable) {
            // A partly written line can break the number; keep what we have.
        }
        return value;
    }

    // The last `count` lines of the log, so the console shows the newest output.
    static String tail(String log, int count) {
        if (log == null || log.isEmpty())
            return "";
        String[] lines = log.split("\n");
        int start = Math.max(0, lines.length - count);
        StringBuilder text = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            if (i > start)
                text.append('\n');
            text.append(lines[i]);
        }
        return text.toString();
    }
}
