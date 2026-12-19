// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.diagnostics;

import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.widget.Toast;
import com.latchi.winpc.next.BuildConfig;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.engine.QemuEngine;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Assembles system metrics, disk properties, RuntimeLog entries, ApplicationExitInfo,
 * and disk-captured engine stderr into a shareable diagnostic bundle and clipboard text.
 */
public final class DiagnosticsExporter {
    private DiagnosticsExporter() {}

    public static String generateMarkdownReport(Context context, String diskReport) {
        StringBuilder sb = new StringBuilder();
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(new Date());

        sb.append("# LATCHI WIN PC — Diagnostic Audit Report\n\n");
        sb.append("**Generated:** ").append(time).append("\n");
        sb.append("**Application ID:** `").append(context.getPackageName()).append("`\n");
        sb.append("**Version:** `").append(BuildConfig.VERSION_NAME).append("` (Code: ").append(BuildConfig.VERSION_CODE).append(")\n");
        sb.append("**Commit Revision:** `").append(BuildConfig.SOURCE_REVISION).append("`\n\n");

        sb.append("## 1. Host Device Hardware & OS\n");
        sb.append("- **Device:** ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append(" (").append(Build.PRODUCT).append(")\n");
        sb.append("- **Board:** ").append(Build.BOARD).append(" / ").append(Build.HARDWARE).append("\n");
        sb.append("- **Android Version:** Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("- **Supported ABIs:** ");
        for (int i = 0; i < Build.SUPPORTED_ABIS.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(Build.SUPPORTED_ABIS[i]);
        }
        sb.append("\n");
        sb.append("- **Available Cores:** ").append(Runtime.getRuntime().availableProcessors()).append("\n\n");

        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("## 2. Memory Assessment\n");
            sb.append("- **Total Physical RAM:** ").append(mi.totalMem / (1024 * 1024)).append(" MB (").append(String.format(Locale.US, "%.1f GB", mi.totalMem / (1024.0 * 1024.0 * 1024.0))).append(")\n");
            sb.append("- **Available RAM:** ").append(mi.availMem / (1024 * 1024)).append(" MB\n");
            sb.append("- **Low Memory Condition:** ").append(mi.lowMemory).append(" (Threshold: ").append(mi.threshold / (1024 * 1024)).append(" MB)\n\n");
        }

        try {
            StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
            long freeBytes = stat.getAvailableBytes();
            long totalBytes = stat.getTotalBytes();
            sb.append("## 3. Storage Assessment\n");
            sb.append("- **Internal Private Free Space:** ").append(freeBytes / (1024 * 1024 * 1024)).append(" GiB (").append(freeBytes / (1024 * 1024)).append(" MiB)\n");
            sb.append("- **Internal Private Total Space:** ").append(totalBytes / (1024 * 1024 * 1024)).append(" GiB\n\n");
        } catch (Throwable ignored) {}

        sb.append("## 4. Disk Inspection Analysis\n");
        if (diskReport != null && !diskReport.isEmpty()) {
            sb.append("```\n").append(diskReport).append("\n```\n\n");
        } else {
            sb.append("_No disk selected or inspected yet._\n\n");
        }

        sb.append("## 5. Historical Process Exit Reasons (ApplicationExitInfo)\n");
        sb.append("```\n").append(ExitDiagnostics.collectSummary(context)).append("\n```\n\n");

        sb.append("## 6. Recent Engine Runtime Log (Tail 100 lines)\n");
        sb.append("```\n").append(RuntimeLog.dumpSummary(100)).append("\n```\n\n");

        sb.append("## 7. Direct Engine Stderr on Disk (diagnostics/qemu-stderr.log)\n");
        File diagDir = new File(context.getFilesDir(), "diagnostics");
        File standardStderr = new File(diagDir, "qemu-stderr.log");
        String stderrContent = QemuEngine.readRecentStderr(standardStderr, 60);
        if (stderrContent.isEmpty()) {
            // Also check for any qemu-<pid>-stderr.log
            File[] files = diagDir.listFiles((d, name) -> name.startsWith("qemu-") && name.endsWith("-stderr.log"));
            if (files != null && files.length > 0) {
                File latest = files[0];
                for (File f : files) {
                    if (f.lastModified() > latest.lastModified()) latest = f;
                }
                stderrContent = QemuEngine.readRecentStderr(latest, 60);
            }
        }
        if (!stderrContent.isEmpty()) {
            sb.append("```\n").append(stderrContent).append("\n```\n\n");
        } else {
            sb.append("_No stderr output captured on disk yet._\n\n");
        }

        return sb.toString();
    }

    public static void export(Context context, String diskReport) {
        String report = generateMarkdownReport(context, diskReport);

        // 1. Copy to clipboard
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("LATCHI_DIAGNOSTICS", report));
            Toast.makeText(context, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show();
        }

        // 2. Share via Android Sharesheet
        try {
            Intent share = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "LATCHI WIN PC Diagnostic Report")
                    .putExtra(Intent.EXTRA_TEXT, report);
            context.startActivity(Intent.createChooser(share, context.getString(R.string.export_diagnostics)));
        } catch (Throwable ignored) {}
    }
}
