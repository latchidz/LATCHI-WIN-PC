// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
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
import com.latchi.winpc.next.storage.DiskImporter;
import java.io.File;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * LATCHI WIN PC — next generation (fresh project, separate applicationId).
 * Integrated setup & boot launcher:
 * 1. Recognizes user's win10.qcow2 safely via SAF (header inspection, read-only).
 * 2. Prepares atomic working copy in app-private storage with real progress & speed.
 * 3. Launches in-app QEMU engine and fullscreen VNC display.
 */
public class MainActivity extends Activity {
    private static final int REQ_PICK_DISK = 42;
    private TextView status;
    private TextView detail;
    private ProgressBar progress;
    private ProgressBar copyProgressBar;
    private TextView copyStats;
    private Button pickBtn;
    private Button startBtn;
    private Button exportBtn;
    private Uri selectedDiskUri;
    private String lastDiagnosticReport = "";

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(13, 17, 23));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(d(28), d(28), d(28), d(28));

        TextView title = text("LATCHI WIN PC", 26, Color.WHITE, true);
        TextView sub = text(getString(R.string.app_tagline), 15, Color.rgb(139, 148, 158), false);
        sub.setPadding(0, d(10), 0, d(24));

        status = text(getString(R.string.status_no_disk), 16, Color.rgb(88, 166, 255), true);
        detail = text("", 14, Color.rgb(201, 209, 217), false);
        detail.setPadding(0, d(14), 0, d(20));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);

        copyProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        copyProgressBar.setVisibility(View.GONE);
        copyProgressBar.setMax(100);

        copyStats = text("", 13, Color.rgb(88, 166, 255), false);
        copyStats.setVisibility(View.GONE);
        copyStats.setPadding(0, d(6), 0, d(14));

        pickBtn = new Button(this);
        pickBtn.setText(R.string.pick_disk);
        pickBtn.setOnClickListener(v -> pickDisk());

        startBtn = new Button(this);
        startBtn.setText(R.string.start_windows);
        startBtn.setBackgroundColor(Color.rgb(46, 160, 67));
        startBtn.setTextColor(Color.WHITE);
        startBtn.setVisibility(View.GONE);
        startBtn.setOnClickListener(v -> startWindows());

        exportBtn = new Button(this);
        exportBtn.setText(R.string.export_diagnostics);
        exportBtn.setVisibility(View.GONE);
        exportBtn.setOnClickListener(v -> exportDiagnostics());

        root.addView(title);
        root.addView(sub);
        root.addView(status);
        root.addView(detail);
        root.addView(progress);
        root.addView(copyProgressBar);
        root.addView(copyStats);
        root.addView(startBtn);
        root.addView(pickBtn);
        root.addView(exportBtn);

        scroll.addView(root);
        setContentView(scroll);

        // Auto-detect if working disk is already prepared
        if (DiskImporter.isDiskReady(this)) {
            status.setText(R.string.inspection_done);
            status.setTextColor(Color.rgb(46, 160, 67));
            detail.setText(getString(R.string.disk_recognized) + "\n\n" + getString(R.string.original_preserved));
            startBtn.setVisibility(View.VISIBLE);
        }
    }

    private void pickDisk() {
        status.setText(R.string.inspecting_disk);
        status.setTextColor(Color.rgb(88, 166, 255));
        detail.setText("");
        progress.setVisibility(View.VISIBLE);
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, REQ_PICK_DISK);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_DISK || res != RESULT_OK || data == null || data.getData() == null) {
            progress.setVisibility(View.GONE);
            status.setText(R.string.status_no_disk);
            return;
        }
        selectedDiskUri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(selectedDiskUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { /* one-shot grant acceptable */ }

        status.setText(R.string.inspecting_disk);
        status.setTextColor(Color.rgb(88, 166, 255));
        detail.setText("");
        progress.setVisibility(View.VISIBLE);
        startBtn.setVisibility(View.GONE);
        exportBtn.setVisibility(View.GONE);

        new Thread(() -> {
            String outText;
            boolean success = false;
            StringBuilder diag = new StringBuilder();
            String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            diag.append("LATCHI WIN PC — Diagnostic Report\n");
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
                diag.append("Cluster Bits: ").append(h.clusterBits).append(" (64 KiB)\n");
                diag.append("L1 Size: ").append(h.l1Size).append(" entries\n");
                diag.append("Refcount Clusters: ").append(h.refcountTableClusters).append("\n");
                diag.append("Header Length: ").append(h.headerLength).append(" bytes\n");
                diag.append("Dirty Bit (unclean shutdown): ").append(h.dirty).append("\n");
                diag.append("Lazy Refcounts: ").append(h.lazyRefcounts).append("\n");
                diag.append("Snapshots: ").append(h.snapshots).append("\n");
                diag.append("Incompatible Features: 0x").append(Long.toHexString(h.incompatFeatures)).append("\n");
                diag.append("Compatible Features: 0x").append(Long.toHexString(h.compatFeatures)).append("\n");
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
                progress.setVisibility(View.GONE);
                status.setText(R.string.inspection_done);
                status.setTextColor(finalSuccess ? Color.rgb(46, 160, 67) : Color.rgb(248, 81, 73));
                detail.setText(finalOut);
                exportBtn.setVisibility(View.VISIBLE);
                if (finalSuccess) {
                    startBtn.setVisibility(View.VISIBLE);
                }
            });
        }, "qcow2-inspect").start();
    }

    private void startWindows() {
        if (DiskImporter.isDiskReady(this)) {
            launchVnc();
            return;
        }
        if (selectedDiskUri == null) {
            Toast.makeText(this, R.string.status_no_disk, Toast.LENGTH_SHORT).show();
            return;
        }

        // Start import and copy
        startBtn.setEnabled(false);
        pickBtn.setEnabled(false);
        copyProgressBar.setVisibility(View.VISIBLE);
        copyStats.setVisibility(View.VISIBLE);

        new Thread(() -> {
            try {
                DiskImporter.importFromSaf(this, selectedDiskUri, (copied, total, pct, speed) -> runOnUiThread(() -> {
                    String copiedStr = formatBytes(copied);
                    String totalStr = total > 0 ? formatBytes(total) : "?";
                    if (pct >= 0) {
                        copyProgressBar.setIndeterminate(false);
                        copyProgressBar.setProgress(pct);
                        copyStats.setText(getString(R.string.copying_disk, copiedStr, totalStr, pct, speed));
                    } else {
                        copyProgressBar.setIndeterminate(true);
                        copyStats.setText(getString(R.string.copying_indeterminate, copiedStr, speed));
                    }
                }));

                runOnUiThread(() -> {
                    copyProgressBar.setVisibility(View.GONE);
                    copyStats.setText(R.string.copy_complete);
                    launchVnc();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    copyProgressBar.setVisibility(View.GONE);
                    copyStats.setVisibility(View.GONE);
                    startBtn.setEnabled(true);
                    pickBtn.setEnabled(true);
                    status.setText(R.string.inspection_done);
                    status.setTextColor(Color.rgb(248, 81, 73));
                    detail.setText("Import error: " + e.getMessage());
                });
            }
        }, "disk-copy-worker").start();
    }

    private void launchVnc() {
        Intent intent = new Intent(this, VncActivity.class);
        startActivity(intent);
    }

    private void exportDiagnostics() {
        if (lastDiagnosticReport.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("LATCHI_WIN_PC_DIAGNOSTICS", lastDiagnosticReport));
            Toast.makeText(this, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show();
        }
        try {
            Intent share = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "LATCHI WIN PC Diagnostic Report")
                    .putExtra(Intent.EXTRA_TEXT, lastDiagnosticReport);
            startActivity(Intent.createChooser(share, getString(R.string.export_diagnostics)));
        } catch (Exception ignored) {}
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private TextView text(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD);
        return v;
    }

    private int d(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + .5f);
    }
}
