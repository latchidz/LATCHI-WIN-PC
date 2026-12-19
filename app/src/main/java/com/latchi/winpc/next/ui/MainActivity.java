// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.StatFs;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.core.qcow2.Qcow2;
import com.latchi.winpc.next.diagnostics.DiagnosticsExporter;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.engine.MemoryPolicy;
import com.latchi.winpc.next.storage.DiskImporter;
import java.io.File;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Modern Material 3 Virtualization Dashboard for LATCHI WIN PC.
 * Displays host device metrics, SAF disk selector with read-only guarantee,
 * standalone ENGINE_SELF_TEST launcher, real copy progress bar, and one-tap Windows 10 launcher.
 */
public class MainActivity extends Activity {
    private static final int REQ_PICK_DISK = 42;

    private TextView statusBadge;
    private TextView diskDetails;
    private ProgressBar copyProgressBar;
    private TextView copyStatsText;
    private Button pickDiskBtn;
    private Button startWindowsBtn;
    private Button resetDiskBtn;
    private Button exportDiagBtn;
    private LinearLayout progressCard;

    private Uri selectedDiskUri;
    private String lastDiagnosticReport = "";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(Color.rgb(13, 17, 23));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(28));

        // 1. App Header
        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);

        TextView tagline = new TextView(this);
        tagline.setText(R.string.app_tagline);
        tagline.setTextSize(14);
        tagline.setTextColor(Color.rgb(139, 148, 158));
        tagline.setPadding(0, dp(4), 0, dp(16));

        root.addView(title);
        root.addView(tagline);

        // 2. Standalone Engine Self-Test Card (Verification without guest disk)
        LinearLayout selfTestCard = createCard();
        TextView selfTestTitle = createCardTitle(getString(R.string.engine_self_test_title));
        TextView selfTestDesc = new TextView(this);
        selfTestDesc.setText(R.string.engine_self_test_desc);
        selfTestDesc.setTextSize(13);
        selfTestDesc.setTextColor(Color.rgb(139, 148, 158));
        selfTestDesc.setLineSpacing(dp(3), 1f);

        Button runSelfTestBtn = new Button(this);
        runSelfTestBtn.setText(R.string.engine_self_test_btn);
        runSelfTestBtn.setBackgroundResource(R.drawable.btn_secondary);
        runSelfTestBtn.setTextColor(Color.rgb(88, 166, 255));
        runSelfTestBtn.setTextSize(14);
        runSelfTestBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        runSelfTestBtn.setOnClickListener(v -> launchSelfTest());

        LinearLayout.LayoutParams stBtnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        stBtnParams.setMargins(0, dp(10), 0, 0);
        runSelfTestBtn.setLayoutParams(stBtnParams);

        selfTestCard.addView(selfTestTitle);
        selfTestCard.addView(selfTestDesc);
        selfTestCard.addView(runSelfTestBtn);
        root.addView(selfTestCard);

        // 3. Device Resources Card
        LinearLayout specsCard = createCard();
        TextView specsTitle = createCardTitle(getString(R.string.device_resources_title));

        MemoryPolicy.Assessment mem = MemoryPolicy.assess(this);
        String ramTotalStr = String.format(Locale.US, "%.1f GB", mem.totalBytes / (1024.0 * 1024.0 * 1024.0));
        String specsSummary = getString(R.string.device_specs_summary, "arm64-v8a", mem.recommendedCores, ramTotalStr);

        long freeBytes = 0;
        try {
            StatFs stat = new StatFs(getFilesDir().getAbsolutePath());
            freeBytes = stat.getAvailableBytes();
        } catch (Throwable ignored) {}
        String freeStorageStr = String.format(Locale.US, "%.1f GiB", freeBytes / (1024.0 * 1024.0 * 1024.0));
        String storageSummary = getString(R.string.device_storage_summary, freeStorageStr);
        String ramRecSummary = getString(R.string.recommended_ram_label, mem.recommendedRamMb);

        TextView specsBody = new TextView(this);
        specsBody.setText(specsSummary + "\n" + storageSummary + "\n" + ramRecSummary);
        specsBody.setTextSize(13);
        specsBody.setTextColor(Color.rgb(201, 209, 217));
        specsBody.setLineSpacing(dp(4), 1f);

        specsCard.addView(specsTitle);
        specsCard.addView(specsBody);
        root.addView(specsCard);

        // 4. Windows Disk Card
        LinearLayout diskCard = createCard();
        TextView diskTitle = createCardTitle(getString(R.string.pick_disk));

        statusBadge = new TextView(this);
        statusBadge.setText(R.string.status_no_disk);
        statusBadge.setTextSize(15);
        statusBadge.setTextColor(Color.rgb(88, 166, 255));
        statusBadge.setTypeface(null, android.graphics.Typeface.BOLD);
        statusBadge.setPadding(0, 0, 0, dp(8));

        diskDetails = new TextView(this);
        diskDetails.setText("");
        diskDetails.setTextSize(13);
        diskDetails.setTextColor(Color.rgb(139, 148, 158));
        diskDetails.setLineSpacing(dp(3), 1f);

        pickDiskBtn = new Button(this);
        pickDiskBtn.setText(R.string.pick_disk);
        pickDiskBtn.setBackgroundResource(R.drawable.btn_secondary);
        pickDiskBtn.setTextColor(Color.rgb(201, 209, 217));
        pickDiskBtn.setOnClickListener(v -> pickDisk());

        resetDiskBtn = new Button(this);
        resetDiskBtn.setText(R.string.reset_disk);
        resetDiskBtn.setBackgroundResource(R.drawable.btn_danger);
        resetDiskBtn.setTextColor(Color.rgb(248, 81, 73));
        resetDiskBtn.setVisibility(View.GONE);
        resetDiskBtn.setOnClickListener(v -> confirmResetDisk());

        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnParams.setMargins(0, dp(12), 0, 0);
        pickDiskBtn.setLayoutParams(btnParams);
        resetDiskBtn.setLayoutParams(btnParams);

        diskCard.addView(diskTitle);
        diskCard.addView(statusBadge);
        diskCard.addView(diskDetails);
        diskCard.addView(pickDiskBtn);
        diskCard.addView(resetDiskBtn);
        root.addView(diskCard);

        // 5. Progress Card (during import)
        progressCard = createCard();
        progressCard.setVisibility(View.GONE);

        TextView progressTitle = createCardTitle(getString(R.string.step_import));
        copyProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        copyProgressBar.setMax(100);

        copyStatsText = new TextView(this);
        copyStatsText.setTextSize(13);
        copyStatsText.setTextColor(Color.rgb(88, 166, 255));
        copyStatsText.setPadding(0, dp(8), 0, 0);

        progressCard.addView(progressTitle);
        progressCard.addView(copyProgressBar);
        progressCard.addView(copyStatsText);
        root.addView(progressCard);

        // 6. Primary Start Windows Button
        startWindowsBtn = new Button(this);
        startWindowsBtn.setText(R.string.start_windows);
        startWindowsBtn.setBackgroundResource(R.drawable.btn_primary);
        startWindowsBtn.setTextColor(Color.WHITE);
        startWindowsBtn.setTextSize(16);
        startWindowsBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        startWindowsBtn.setVisibility(View.GONE);
        startWindowsBtn.setOnClickListener(v -> startWindows());

        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        startParams.setMargins(0, dp(16), 0, dp(12));
        startWindowsBtn.setLayoutParams(startParams);
        root.addView(startWindowsBtn);

        // 7. Export Diagnostics Button
        exportDiagBtn = new Button(this);
        exportDiagBtn.setText(R.string.export_diagnostics);
        exportDiagBtn.setBackgroundResource(R.drawable.btn_secondary);
        exportDiagBtn.setTextColor(Color.rgb(139, 148, 158));
        exportDiagBtn.setOnClickListener(v -> DiagnosticsExporter.export(this, lastDiagnosticReport));

        LinearLayout.LayoutParams exportParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        exportParams.setMargins(0, 0, 0, dp(16));
        exportDiagBtn.setLayoutParams(exportParams);
        root.addView(exportDiagBtn);

        scrollView.addView(root);
        setContentView(scrollView);

        // Auto-check if disk is already ready
        checkReadyDiskState();
    }

    private void checkReadyDiskState() {
        if (DiskImporter.isDiskReady(this)) {
            statusBadge.setText(R.string.disk_recognized);
            statusBadge.setTextColor(Color.rgb(46, 160, 67));
            diskDetails.setText(getString(R.string.original_preserved));
            startWindowsBtn.setVisibility(View.VISIBLE);
            resetDiskBtn.setVisibility(View.VISIBLE);
        }
    }

    private void launchSelfTest() {
        Intent i = new Intent(this, VncActivity.class);
        i.putExtra(VncActivity.EXTRA_SELF_TEST, true);
        startActivity(i);
    }

    private void pickDisk() {
        statusBadge.setText(R.string.inspecting_disk);
        statusBadge.setTextColor(Color.rgb(88, 166, 255));
        diskDetails.setText("");

        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        startActivityForResult(i, REQ_PICK_DISK);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_DISK || res != RESULT_OK || data == null || data.getData() == null) {
            if (!DiskImporter.isDiskReady(this)) {
                statusBadge.setText(R.string.status_no_disk);
            }
            return;
        }

        selectedDiskUri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(selectedDiskUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {}

        statusBadge.setText(R.string.inspecting_disk);
        statusBadge.setTextColor(Color.rgb(88, 166, 255));
        diskDetails.setText("");
        startWindowsBtn.setVisibility(View.GONE);

        new Thread(() -> {
            String outText;
            boolean success = false;
            StringBuilder diag = new StringBuilder();
            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            diag.append("LATCHI WIN PC — Inspection Report\n");
            diag.append("Time: ").append(timestamp).append("\n");
            diag.append("File URI: ").append(selectedDiskUri.toString()).append("\n\n");

            try (InputStream in = getContentResolver().openInputStream(selectedDiskUri)) {
                if (in == null) throw new java.io.IOException("CANNOT_OPEN_URI_STREAM");
                Qcow2.Header h = Qcow2.inspectHeader(in);
                success = true;

                String dirtySymbol = h.dirty ? "⚠" : "✓";
                String lazySymbol = h.lazyRefcounts ? "✓" : "—";
                long virtualGiB = (h.virtualBytes + (1L << 30) - 1) / (1L << 30);

                outText = getString(R.string.disk_recognized) + "\n\n"
                        + getString(R.string.disk_detail, h.version, virtualGiB, dirtySymbol, lazySymbol, h.snapshots, h.headerLength)
                        + "\n\n" + getString(R.string.original_preserved);

                diag.append("STATUS: DISK_RECOGNIZED_SUCCESS\n");
                diag.append("Format Version: QCOW2 v").append(h.version).append("\n");
                diag.append("Virtual Bytes: ").append(h.virtualBytes).append(" (").append(virtualGiB).append(" GiB)\n");
                diag.append("Header Length: ").append(h.headerLength).append(" bytes\n");
                diag.append("Dirty Bit: ").append(h.dirty).append("\n");
                diag.append("Lazy Refcounts: ").append(h.lazyRefcounts).append("\n");
                diag.append("Snapshots: ").append(h.snapshots).append("\n");
            } catch (Exception e) {
                String errorMsg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                outText = getString(R.string.disk_rejected, errorMsg);

                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                diag.append("STATUS: DISK_REJECTED\n");
                diag.append("Error: ").append(errorMsg).append("\n\n");
                diag.append("Stacktrace:\n").append(sw.toString());
            }

            lastDiagnosticReport = diag.toString();
            final String finalOut = outText;
            final boolean finalSuccess = success;

            runOnUiThread(() -> {
                statusBadge.setText(finalSuccess ? R.string.inspection_done : R.string.status_no_disk);
                statusBadge.setTextColor(finalSuccess ? Color.rgb(46, 160, 67) : Color.rgb(248, 81, 73));
                diskDetails.setText(finalOut);
                if (finalSuccess) {
                    startWindowsBtn.setVisibility(View.VISIBLE);
                }
            });
        }, "disk-inspect-worker").start();
    }

    private void startWindows() {
        if (DiskImporter.isDiskReady(this)) {
            launchVncActivity();
            return;
        }

        if (selectedDiskUri == null) {
            Toast.makeText(this, R.string.status_no_disk, Toast.LENGTH_SHORT).show();
            return;
        }

        startWindowsBtn.setEnabled(false);
        pickDiskBtn.setEnabled(false);
        progressCard.setVisibility(View.VISIBLE);

        new Thread(() -> {
            try {
                DiskImporter.importFromSaf(this, selectedDiskUri, (copied, total, pct, speed) -> runOnUiThread(() -> {
                    String copiedStr = formatBytes(copied);
                    String totalStr = total > 0 ? formatBytes(total) : "?";
                    if (pct >= 0) {
                        copyProgressBar.setIndeterminate(false);
                        copyProgressBar.setProgress(pct);
                        copyStatsText.setText(getString(R.string.copying_disk, copiedStr, totalStr, pct, speed));
                    } else {
                        copyProgressBar.setIndeterminate(true);
                        copyStatsText.setText(getString(R.string.copying_indeterminate, copiedStr, speed));
                    }
                }));

                runOnUiThread(() -> {
                    progressCard.setVisibility(View.GONE);
                    startWindowsBtn.setEnabled(true);
                    pickDiskBtn.setEnabled(true);
                    resetDiskBtn.setVisibility(View.VISIBLE);
                    statusBadge.setText(R.string.disk_recognized);
                    statusBadge.setTextColor(Color.rgb(46, 160, 67));
                    launchVncActivity();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    progressCard.setVisibility(View.GONE);
                    startWindowsBtn.setEnabled(true);
                    pickDiskBtn.setEnabled(true);
                    statusBadge.setText(R.string.inspection_done);
                    statusBadge.setTextColor(Color.rgb(248, 81, 73));
                    diskDetails.setText("Import Error: " + e.getMessage());
                });
            }
        }, "disk-import-worker").start();
    }

    private void launchVncActivity() {
        Intent i = new Intent(this, VncActivity.class);
        startActivity(i);
    }

    private void confirmResetDisk() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.reset_disk)
                .setMessage(R.string.reset_disk_confirm)
                .setPositiveButton(R.string.reset_disk_action, (dialog, which) -> {
                    DiskImporter.resetWorkingDisk(this);
                    statusBadge.setText(R.string.status_no_disk);
                    statusBadge.setTextColor(Color.rgb(88, 166, 255));
                    diskDetails.setText("");
                    startWindowsBtn.setVisibility(View.GONE);
                    resetDiskBtn.setVisibility(View.GONE);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(14));
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createCardTitle(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(15);
        v.setTextColor(Color.WHITE);
        v.setTypeface(null, android.graphics.Typeface.BOLD);
        v.setPadding(0, 0, 0, dp(8));
        return v;
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
