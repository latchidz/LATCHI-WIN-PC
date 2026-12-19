// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.diagnostics;

import android.content.Context;
import android.os.Process;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Thread-safe, persistent runtime logger writing to app-private diagnostics storage.
 * Records all state transitions, memory assessments, engine commands, and exit causes.
 */
public final class RuntimeLog {
    private static final String TAG = "RuntimeLog";
    private static final Object LOCK = new Object();
    private static final long MAX_LOG_SIZE = 2 * 1024 * 1024; // 2 MB rollover threshold
    private static File logFile;
    private static File latestFile;

    private RuntimeLog() {}

    public static void init(Context context) {
        synchronized (LOCK) {
            if (logFile != null) return;
            try {
                File dir = new File(context.getFilesDir(), "diagnostics");
                if (!dir.exists()) dir.mkdirs();
                logFile = new File(dir, "runtime-" + Process.myPid() + ".log");
                latestFile = new File(dir, "latest.log");
            } catch (Throwable t) {
                Log.e(TAG, "Failed to initialize RuntimeLog directory", t);
            }
        }
    }

    public static void write(String stage, String severity, String message, String details) {
        int pid = Process.myPid();
        long tid = Thread.currentThread().getId();
        String iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date());
        String entry = String.format(Locale.US, "[%s] [PID:%d:TID:%d] [%s] [%s] %s%s\n",
                iso, pid, tid, stage, severity, message,
                (details != null && !details.isEmpty()) ? " | " + details : "");

        Log.i(TAG, entry.trim());

        synchronized (LOCK) {
            if (logFile == null) return;
            try {
                if (logFile.length() > MAX_LOG_SIZE) {
                    File old = new File(logFile.getParentFile(), logFile.getName() + ".1");
                    if (old.exists()) old.delete();
                    logFile.renameTo(old);
                }
                try (FileOutputStream out = new FileOutputStream(logFile, true)) {
                    out.write(entry.getBytes(StandardCharsets.UTF_8));
                    out.getFD().sync();
                }
                try (FileOutputStream out = new FileOutputStream(latestFile, false)) {
                    out.write(entry.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void info(String stage, String message) {
        write(stage, "INFO", message, "");
    }

    public static void warn(String stage, String message) {
        write(stage, "WARN", message, "");
    }

    public static void error(String stage, String message, Throwable t) {
        String details = "";
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            details = sw.toString();
        }
        write(stage, "ERROR", message, details);
    }

    public static File getLogFile() {
        synchronized (LOCK) {
            return logFile;
        }
    }

    public static File getLatestFile() {
        synchronized (LOCK) {
            return latestFile;
        }
    }

    public static List<String> readRecentLines(int maxLines) {
        List<String> lines = new ArrayList<>();
        synchronized (LOCK) {
            File target = (logFile != null && logFile.exists()) ? logFile : latestFile;
            if (target == null || !target.exists()) return lines;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    lines.add(line);
                    if (lines.size() > maxLines * 2) {
                        lines.subList(0, maxLines).clear();
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (lines.size() > maxLines) {
            return new ArrayList<>(lines.subList(lines.size() - maxLines, lines.size()));
        }
        return lines;
    }

    public static String dumpSummary(int maxLines) {
        List<String> lines = readRecentLines(maxLines);
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append("\n");
        return sb.toString();
    }
}
