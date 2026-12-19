// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.diagnostics;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Uses Android 11+ ApplicationExitInfo API to capture historical process exit reasons
 * (native crashes, SIGSEGV, low memory killer, exit self, etc.) and write clean text to RuntimeLog.
 * Binary Protobuf tombstone traces from getTraceInputStream() are strictly written to separate .pb
 * files under diagnostics/tombstone-<pid>.pb and NEVER dumped as raw text into logs.
 */
public final class ExitDiagnostics {
    private ExitDiagnostics() {}

    public static void collect(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5);
            if (list == null || list.isEmpty()) return;

            for (ApplicationExitInfo info : list) {
                String reasonStr = reasonToString(info.getReason());
                String timestamp = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date(info.getTimestamp()));
                String desc = info.getDescription();
                int status = info.getStatus();
                int pid = info.getPid();

                String traceSummary = "none";
                try {
                    InputStream traceIn = info.getTraceInputStream();
                    if (traceIn != null) {
                        File diagDir = new File(context.getFilesDir(), "diagnostics");
                        if (!diagDir.exists()) diagDir.mkdirs();
                        File pbFile = new File(diagDir, "tombstone-" + pid + ".pb");
                        try (FileOutputStream fos = new FileOutputStream(pbFile)) {
                            byte[] buf = new byte[4096];
                            int r;
                            long total = 0;
                            while ((r = traceIn.read(buf)) != -1) {
                                fos.write(buf, 0, r);
                                total += r;
                            }
                            fos.getFD().sync();
                            traceSummary = "Saved binary tombstone to diagnostics/" + pbFile.getName() + " (" + total + " bytes)";
                        }
                    }
                } catch (Throwable t) {
                    traceSummary = "Trace extraction error: " + t.getMessage();
                }

                String details = String.format(Locale.US,
                        "PID: %d, Reason: %s, Status: %d, Description: %s, Time: %s, Trace: %s",
                        pid, reasonStr, status, desc != null ? desc : "none", timestamp, traceSummary);

                RuntimeLog.write("EXIT_DIAGNOSTICS",
                        info.getReason() == ApplicationExitInfo.REASON_EXIT_SELF ? "INFO" : "WARN",
                        "Historical process exit captured: " + reasonStr, details);
            }
        } catch (Throwable t) {
            RuntimeLog.error("EXIT_DIAGNOSTICS", "Failed to query historical exit reasons", t);
        }
    }

    public static String collectSummary(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "ApplicationExitInfo API requires Android 11 (API 30) or higher.";
        }
        StringBuilder sb = new StringBuilder();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return "ActivityManager unavailable.";
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 5);
            if (list == null || list.isEmpty()) return "No historical exit records found.";

            for (ApplicationExitInfo info : list) {
                sb.append(String.format(Locale.US,
                        "- Process: %s (PID: %d)\n  Reason: %s (Code: %d, Status: %d)\n  Importance: %d\n  Time: %s\n  Description: %s\n\n",
                        info.getProcessName(), info.getPid(),
                        reasonToString(info.getReason()), info.getReason(), info.getStatus(),
                        info.getImportance(),
                        new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(info.getTimestamp())),
                        info.getDescription() != null ? info.getDescription() : "N/A"));
            }
        } catch (Throwable t) {
            sb.append("Error querying exit info: ").append(t.getMessage());
        }
        return sb.toString().trim();
    }

    public static String reasonToString(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_EXIT_SELF: return "REASON_EXIT_SELF";
            case ApplicationExitInfo.REASON_SIGNALED: return "REASON_SIGNALED";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "REASON_LOW_MEMORY";
            case ApplicationExitInfo.REASON_CRASH: return "REASON_CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "REASON_CRASH_NATIVE";
            case ApplicationExitInfo.REASON_ANR: return "REASON_ANR";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "REASON_INITIALIZATION_FAILURE";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "REASON_PERMISSION_CHANGE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "REASON_EXCESSIVE_RESOURCE_USAGE";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "REASON_USER_REQUESTED";
            case ApplicationExitInfo.REASON_USER_STOPPED: return "REASON_USER_STOPPED";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "REASON_DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER: return "REASON_OTHER";
            default: return "UNKNOWN_REASON_" + reason;
        }
    }
}
