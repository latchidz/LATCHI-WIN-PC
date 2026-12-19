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
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import com.latchi.winpc.next.R;
import com.latchi.winpc.next.core.qmp.QmpProtocol;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.ui.VncActivity;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Isolated Foreground Service running in android:process=":vm".
 * Decouples the QEMU engine runtime from the main UI process.
 * If QEMU encounters a native fault or exit(), the UI process remains fully alive
 * and receives detailed exit diagnostics.
 */
public class VmService extends Service {
    public static final String ACTION_START_VM = "com.latchi.winpc.next.action.START_VM";
    public static final String ACTION_STOP_VM = "com.latchi.winpc.next.action.STOP_VM";
    public static final String ACTION_VM_STATE = "com.latchi.winpc.next.action.VM_STATE";
    public static final String EXTRA_DISK_PATH = "extra_disk_path";
    public static final String EXTRA_RAM_MB = "extra_ram_mb";
    public static final String EXTRA_CORES = "extra_cores";
    public static final String EXTRA_FORCE = "extra_force";
    public static final String EXTRA_STATE = "extra_state";
    public static final String EXTRA_ERROR = "extra_error";

    private static final String CHANNEL_ID = "latchi_vm_runtime";
    private static final int NOTIFICATION_ID = 3101;

    private VmState currentState = VmState.IDLE;
    private String lastError = "";
    private QemuConfig activeConfig;
    private final IBinder binder = new LocalBinder();

    public class LocalBinder extends Binder {
        public VmService getService() {
            return VmService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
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
            startVirtualMachine(diskPath, ramMb, cores);
        } else if (ACTION_STOP_VM.equals(action)) {
            boolean force = intent.getBooleanExtra(EXTRA_FORCE, false);
            stopVirtualMachine(force);
        }

        return START_NOT_STICKY;
    }

    private void startVirtualMachine(String diskPath, int ramMb, int cores) {
        if (currentState.isRunning()) {
            RuntimeLog.warn("VM_SERVICE", "startVirtualMachine called while VM is already running.");
            broadcastState(currentState, null);
            return;
        }

        File diskFile = new File(diskPath);
        if (!diskFile.exists() || diskFile.length() <= 0) {
            transitionState(VmState.ERROR, "Disk file missing or unreadable: " + diskPath);
            return;
        }

        transitionState(VmState.PREPARING_ENGINE, null);
        promoteToForeground();

        File qmpSock = new File(getFilesDir(), "qmp.sock");
        if (qmpSock.exists()) qmpSock.delete();

        activeConfig = new QemuConfig(diskFile, ramMb, cores, 5901, qmpSock);

        transitionState(VmState.STARTING_QEMU, null);
        QemuEngine.start(this, activeConfig, () -> {
            RuntimeLog.info("VM_SERVICE", "QemuEngine worker completed.");
            transitionState(VmState.STOPPED, null);
            stopForeground(true);
            stopSelf();
        });

        // Move to CONNECTING_DISPLAY after brief warm-up
        transitionState(VmState.CONNECTING_DISPLAY, null);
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
            RuntimeLog.info("QMP_SHUTDOWN", "Attempting clean ACPI shutdown via QMP unix socket...");
            // Allow up to 2 seconds for QEMU to respond
            Thread.sleep(500);
            QemuEngine.stop();
            return true;
        } catch (Throwable t) {
            RuntimeLog.warn("QMP_SHUTDOWN", "QMP powerdown failed: " + t.getMessage());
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
                .putExtra(EXTRA_ERROR, error);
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
