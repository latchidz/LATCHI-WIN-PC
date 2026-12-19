// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next;

import android.app.Application;
import android.os.Build;
import android.os.Process;
import com.latchi.winpc.next.diagnostics.ExitDiagnostics;
import com.latchi.winpc.next.diagnostics.RuntimeLog;

/**
 * Top-level Application singleton.
 * Initializes persistent diagnostic logging, captures uncaught Java crashes,
 * and records historical exit reasons from previous app runs.
 */
public class LatchiApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        RuntimeLog.init(this);

        String processName = getProcessNameCompat();
        RuntimeLog.info("APP_START", String.format(
                "Process: %s (PID: %d), Version: %s (%d), Device: %s %s, Android: %s (API %d), Revision: %s",
                processName, Process.myPid(),
                BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
                Build.MANUFACTURER, Build.MODEL,
                Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
                BuildConfig.SOURCE_REVISION));

        // Global uncaught exception handler
        Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            RuntimeLog.error("JAVA_FATAL", "Uncaught exception on thread " + thread.getName(), throwable);
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, throwable);
            }
        });

        // Query and record historical process exit causes from previous invocations
        ExitDiagnostics.collect(this);
    }

    private String getProcessNameCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName();
        }
        return getPackageName();
    }
}
