package io.github.kirklandsig.halo2port;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The game's language (HALO2_PORT_LANGUAGE: 1 English ... 8 Chinese ... 9
// Portuguese) and the app's own UI language. A game language of 8 shows the
// app in Chinese too. The game reads its language from settings.txt, which this
// writes before the game starts, so no native change is needed.
final class Lang {
    private final SharedPreferences prefs;

    Lang(Context context) {
        prefs = context.getSharedPreferences("lang", Context.MODE_PRIVATE);
    }

    int game() { return prefs.getInt("game", 1); }

    void game(int value) { prefs.edit().putInt("game", value).apply(); }

    // Wrap a base context so its resources use Chinese when the game language is 8.
    static Context wrap(Context base) {
        int game = base.getSharedPreferences("lang", Context.MODE_PRIVATE).getInt("game", 1);
        Locale locale = game == 8 ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH;
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }

    // Write HALO2_PORT_LANGUAGE into the port's settings.txt before the game starts.
    static void saveSettings(Context context, int game) {
        File file = new File(context.getFilesDir(), "settings.txt");
        List<String> lines = new ArrayList<>();
        try {
            if (file.isFile())
                lines.addAll(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
            boolean found = false;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).trim().startsWith("HALO2_PORT_LANGUAGE")) {
                    lines.set(i, "HALO2_PORT_LANGUAGE = " + game);
                    found = true;
                }
            }
            if (!found)
                lines.add(0, "HALO2_PORT_LANGUAGE = " + game);
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            // The game then keeps its own language; nothing else is lost.
        }
    }
}
