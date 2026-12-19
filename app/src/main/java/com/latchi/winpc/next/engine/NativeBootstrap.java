// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.content.Context;
import android.util.Log;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Dedicated native bootstrap library that redirects native STDERR and STDOUT file descriptors
 * (fd 2 and fd 1) to disk log files using C open(), dup2(), and setvbuf(_IONBF) BEFORE any QEMU
 * shared libraries are loaded or executed.
 */
public final class NativeBootstrap {
    private static final String TAG = "LATCHI_BOOTSTRAP";
    private static volatile boolean initialized = false;
    private static volatile int processPid = -1;
    private static volatile File activeLogFile = null;

    static {
        try {
            System.loadLibrary("latchi_bootstrap");
            processPid = getPid();
            Log.i(TAG, "liblatchi_bootstrap.so loaded successfully (PID: " + processPid + ")");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load liblatchi_bootstrap.so", t);
        }
    }

    private NativeBootstrap() {}

    public static native int redirectStderr(String logPath);
    public static native int flushStderr();
    public static native int getPid();

    public static synchronized boolean init(Context context) {
        if (initialized) return true;
        try {
            File diagDir = new File(context.getFilesDir(), "diagnostics");
            if (!diagDir.exists()) diagDir.mkdirs();

            int pid = processPid > 0 ? processPid : android.os.Process.myPid();
            processPid = pid;

            File pidLog = new File(diagDir, "qemu-" + pid + "-stderr.log");
            activeLogFile = pidLog;

            int res = redirectStderr(pidLog.getAbsolutePath());
            if (res == 0) {
                initialized = true;
                RuntimeLog.info("BOOTSTRAP", "Native stderr redirected to " + pidLog.getName() + " (res=" + res + ")");
                Log.i(TAG, "Native stderr successfully redirected to " + pidLog.getAbsolutePath());

                // Maintain qemu-stderr.log as latest copy
                syncToStandardLog(context);
                return true;
            } else {
                Log.e(TAG, "redirectStderr returned error: " + res);
                RuntimeLog.warn("BOOTSTRAP", "redirectStderr returned error: " + res);
            }
        } catch (Throwable t) {
            Log.e(TAG, "NativeBootstrap.init failed", t);
            RuntimeLog.warn("BOOTSTRAP", "NativeBootstrap.init failed: " + t.getMessage());
        }
        return false;
    }

    public static void syncToStandardLog(Context context) {
        try {
            File diagDir = new File(context.getFilesDir(), "diagnostics");
            int pid = processPid > 0 ? processPid : android.os.Process.myPid();
            File pidLog = new File(diagDir, "qemu-" + pid + "-stderr.log");
            File standardLog = new File(diagDir, "qemu-stderr.log");
            if (pidLog.exists() && pidLog.length() > 0) {
                try (FileInputStream in = new FileInputStream(pidLog);
                     FileOutputStream out = new FileOutputStream(standardLog)) {
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) != -1) {
                        out.write(buf, 0, r);
                    }
                    out.getFD().sync();
                }
            }
        } catch (Throwable ignored) {}
    }

    public static File getActiveLogFile() {
        return activeLogFile;
    }

    public static int getProcessPid() {
        return processPid;
    }
}
