// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.max2idea.android.qube.jni;

/**
 * Minimal low-level JNI bridge to the pinned libqube.so engine launcher.
 * Matches exact JNI symbol: Java_com_max2idea_android_qube_jni_VMExecutor_start
 */
public final class VMExecutor {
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
}
