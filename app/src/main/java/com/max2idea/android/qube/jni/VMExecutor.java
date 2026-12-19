// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.max2idea.android.qube.jni;

import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.File;

/**
 * Low-level JNI bridge to the pinned libqube.so and libqemu-system-x86_64.so engine launcher.
 * Matches exact JNI symbol: Java_com_max2idea_android_qube_jni_VMExecutor_start
 * Implements get_fd and close_fd callbacks invoked by libcompat-qube.so.
 */
public final class VMExecutor {
    private static final String TAG = "VMExecutor";

    static {
        System.loadLibrary("compat-musl");
        System.loadLibrary("compat-qube");
        System.loadLibrary("glib-2.0");
        System.loadLibrary("pixman-1");
        System.loadLibrary("epoxy");
        System.loadLibrary("virglrenderer");
        System.loadLibrary("qemu-system-x86_64");
        System.loadLibrary("qube");
    }

    public native String start(String storageDir, String basefileDir, String qemuLibName, String qemuLibPath, Object[] params);
    public native String stop(int force);
    public native void nativeRefreshScreen(int flag);

    /**
     * Callback invoked by libcompat-qube.so to open a file descriptor for native QEMU code.
     */
    public int get_fd(String path) {
        if (path == null || path.isEmpty()) return -1;
        try {
            File file = new File(path);
            if (!file.exists()) {
                Log.w(TAG, "get_fd: file not found: " + path);
                return -1;
            }
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE);
            int fd = pfd.detachFd();
            Log.d(TAG, "get_fd: opened " + path + " -> fd " + fd);
            return fd;
        } catch (Throwable t) {
            Log.w(TAG, "get_fd failed for: " + path + " (" + t.getMessage() + ")");
            return -1;
        }
    }

    /**
     * Callback invoked by libcompat-qube.so to close a file descriptor opened via get_fd.
     */
    public int close_fd(int fd) {
        if (fd < 0) return -1;
        try {
            ParcelFileDescriptor.adoptFd(fd).close();
            Log.d(TAG, "close_fd: closed fd " + fd);
            return 0;
        } catch (Throwable t) {
            Log.w(TAG, "close_fd failed for fd " + fd + " (" + t.getMessage() + ")");
            return -1;
        }
    }
}
