// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.core.qmp.QmpProtocol;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.ui.VncActivity;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Isolated Foreground Service running in android:process=":vm".
 * Decouples the QEMU engine runtime from the main UI process.
 * Supervises QEMU execution, monitors QMP status and query-vnc, and redirects stderr.
 */
public class VmService extends Service {
    private static final String TAG = "LATCHI_VMSERVICE";

    public static final String ACTION_START_VM = "com.latchi.winpc.next.action.START_VM";
    public static final String ACTION_START_SELF_TEST = "com.latchi.winpc.next.action.START_SELF_TEST";
    public static final String ACTION_STOP_VM = "com.latchi.winpc.next.action.STOP_VM";
    public static final String ACTION_VM_STATE = "com.latchi.winpc.next.action.VM_STATE";

    public static final String EXTRA_DISK_PATH = "extra_disk_path";
    public static final String EXTRA_RAM_MB = "extra_ram_mb";
    public static final String EXTRA_CORES = "extra_cores";
    public static final String EXTRA_FORCE = "extra_force";
    public static final String EXTRA_STATE = "extra_state";
    public static final String EXTRA_ERROR = "extra_error";
    public static final String EXTRA_STDERR = "extra_stderr";
    public static final String EXTRA_QMP_STATUS = "extra_qmp_status";
    public static final String EXTRA_VNC_STATUS = "extra_vnc_status";
    public static final String EXTRA_SELF_TEST = "extra_self_test";

    private static final String CHANNEL_ID = "latchi_vm_runtime";
    private static final int NOTIFICATION_ID = 3101;

    private final ExecutorService qmpMonitorExecutor = Executors.newSingleThreadExecutor();
    private VmState currentState = VmState.IDLE;
    private String lastError = "";
    private String qmpVmStatus = "UNKNOWN";
    private String qmpVncStatus = "UNKNOWN";
    private QemuConfig activeConfig;
    private final IBinder binder = new LocalBinder();

    public class LocalBinder extends Binder {
        public VmService getService() {
            return VmService.this;
        }
    }

    public VmState getCurrentState() { return currentState; }
    public String getLastError() { return lastError; }
    public String getQmpVmStatus() { return qmpVmStatus; }
    public String getQmpVncStatus() { return qmpVncStatus; }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "VmService created in process: " + getPackageName() + ":vm");
        RuntimeLog.info("VM_SERVICE", "VmService created in process: " + getPackageName() + ":vm");
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        if (ACTION_START_VM.equals(action)) {
            String diskPath = intent.getStringExtra(EXTRA_DISK_PATH);
            int ramMb = intent.getIntExtra(EXTRA_RAM_MB, MemoryPolicy.DEFAULT_RAM_MB);
            int cores = intent.getIntExtra(EXTRA_CORES, 2);
            startVirtualMachine(diskPath, ramMb, cores, false);
        } else if (ACTION_START_SELF_TEST.equals(action)) {
            startVirtualMachine(null, 256, 1, true);
        } else if (ACTION_STOP_VM.equals(action)) {
            boolean force = intent.getBooleanExtra(EXTRA_FORCE, false);
            stopVirtualMachine(force);
        }

        return START_NOT_STICKY;
    }

    private void startVirtualMachine(String diskPath, int ramMb, int cores, boolean selfTest) {
        if (currentState.isRunning()) {
            RuntimeLog.warn("VM_SERVICE", "startVirtualMachine ignored: already running.");
            broadcastState(currentState, null);
            return;
        }

        File qmpSock = new File(getFilesDir(), "qmp.sock");
        if (qmpSock.exists()) qmpSock.delete();

        if (selfTest) {
            activeConfig = QemuConfig.createSelfTest(qmpSock);
            RuntimeLog.info("VM_SERVICE", "Starting ENGINE SELF TEST (TCG, 256MB, SeaBIOS only)...");
        } else {
            File diskFile = new File(diskPath);
            if (!diskFile.exists() || diskFile.length() <= 0) {
                transitionState(VmState.ERROR, "Disk file missing or unreadable: " + diskPath);
                return;
            }
            activeConfig = new QemuConfig(diskFile, ramMb, cores, VncEndpoint.PORT, qmpSock);
            RuntimeLog.info("VM_SERVICE", "Starting Windows 10 VM with disk: " + diskFile.getAbsolutePath());
        }

        transitionState(VmState.PREPARING_ENGINE, null);
        promoteToForeground();

        transitionState(VmState.STARTING_QEMU, null);
        QemuEngine.start(this, activeConfig, () -> {
            Log.i(TAG, "QemuEngine exited. Final code: " + QemuEngine.getLastExitCode());
            String stderr = QemuEngine.getLastStderr();
            if (QemuEngine.getLastExitCode() != 0 && !stderr.isEmpty()) {
                transitionState(VmState.ERROR, "Engine exited unexpectedly: " + stderr);
            } else {
                transitionState(VmState.STOPPED, null);
            }
            stopForeground(true);
            stopSelf();
        });

        // Start asynchronous QMP socket monitor
        qmpMonitorExecutor.submit(this::monitorQmpStatus);

        transitionState(VmState.CONNECTING_DISPLAY, null);
    }

    private void monitorQmpStatus() {
        File qmpSock = (activeConfig != null) ? activeConfig.qmpSocketFile : null;
        if (qmpSock == null) return;

        long deadline = SystemClock.elapsedRealtime() + 15000;
        LocalSocket sock = null;

        while (SystemClock.elapsedRealtime() < deadline && currentState.isRunning()) {
            if (qmpSock.exists()) {
                try {
                    sock = new LocalSocket();
                    sock.connect(new LocalSocketAddress(qmpSock.getAbsolutePath(), LocalSocketAddress.Namespace.FILESYSTEM));
                    sock.setSoTimeout(2000);
                    Log.i(TAG, "QMP_CONNECTED to " + qmpSock.getAbsolutePath());
                    RuntimeLog.info("QMP", "Connected to QMP unix socket successfully.");
                    break;
                } catch (Throwable t) {
                    try { if (sock != null) sock.close(); } catch (Exception ignored) {}
                    sock = null;
                }
            }
            try { Thread.sleep(300); } catch (InterruptedException ie) { return; }
        }

        if (sock == null || !sock.isConnected()) {
            Log.w(TAG, "QMP_CONNECT_TIMEOUT: socket did not appear within deadline");
            RuntimeLog.warn("QMP", "QMP socket connection timed out.");
            return;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
             OutputStream os = sock.getOutputStream()) {

            // 1. Read greeting
            String greetingLine = reader.readLine();
            if (greetingLine != null) {
                JSONObject version = QmpProtocol.readGreeting(greetingLine);
                Log.i(TAG, "QMP_GREETING_OK: " + version);
                RuntimeLog.info("QMP", "Greeting received: " + version.toString());
            }

            // 2. Capabilities handshake
            os.write((QmpProtocol.capabilitiesHandshake() + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            String capResp = reader.readLine();
            Log.i(TAG, "QMP_CAPABILITIES_RESP: " + capResp);

            // 3. Query VM status
            os.write((QmpProtocol.execute("query-status") + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            String statusResp = reader.readLine();
            Object statusObj = QmpProtocol.parseResponse(statusResp, null);
            qmpVmStatus = (statusObj != null) ? statusObj.toString() : "UNKNOWN";
            Log.i(TAG, "QMP_VM_STATUS: " + qmpVmStatus);
            RuntimeLog.info("QMP", "VM Status: " + qmpVmStatus);

            // 4. Query VNC status
            os.write((QmpProtocol.execute("query-vnc") + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            String vncResp = reader.readLine();
            Object vncObj = QmpProtocol.parseResponse(vncResp, null);
            qmpVncStatus = (vncObj != null) ? vncObj.toString() : "UNKNOWN";
            Log.i(TAG, "QMP_VNC_STATUS: " + qmpVncStatus);
            RuntimeLog.info("QMP", "VNC Status: " + qmpVncStatus);

            // Notify UI of confirmed engine state
            broadcastState(currentState, null);

        } catch (Throwable t) {
            Log.w(TAG, "QMP_MONITOR_ERROR: " + t.getMessage());
            RuntimeLog.warn("QMP", "QMP query error: " + t.getMessage());
        } finally {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private void stopVirtualMachine(boolean force) {
        transitionState(VmState.SHUTTING_DOWN, null);
        new Thread(() -> {
            boolean cleanPowerdown = false;
            if (!force && activeConfig != null && activeConfig.qmpSocketFile != null && activeConfig.qmpSocketFile.exists()) {
                cleanPowerdown = attemptQmpPowerdown(activeConfig.qmpSocketFile);
            }
            if (!cleanPowerdown || force) {
                QemuEngine.stop();
            }
            transitionState(VmState.STOPPED, null);
            stopForeground(true);
            stopSelf();
        }, "vm-shutdown-worker").start();
    }

    private boolean attemptQmpPowerdown(File qmpSocket) {
        try {
            Log.i(TAG, "QMP_SHUTDOWN: Sending system_powerdown...");
            LocalSocket sock = new LocalSocket();
            sock.connect(new LocalSocketAddress(qmpSocket.getAbsolutePath(), LocalSocketAddress.Namespace.FILESYSTEM));
            sock.setSoTimeout(2000);

            try (BufferedReader r = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
                 OutputStream os = sock.getOutputStream()) {
                r.readLine(); // Greeting
                os.write((QmpProtocol.capabilitiesHandshake() + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                r.readLine(); // Cap resp
                os.write((QmpProtocol.execute("system_powerdown") + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                r.readLine(); // Powerdown resp
                Log.i(TAG, "QMP_SHUTDOWN: system_powerdown sent successfully.");
            }
            sock.close();
            Thread.sleep(1000);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "QMP_SHUTDOWN_FAILED: " + t.getMessage());
            return false;
        }
    }

    private void transitionState(VmState newState, String error) {
        currentState = newState;
        lastError = (error != null) ? error : "";
        RuntimeLog.info("VM_STATE_TRANSITION", "State: " + newState.name() + (error != null ? " | Error: " + error : ""));
        broadcastState(newState, error);
        updateNotification();
    }

    private void broadcastState(VmState state, String error) {
        Intent b = new Intent(ACTION_VM_STATE)
                .setPackage(getPackageName())
                .putExtra(EXTRA_STATE, state.name())
                .putExtra(EXTRA_ERROR, error)
                .putExtra(EXTRA_STDERR, QemuEngine.getLastStderr())
                .putExtra(EXTRA_QMP_STATUS, qmpVmStatus)
                .putExtra(EXTRA_VNC_STATUS, qmpVncStatus);
        sendBroadcast(b);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vm_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.vm_notification_channel_desc));
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent openUi = new Intent(this, VncActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, openUi, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(getString(R.string.vm_notification_title))
                .setContentText(currentState.getLocalizedDescription(this))
                .setContentIntent(pi)
                .setOngoing(true);

        return builder.build();
    }

    private void promoteToForeground() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            startForeground(NOTIFICATION_ID, notification, fgsType);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void updateNotification() {
        if (currentState.isRunning() || currentState == VmState.SHUTTING_DOWN) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification());
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        RuntimeLog.info("VM_SERVICE", "VmService destroyed.");
        super.onDestroy();
    }
}
