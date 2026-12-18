// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.latchi.winpc.next.core.qcow2.Qcow2;
import java.io.InputStream;
import com.latchi.winpc.next.R;

/**
 * LATCHI WIN PC — next generation (fresh project, separate applicationId).
 * Phase A milestone: first-run disk recognition — the user picks the ready
 * win10.qcow2 via SAF, we parse its header (content-based, not extension) and
 * report honestly. Engine/VNC/session/display land in the next phases; nothing
 * here pretends to run Windows yet.
 */
public class MainActivity extends Activity {
    private static final int REQ_PICK_DISK = 42;
    private TextView status;
    private TextView detail;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(d(28), d(28), d(28), d(28));
        root.setBackgroundColor(Color.rgb(13, 17, 23));

        TextView title = text("LATCHI WIN PC", 26, Color.WHITE, true);
        TextView sub = text(getString(R.string.app_tagline), 15, Color.rgb(139, 148, 158), false);
        sub.setPadding(0, d(10), 0, d(30));
        status = text(getString(R.string.status_no_disk), 16, Color.rgb(88, 166, 255), true);
        detail = text("", 14, Color.rgb(201, 209, 217), false);
        detail.setPadding(0, d(14), 0, d(24));
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        Button pick = new Button(this);
        pick.setText(R.string.pick_disk);
        pick.setOnClickListener(v -> pickDisk());

        root.addView(title); root.addView(sub); root.addView(status); root.addView(detail);
        root.addView(progress); root.addView(pick);
        setContentView(root);
    }

    private void pickDisk() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i, REQ_PICK_DISK);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK_DISK || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { /* one-shot grant is acceptable for inspection */ }
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String out;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Qcow2.Header h = Qcow2.inspectHeader(in);
                out = getString(R.string.disk_recognized) + "\n" + getString(R.string.disk_detail,
                        h.virtualBytes / (1 << 30), h.dirty ? "⚠" : "✓", h.lazyRefcounts ? "✓" : "—", h.snapshots);
            } catch (Exception e) {
                String m = e.getMessage() == null ? "IMAGE_NOT_QCOW2" : e.getMessage();
                out = getString(R.string.disk_rejected, m.replaceAll("[^A-Z0-9_:].*$", ""));
            }
            final String result = out;
            runOnUiThread(() -> { progress.setVisibility(View.GONE); status.setText(R.string.inspection_done); detail.setText(result); });
        }, "qcow2-inspect").start();
    }

    private TextView text(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(sp); v.setTextColor(color);
        if (bold) v.setTypeface(null, android.graphics.Typeface.BOLD);
        return v;
    }

    private int d(int dp) { return (int) (dp * getResources().getDisplayMetrics().density + .5f); }
}
