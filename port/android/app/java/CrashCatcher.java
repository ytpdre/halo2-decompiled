// Save a report when the app's own Java code throws something that stops the
// process, so the player can share what went wrong after the next start.
// A stop inside the game's library is not a Java exception: there the last
// run's file holds the log up to the last snapshot, ten seconds at most
// before the stop, and it travels with the report.
// The report leaves paths out, as the launcher's own report does.
package io.github.kirklandsig.halo2port;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

final class CrashCatcher {
    private static final String FOLDER = "crash", UNSHARED = "unshared.txt", LATEST = "last-crash.txt";
    private static final int KEEP = 3, STACK_LINES = 80, LOG_LIMIT = 6000;

    private CrashCatcher() {
    }

    // Save this process's uncaught exception and then let the usual handler stop the app.
    static void install(Context context, String process) {
        Thread.UncaughtExceptionHandler usual = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                save(context.getApplicationContext(), process, thread, error);
            } catch (Throwable ignored) {
                // The stop matters more than the report.
            }
            if (usual != null) {
                usual.uncaughtException(thread, error);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }

    // Whether a crash is saved and not yet shared.
    static boolean pending(Context context) {
        File file = new File(folder(context), UNSHARED);
        return file.isFile() && file.length() > 0;
    }

    // Return the report of the newest crash once, and keep it as shared.
    static String take(Context context) {
        File folder = folder(context);
        File file = new File(folder, UNSHARED);
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            if (text.isEmpty())
                return "";
            Files.move(file.toPath(), new File(folder, "shared-" + fileStamp() + ".txt").toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            return text;
        } catch (IOException noReport) {
            return "";
        }
    }

    private static void save(Context context, String process, Thread thread, Throwable error) throws IOException {
        File folder = folder(context);
        byte[] report = describe(context, process, thread, error).getBytes(StandardCharsets.UTF_8);
        Path temp = new File(folder, UNSHARED + ".new").toPath();
        Files.write(temp, report);
        Files.move(temp, new File(folder, UNSHARED).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        Files.write(new File(folder, LATEST).toPath(), report);
        Files.write(new File(folder, "crash-" + fileStamp() + ".txt").toPath(), report);
        prune(folder);
    }

    // The exception, the version, the phone and the game's log in one text.
    private static String describe(Context context, String process, Thread thread, Throwable error) {
        StringBuilder text = new StringBuilder();
        text.append("The port app stopped in the ").append(process).append(" process: ")
                .append(error.getClass().getName());
        String message = error.getMessage();
        if (message != null && !message.isEmpty() && !hasPath(message))
            text.append(": ").append(message);
        text.append("\n").append(version(context));
        text.append("\n").append(Build.MODEL).append(" / Android ").append(Build.VERSION.RELEASE);
        text.append("\nthread ").append(thread.getName()).append(", ").append(stamp());
        text.append("\n\n").append(stack(error));
        String log = lastRun(context);
        if (!log.isEmpty())
            text.append("\n\nThe last run:\n").append(log);
        return text.toString();
    }

    private static String version(Context context) {
        String name = context.getPackageName();
        try {
            return name + " " + context.getPackageManager().getPackageInfo(name, 0).versionName;
        } catch (PackageManager.NameNotFoundException unknown) {
            return name;
        }
    }

    // The trace without the lines that may hold a folder or file name.
    private static String stack(Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        StringBuilder text = new StringBuilder();
        int lines = 0;
        for (String line : writer.toString().split("\n")) {
            if (hasPath(line))
                continue;
            if (++lines > STACK_LINES) {
                text.append("...\n");
                break;
            }
            text.append(line.trim()).append("\n");
        }
        return text.toString();
    }

    private static String lastRun(Context context) {
        try {
            String text = new LastRun(context.getFilesDir()).read();
            return text.length() > LOG_LIMIT ? text.substring(text.length() - LOG_LIMIT) : text;
        } catch (Throwable noReport) {
            return "";
        }
    }

    // Drop the oldest crashes, the newest few stay for the player.
    private static void prune(File folder) {
        File[] crashes = folder.listFiles((dir, name) -> name.startsWith("crash-") && name.endsWith(".txt"));
        if (crashes == null || crashes.length <= KEEP)
            return;
        Arrays.sort(crashes, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEEP; i < crashes.length; i++)
            crashes[i].delete();
    }

    private static File folder(Context context) {
        File folder = new File(context.getFilesDir(), FOLDER);
        folder.mkdirs();
        return folder;
    }

    private static boolean hasPath(String line) {
        return line.indexOf('/') >= 0 || line.indexOf('\\') >= 0;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    private static String fileStamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
    }
}
