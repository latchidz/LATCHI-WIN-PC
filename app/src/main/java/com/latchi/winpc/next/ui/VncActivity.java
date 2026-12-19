// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.diagnostics.DiagnosticsExporter;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.engine.MemoryPolicy;
import com.latchi.winpc.next.engine.VmService;
import com.latchi.winpc.next.engine.VmState;
import com.latchi.winpc.next.storage.DiskImporter;
import java.io.File;

/**
 * Fullscreen Activity hosting the in-app Windows VNC display and input bridge.
 * Connects to the isolated VmService (:vm process).
 * Never crashes or disappears if QEMU stops: captures exit diagnostics and offers recovery options.
 */
public class VncActivity extends Activity {
    private VncView vncView;
    private LinearLayout controlDrawer;
    private LinearLayout specialKeysBar;
    private boolean isDrawerOpen = false;
    private boolean isSpecialKeysOpen = false;

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !VmService.ACTION_VM_STATE.equals(intent.getAction())) return;
            String stateName = intent.getStringExtra(VmService.EXTRA_STATE);
            String errorMsg = intent.getStringExtra(VmService.EXTRA_ERROR);

            RuntimeLog.info("VNC_ACTIVITY_RECV", "Received VM state: " + stateName + (errorMsg != null ? " | " + errorMsg : ""));

            if (VmState.ERROR.name().equals(stateName) || VmState.STOPPED.name().equals(stateName)) {
                showEngineExitDialog(stateName, errorMsg);
            }
        }
    };

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                             WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        File disk = DiskImporter.getWorkingDisk(this);
        if (!disk.exists()) {
            finish();
            return;
        }

        MemoryPolicy.Assessment mem = MemoryPolicy.assess(this);

        // Register broadcast receiver for VM state updates from :vm process
        IntentFilter filter = new IntentFilter(VmService.ACTION_VM_STATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }

        // Launch VmService in :vm process
        Intent serviceIntent = new Intent(this, VmService.class)
                .setAction(VmService.ACTION_START_VM)
                .putExtra(VmService.EXTRA_DISK_PATH, disk.getAbsolutePath())
                .putExtra(VmService.EXTRA_RAM_MB, mem.recommendedRamMb)
                .putExtra(VmService.EXTRA_CORES, mem.recommendedCores);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }

        // Layout construction
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        vncView = new VncView(this, 5901);
        vncView.setConnectionListener(new VncView.ConnectionListener() {
            @Override public void onConnected() {
                RuntimeLog.info("VNC_UI", "Display connected successfully to guest.");
            }
            @Override public void onDisconnected(String reason) {
                RuntimeLog.warn("VNC_UI", "Display disconnected: " + reason);
            }
        });
        root.addView(vncView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Floating handle button (opens control center)
        Button handleBtn = new Button(this);
        handleBtn.setText("⚙");
        handleBtn.setTextSize(18);
        handleBtn.setTextColor(Color.WHITE);
        handleBtn.setBackgroundColor(Color.argb(160, 33, 38, 45));
        handleBtn.setOnClickListener(v -> toggleDrawer());

        FrameLayout.LayoutParams handleParams = new FrameLayout.LayoutParams(
                dp(48), dp(48));
        handleParams.gravity = Gravity.END | Gravity.TOP;
        handleParams.setMargins(0, dp(12), dp(12), 0);
        root.addView(handleBtn, handleParams);

        // Slide-out Control Center Drawer
        controlDrawer = new LinearLayout(this);
        controlDrawer.setOrientation(LinearLayout.VERTICAL);
        controlDrawer.setBackgroundColor(Color.argb(230, 22, 27, 34));
        controlDrawer.setPadding(dp(16), dp(16), dp(16), dp(16));
        controlDrawer.setVisibility(View.GONE);

        TextView drawerTitle = new TextView(this);
        drawerTitle.setText(R.string.control_center_title);
        drawerTitle.setTextColor(Color.WHITE);
        drawerTitle.setTextSize(16);
        drawerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        drawerTitle.setPadding(0, 0, 0, dp(12));
        controlDrawer.addView(drawerTitle);

        Button kbdBtn = makeDrawerButton(getString(R.string.control_keyboard), v -> {
            toggleKeyboard();
            toggleDrawer();
        });
        Button keysBtn = makeDrawerButton(getString(R.string.control_special_keys), v -> {
            toggleSpecialKeys();
            toggleDrawer();
        });
        Button cadBtn = makeDrawerButton("Ctrl + Alt + Del", v -> {
            sendCtrlAltDel();
            toggleDrawer();
        });
        Button powerBtn = makeDrawerButton(getString(R.string.shutdown_title), v -> {
            confirmShutdown();
            toggleDrawer();
        });
        powerBtn.setTextColor(Color.rgb(248, 81, 73));

        Button backBtn = makeDrawerButton(getString(R.string.back_to_dashboard), v -> {
            finish();
        });

        controlDrawer.addView(kbdBtn);
        controlDrawer.addView(keysBtn);
        controlDrawer.addView(cadBtn);
        controlDrawer.addView(powerBtn);
        controlDrawer.addView(backBtn);

        FrameLayout.LayoutParams drawerParams = new FrameLayout.LayoutParams(
                dp(220), FrameLayout.LayoutParams.WRAP_CONTENT);
        drawerParams.gravity = Gravity.END | Gravity.TOP;
        drawerParams.setMargins(0, dp(64), dp(12), 0);
        root.addView(controlDrawer, drawerParams);

        // Horizontal Special Keys Bar (Esc, Tab, Ctrl, Alt, Win, Del, Enter, Arrows)
        specialKeysBar = new LinearLayout(this);
        specialKeysBar.setOrientation(LinearLayout.HORIZONTAL);
        specialKeysBar.setBackgroundColor(Color.argb(220, 13, 17, 23));
        specialKeysBar.setPadding(dp(8), dp(6), dp(8), dp(6));
        specialKeysBar.setVisibility(View.GONE);

        HorizontalScrollView keysScroll = new HorizontalScrollView(this);
        keysScroll.setFillViewport(true);

        LinearLayout keysRow = new LinearLayout(this);
        keysRow.setOrientation(LinearLayout.HORIZONTAL);

        addKeyButton(keysRow, "ESC", 0xFF1B);
        addKeyButton(keysRow, "TAB", 0xFF09);
        addKeyButton(keysRow, "CTRL", 0xFFE3);
        addKeyButton(keysRow, "ALT", 0xFFE9);
        addKeyButton(keysRow, "WIN", 0xFFEB);
        addKeyButton(keysRow, "DEL", 0xFFFF);
        addKeyButton(keysRow, "ENTER", 0xFF0D);
        addKeyButton(keysRow, "▲", 0xFF52);
        addKeyButton(keysRow, "▼", 0xFF54);
        addKeyButton(keysRow, "◀", 0xFF51);
        addKeyButton(keysRow, "▶", 0xFF53);

        keysScroll.addView(keysRow);
        specialKeysBar.addView(keysScroll);

        FrameLayout.LayoutParams keysParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        keysParams.gravity = Gravity.BOTTOM;
        root.addView(specialKeysBar, keysParams);

        setContentView(root);
    }

    private Button makeDrawerButton(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.rgb(201, 209, 217));
        b.setBackgroundColor(Color.rgb(33, 38, 45));
        b.setTextSize(14);
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private void addKeyButton(LinearLayout parent, String label, long keysym) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(48, 54, 61));
        b.setOnClickListener(v -> {
            if (vncView != null) {
                vncView.sendKeysymDirect(keysym, true);
                vncView.postDelayed(() -> vncView.sendKeysymDirect(keysym, false), 80);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        lp.setMargins(dp(4), 0, dp(4), 0);
        b.setLayoutParams(lp);
        parent.addView(b);
    }

    private void toggleDrawer() {
        isDrawerOpen = !isDrawerOpen;
        controlDrawer.setVisibility(isDrawerOpen ? View.VISIBLE : View.GONE);
    }

    private void toggleSpecialKeys() {
        isSpecialKeysOpen = !isSpecialKeysOpen;
        specialKeysBar.setVisibility(isSpecialKeysOpen ? View.VISIBLE : View.GONE);
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && vncView != null) {
            vncView.requestFocus();
            imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
        }
    }

    private void sendCtrlAltDel() {
        if (vncView == null) return;
        new Thread(() -> {
            vncView.sendKeysymDirect(0xFFE3, true); // Ctrl
            vncView.sendKeysymDirect(0xFFE9, true); // Alt
            vncView.sendKeysymDirect(0xFFFF, true); // Del
            try { Thread.sleep(100); } catch (Exception ignored) {}
            vncView.sendKeysymDirect(0xFFFF, false);
            vncView.sendKeysymDirect(0xFFE9, false);
            vncView.sendKeysymDirect(0xFFE3, false);
        }).start();
    }

    private void confirmShutdown() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.shutdown_title)
                .setMessage(R.string.shutdown_message)
                .setPositiveButton(R.string.shutdown_confirm, (dialog, which) -> {
                    Intent stopIntent = new Intent(this, VmService.class)
                            .setAction(VmService.ACTION_STOP_VM)
                            .putExtra(VmService.EXTRA_FORCE, false);
                    startService(stopIntent);
                    finish();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showEngineExitDialog(String state, String error) {
        if (isFinishing()) return;
        String message = (error != null && !error.isEmpty())
                ? error
                : getString(R.string.engine_stopped_notice);

        new AlertDialog.Builder(this)
                .setTitle(R.string.vm_status_notice)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(R.string.back_to_dashboard, (dialog, which) -> finish())
                .setNeutralButton(R.string.export_diagnostics, (dialog, which) -> {
                    DiagnosticsExporter.export(this, "VM State at exit: " + state + "\nDetails: " + error);
                })
                .show();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (isDrawerOpen) {
                toggleDrawer();
                return true;
            }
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

    @Override protected void onDestroy() {
        try {
            unregisterReceiver(stateReceiver);
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
