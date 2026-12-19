// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.core.qmp.QmpProtocol;
import com.latchi.winpc.next.engine.QemuConfig;
import com.latchi.winpc.next.engine.QemuEngine;
import com.latchi.winpc.next.storage.DiskImporter;
import java.io.File;

/**
 * Fullscreen Activity hosting the in-app Windows VNC display and input bridge.
 * Launches QEMU engine with verified Termux-equivalent parameters and wires VNC internally.
 */
public class VncActivity extends Activity {
    private VncView vncView;
    private QemuConfig config;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                             WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        File disk = DiskImporter.getWorkingDisk(this);
        File qmpSock = new File(getFilesDir(), "qmp.sock");
        config = new QemuConfig(disk, 2048, 2, 5901, qmpSock);

        // Start QEMU engine in background
        QemuEngine.start(this, config, () -> runOnUiThread(this::finish));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        vncView = new VncView(this, config.vncPort);
        root.addView(vncView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Floating overlay controls
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(dp(12), dp(12), dp(12), dp(12));
        toolbar.setGravity(Gravity.END | Gravity.TOP);

        Button kbdBtn = new Button(this);
        kbdBtn.setText("⌨");
        kbdBtn.setTextSize(18);
        kbdBtn.setOnClickListener(v -> toggleKeyboard());

        Button powerBtn = new Button(this);
        powerBtn.setText("⏻");
        powerBtn.setTextSize(18);
        powerBtn.setTextColor(Color.RED);
        powerBtn.setOnClickListener(v -> confirmShutdown());

        toolbar.addView(kbdBtn);
        toolbar.addView(powerBtn);

        FrameLayout.LayoutParams tbParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        tbParams.gravity = Gravity.END | Gravity.TOP;
        root.addView(toolbar, tbParams);

        setContentView(root);
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && vncView != null) {
            vncView.requestFocus();
            imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
        }
    }

    private void confirmShutdown() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.shutdown_title)
                .setMessage(R.string.shutdown_message)
                .setPositiveButton(R.string.shutdown_confirm, (dialog, which) -> {
                    QemuEngine.stop();
                    finish();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            confirmShutdown();
            return true;
        }
        if (vncView != null) {
            vncView.sendKey(keyCode, true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (vncView != null) {
            vncView.sendKey(keyCode, false);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
