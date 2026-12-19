// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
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
import android.widget.ScrollView;
import android.widget.TextView;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.diagnostics.DiagnosticsExporter;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.engine.MemoryPolicy;
import com.latchi.winpc.next.engine.QemuEngine;
import com.latchi.winpc.next.engine.VmService;
import com.latchi.winpc.next.engine.VmState;
import com.latchi.winpc.next.storage.DiskImporter;
import java.io.File;

/**
 * Fullscreen Activity hosting in-app Windows display, waiting status card, and diagnostic controls.
 * Connects to isolated VmService (:vm process), supports standalone ENGINE SELF TEST,
 * and surfaces real QEMU stderr and QMP status.
 */
public class VncActivity extends Activity {
    public static final String EXTRA_SELF_TEST = "extra_self_test";

    private VncView vncView;
    private LinearLayout waitingCard;
    private LinearLayout failureCard;
    private LinearLayout controlDrawer;
    private LinearLayout specialKeysBar;

    private TextView stepDisk;
    private TextView stepMem;
    private TextView stepEngine;
    private TextView stepConnect;
    private TextView stepFrame;
    private TextView failureReasonText;

    private boolean isDrawerOpen = false;
    private boolean isSpecialKeysOpen = false;
    private boolean isSelfTest = false;
    private String lastCapturedStderr = "";
    private String lastQmpVm = "UNKNOWN";
    private String lastQmpVnc = "UNKNOWN";

    private VmService boundService;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            if (service instanceof VmService.LocalBinder) {
                boundService = ((VmService.LocalBinder) service).getService();
                RuntimeLog.info("VNC_ACTIVITY", "Bound to VmService in :vm process.");
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            boundService = null;
            RuntimeLog.warn("VNC_ACTIVITY", "VmService process :vm died unexpectedly!");
            if (vncView != null) {
                vncView.cancelConnection("Engine process :vm terminated");
            }
            runOnUiThread(() -> {
                File stderrLog = new File(getFilesDir(), "diagnostics/qemu-stderr.log");
                String diskStderr = QemuEngine.readRecentStderr(stderrLog, 30);
                if (diskStderr.isEmpty()) {
                    File diagDir = new File(getFilesDir(), "diagnostics");
                    File[] files = diagDir.listFiles((d, fName) -> fName.startsWith("qemu-") && fName.endsWith("-stderr.log"));
                    if (files != null && files.length > 0) {
                        File latest = files[0];
                        for (File f : files) if (f.lastModified() > latest.lastModified()) latest = f;
                        diskStderr = QemuEngine.readRecentStderr(latest, 30);
                    }
                }
                if (!diskStderr.isEmpty()) lastCapturedStderr = diskStderr;
                showEngineExitDialog("PROCESS_EXIT", "Engine process :vm terminated."
                        + (!lastCapturedStderr.isEmpty() ? "\n\nStderr:\n" + lastCapturedStderr : ""));
            });
        }
    };

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !VmService.ACTION_VM_STATE.equals(intent.getAction())) return;
            String stateName = intent.getStringExtra(VmService.EXTRA_STATE);
            String errorMsg = intent.getStringExtra(VmService.EXTRA_ERROR);
            String stderr = intent.getStringExtra(VmService.EXTRA_STDERR);
            String qmpVm = intent.getStringExtra(VmService.EXTRA_QMP_STATUS);
            String qmpVnc = intent.getStringExtra(VmService.EXTRA_VNC_STATUS);

            if (stderr != null && !stderr.isEmpty()) lastCapturedStderr = stderr;
            if (qmpVm != null) lastQmpVm = qmpVm;
            if (qmpVnc != null) lastQmpVnc = qmpVnc;

            RuntimeLog.info("VNC_ACTIVITY_RECV", "State: " + stateName + (errorMsg != null ? " | " + errorMsg : ""));

            if (VmState.ERROR.name().equals(stateName) || VmState.STOPPED.name().equals(stateName)) {
                showEngineExitDialog(stateName, (errorMsg != null && !errorMsg.isEmpty()) ? errorMsg : stderr);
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

        isSelfTest = getIntent().getBooleanExtra(EXTRA_SELF_TEST, false);

        File disk = DiskImporter.getWorkingDisk(this);
        if (!isSelfTest && !disk.exists()) {
            finish();
            return;
        }

        // Register broadcast receiver for VM state updates
        IntentFilter filter = new IntentFilter(VmService.ACTION_VM_STATE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }

        // Launch and bind VmService in :vm process
        MemoryPolicy.Assessment mem = MemoryPolicy.assess(this);
        Intent serviceIntent = new Intent(this, VmService.class);
        if (isSelfTest) {
            serviceIntent.setAction(VmService.ACTION_START_SELF_TEST);
        } else {
            serviceIntent.setAction(VmService.ACTION_START_VM)
                    .putExtra(VmService.EXTRA_DISK_PATH, disk.getAbsolutePath())
                    .putExtra(VmService.EXTRA_RAM_MB, mem.recommendedRamMb)
                    .putExtra(VmService.EXTRA_CORES, mem.recommendedCores);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        // Root FrameLayout
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(13, 17, 23));

        // 1. In-app VNC SurfaceView
        vncView = new VncView(this);
        vncView.setStateListener(new VncView.StateListener() {
            @Override
            public void onStageChanged(String stage, String detail) {
                updateWaitingChecklist(stage, detail);
            }

            @Override
            public void onFirstFrameRendered() {
                runOnUiThread(() -> {
                    if (waitingCard != null) waitingCard.setVisibility(View.GONE);
                    if (failureCard != null) failureCard.setVisibility(View.GONE);
                });
            }

            @Override
            public void onConnectionFailed(String reason, Throwable cause) {
                runOnUiThread(() -> showConnectionFailureCard(reason));
            }

            @Override
            public void onDisconnected(String reason) {
                runOnUiThread(() -> showConnectionFailureCard("Disconnected: " + reason));
            }
        });

        root.addView(vncView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 2. Waiting Checklist Card Overlay
        waitingCard = buildWaitingCard();
        root.addView(waitingCard, buildCenteredOverlayParams());

        // 3. Failure Card Overlay (hidden initially)
        failureCard = buildFailureCard();
        root.addView(failureCard, buildCenteredOverlayParams());

        // 4. Floating gear button for control drawer
        Button gearBtn = new Button(this);
        gearBtn.setText("⚙");
        gearBtn.setTextSize(18);
        gearBtn.setTextColor(Color.WHITE);
        gearBtn.setBackgroundColor(Color.argb(180, 33, 38, 45));
        gearBtn.setOnClickListener(v -> toggleDrawer());

        FrameLayout.LayoutParams gearParams = new FrameLayout.LayoutParams(dp(48), dp(48));
        gearParams.gravity = Gravity.END | Gravity.TOP;
        gearParams.setMargins(0, dp(12), dp(12), 0);
        root.addView(gearBtn, gearParams);

        // 5. Slide-out Control Drawer
        controlDrawer = buildControlDrawer();
        root.addView(controlDrawer, buildDrawerParams());

        // 6. Horizontal Special Keys Bar
        specialKeysBar = buildSpecialKeysBar();
        root.addView(specialKeysBar, buildBottomBarParams());

        setContentView(root);
    }

    private LinearLayout buildWaitingCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(20);
        title.setTextColor(Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);

        TextView subtitle = new TextView(this);
        subtitle.setText(isSelfTest ? R.string.engine_self_test_title : R.string.waiting_boot_title);
        subtitle.setTextSize(14);
        subtitle.setTextColor(Color.rgb(139, 148, 158));
        subtitle.setPadding(0, dp(4), 0, dp(16));

        stepDisk = createCheckItem(isSelfTest ? "✓ وضع اختبار المحرك المستقل (بدون قرص)" : "✓ " + getString(R.string.waiting_step_disk), true);
        stepMem = createCheckItem("✓ " + getString(R.string.waiting_step_mem), true);
        stepEngine = createCheckItem("✓ " + getString(R.string.waiting_step_engine), true);
        stepConnect = createCheckItem("● " + getString(R.string.waiting_step_connect), false);
        stepConnect.setTextColor(Color.rgb(88, 166, 255));
        stepFrame = createCheckItem("○ " + getString(R.string.waiting_step_frame), false);

        Button diagBtn = new Button(this);
        diagBtn.setText(R.string.view_details);
        diagBtn.setBackgroundResource(R.drawable.btn_secondary);
        diagBtn.setTextColor(Color.rgb(201, 209, 217));
        diagBtn.setTextSize(13);
        diagBtn.setOnClickListener(v -> showDetailedDiagnosticsDialog());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        btnLp.setMargins(0, dp(16), 0, 0);
        diagBtn.setLayoutParams(btnLp);

        card.addView(title);
        card.addView(subtitle);
        card.addView(stepDisk);
        card.addView(stepMem);
        card.addView(stepEngine);
        card.addView(stepConnect);
        card.addView(stepFrame);
        card.addView(diagBtn);

        return card;
    }

    private LinearLayout buildFailureCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText(R.string.connection_failed_title);
        title.setTextSize(18);
        title.setTextColor(Color.rgb(248, 81, 73));
        title.setTypeface(null, android.graphics.Typeface.BOLD);

        failureReasonText = new TextView(this);
        failureReasonText.setText("");
        failureReasonText.setTextSize(13);
        failureReasonText.setTextColor(Color.rgb(201, 209, 217));
        failureReasonText.setPadding(0, dp(8), 0, dp(16));

        Button retryBtn = makeActionButton(getString(R.string.reconnect), R.drawable.btn_primary, Color.WHITE, v -> {
            failureCard.setVisibility(View.GONE);
            waitingCard.setVisibility(View.VISIBLE);
            vncView.startClient();
        });

        Button selfTestBtn = makeActionButton(getString(R.string.engine_self_test_btn), R.drawable.btn_secondary, Color.rgb(88, 166, 255), v -> {
            Intent st = new Intent(this, VncActivity.class).putExtra(EXTRA_SELF_TEST, true);
            startActivity(st);
            finish();
        });

        Button diagBtn = makeActionButton(getString(R.string.export_diagnostics), R.drawable.btn_secondary, Color.rgb(201, 209, 217), v -> {
            DiagnosticsExporter.export(this, "Failure: " + failureReasonText.getText() + "\nStderr:\n" + lastCapturedStderr);
        });

        Button backBtn = makeActionButton(getString(R.string.back_to_dashboard), R.drawable.btn_secondary, Color.rgb(139, 148, 158), v -> {
            finish();
        });

        card.addView(title);
        card.addView(failureReasonText);
        card.addView(retryBtn);
        card.addView(selfTestBtn);
        card.addView(diagBtn);
        card.addView(backBtn);

        return card;
    }

    private Button makeActionButton(String text, int bgRes, int textColor, View.OnClickListener cl) {
        Button b = new Button(this);
        b.setText(text);
        b.setBackgroundResource(bgRes);
        b.setTextColor(textColor);
        b.setTextSize(13);
        b.setOnClickListener(cl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        lp.setMargins(0, 0, 0, dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private TextView createCheckItem(String text, boolean done) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(13);
        v.setTextColor(done ? Color.rgb(46, 160, 67) : Color.rgb(139, 148, 158));
        v.setPadding(0, dp(2), 0, dp(2));
        return v;
    }

    private void updateWaitingChecklist(String stage, String detail) {
        runOnUiThread(() -> {
            if ("TCP_CONNECTED".equals(stage) || "RFB_GREETING_RECEIVED".equals(stage)) {
                stepConnect.setText("✓ " + getString(R.string.waiting_step_connect));
                stepConnect.setTextColor(Color.rgb(46, 160, 67));
                stepFrame.setText("● " + getString(R.string.waiting_step_frame));
                stepFrame.setTextColor(Color.rgb(88, 166, 255));
            } else if ("RFB_FIRST_FRAME_RECEIVED".equals(stage)) {
                stepFrame.setText("✓ " + getString(R.string.waiting_step_frame));
                stepFrame.setTextColor(Color.rgb(46, 160, 67));
            }
        });
    }

    private void showConnectionFailureCard(String reason) {
        if (waitingCard != null) waitingCard.setVisibility(View.GONE);
        if (failureCard != null) {
            String fullReason = reason;
            if (!lastCapturedStderr.isEmpty()) {
                fullReason += "\n\nQEMU Stderr:\n" + lastCapturedStderr;
            }
            failureReasonText.setText(fullReason);
            failureCard.setVisibility(View.VISIBLE);
        }
    }

    private LinearLayout buildControlDrawer() {
        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.argb(240, 22, 27, 34));
        drawer.setPadding(dp(16), dp(16), dp(16), dp(16));
        drawer.setVisibility(View.GONE);

        TextView drawerTitle = new TextView(this);
        drawerTitle.setText(R.string.control_center_title);
        drawerTitle.setTextColor(Color.WHITE);
        drawerTitle.setTextSize(16);
        drawerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        drawerTitle.setPadding(0, 0, 0, dp(12));
        drawer.addView(drawerTitle);

        drawer.addView(makeDrawerButton(getString(R.string.control_keyboard), v -> { toggleKeyboard(); toggleDrawer(); }));
        drawer.addView(makeDrawerButton(getString(R.string.control_special_keys), v -> { toggleSpecialKeys(); toggleDrawer(); }));
        drawer.addView(makeDrawerButton("Ctrl + Alt + Del", v -> { sendCtrlAltDel(); toggleDrawer(); }));
        drawer.addView(makeDrawerButton(getString(R.string.show_stderr), v -> { showStderrDialog(); toggleDrawer(); }));
        drawer.addView(makeDrawerButton(getString(R.string.reconnect), v -> { vncView.startClient(); toggleDrawer(); }));
        drawer.addView(makeDrawerButton(getString(R.string.engine_self_test_btn), v -> {
            startActivity(new Intent(this, VncActivity.class).putExtra(EXTRA_SELF_TEST, true));
            finish();
        }));
        drawer.addView(makeDrawerButton(getString(R.string.export_diagnostics), v -> {
            DiagnosticsExporter.export(this, "Stderr:\n" + lastCapturedStderr + "\nQMP VM: " + lastQmpVm + "\nQMP VNC: " + lastQmpVnc);
            toggleDrawer();
        }));

        Button powerBtn = makeDrawerButton(getString(R.string.shutdown_title), v -> { confirmShutdown(); toggleDrawer(); });
        powerBtn.setTextColor(Color.rgb(248, 81, 73));
        drawer.addView(powerBtn);

        drawer.addView(makeDrawerButton(getString(R.string.back_to_dashboard), v -> finish()));
        return drawer;
    }

    private Button makeDrawerButton(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.rgb(201, 209, 217));
        b.setBackgroundColor(Color.rgb(33, 38, 45));
        b.setTextSize(13);
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(6));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout buildSpecialKeysBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Color.argb(220, 13, 17, 23));
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setVisibility(View.GONE);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        addKeyButton(row, "ESC", 0xFF1B);
        addKeyButton(row, "TAB", 0xFF09);
        addKeyButton(row, "CTRL", 0xFFE3);
        addKeyButton(row, "ALT", 0xFFE9);
        addKeyButton(row, "WIN", 0xFFEB);
        addKeyButton(row, "DEL", 0xFFFF);
        addKeyButton(row, "ENTER", 0xFF0D);
        addKeyButton(row, "▲", 0xFF52);
        addKeyButton(row, "▼", 0xFF54);
        addKeyButton(row, "◀", 0xFF51);
        addKeyButton(row, "▶", 0xFF53);

        scroll.addView(row);
        bar.addView(scroll);
        return bar;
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

    private void showDetailedDiagnosticsDialog() {
        String info = "Engine State: " + (QemuEngine.isRunning() ? "RUNNING" : "STOPPED") + "\n"
                + "QMP VM Status: " + lastQmpVm + "\n"
                + "QMP VNC Status: " + lastQmpVnc + "\n"
                + "Engine Exit Code: " + QemuEngine.getLastExitCode() + "\n\n"
                + "Recent Engine Stderr:\n" + (lastCapturedStderr.isEmpty() ? "(No stderr logged yet)" : lastCapturedStderr);

        new AlertDialog.Builder(this)
                .setTitle("Diagnostic Summary")
                .setMessage(info)
                .setPositiveButton("OK", null)
                .setNeutralButton(R.string.export_diagnostics, (d, w) -> DiagnosticsExporter.export(this, info))
                .show();
    }

    private void showStderrDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.show_stderr)
                .setMessage(lastCapturedStderr.isEmpty() ? "No stderr output captured." : lastCapturedStderr)
                .setPositiveButton("OK", null)
                .show();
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
            vncView.sendKeysymDirect(0xFFE3, true);
            vncView.sendKeysymDirect(0xFFE9, true);
            vncView.sendKeysymDirect(0xFFFF, true);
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
        if (lastCapturedStderr.isEmpty()) {
            File stderrLog = new File(getFilesDir(), "diagnostics/qemu-stderr.log");
            lastCapturedStderr = QemuEngine.readRecentStderr(stderrLog, 30);
        }
        String message = (error != null && !error.isEmpty()) ? error : getString(R.string.engine_stopped_notice);

        new AlertDialog.Builder(this)
                .setTitle(R.string.vm_status_notice)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(R.string.back_to_dashboard, (d, w) -> finish())
                .setNeutralButton(R.string.export_diagnostics, (d, w) -> {
                    DiagnosticsExporter.export(this, "Exit State: " + state + "\nDetails: " + error + "\nStderr:\n" + lastCapturedStderr);
                })
                .show();
    }

    private FrameLayout.LayoutParams buildCenteredOverlayParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(340), FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        return lp;
    }

    private FrameLayout.LayoutParams buildDrawerParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(240), FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.END | Gravity.TOP;
        lp.setMargins(0, dp(64), dp(12), 0);
        return lp;
    }

    private FrameLayout.LayoutParams buildBottomBarParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        return lp;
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
        try { unregisterReceiver(stateReceiver); } catch (Throwable ignored) {}
        try { unbindService(serviceConnection); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
