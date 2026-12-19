// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.content.Context;
import android.util.Log;
import com.max2idea.android.qube.jni.VMExecutor;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Manages extraction of bundled BIOS roms and invocation of the QEMU engine in a dedicated thread.
 */
public final class QemuEngine {
    private static final String TAG = "QemuEngine";
    private static volatile Thread vmThread;
    private static volatile boolean running;
    private static VMExecutor vmExecutor;

    private QemuEngine() {}

    public static synchronized boolean isRunning() {
        return running && vmThread != null && vmThread.isAlive();
    }

    public static synchronized void start(Context context, QemuConfig config, Runnable onExit) {
        if (isRunning()) return;
        running = true;
        vmThread = new Thread(() -> {
            try {
                File romsDir = new File(context.getFilesDir(), "roms");
                extractRoms(context, romsDir);

                String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
                String qemuLibPath = nativeLibDir + "/libqemu-system-x86_64.so";
                String[] args = config.buildArgs(romsDir.getAbsolutePath());

                Log.i(TAG, "Starting QEMU engine with " + args.length + " parameters...");
                vmExecutor = new VMExecutor();
                vmExecutor.start(context.getFilesDir().getAbsolutePath(),
                                 romsDir.getAbsolutePath(),
                                 "libqemu-system-x86_64.so",
                                 qemuLibPath,
                                 args);
                Log.i(TAG, "QEMU main loop finished.");
            } catch (Throwable t) {
                Log.e(TAG, "QEMU engine execution failed", t);
            } finally {
                running = false;
                if (onExit != null) onExit.run();
            }
        }, "qemu-vm-main");
        vmThread.start();
    }

    public static synchronized void stop() {
        if (vmExecutor != null && running) {
            try {
                vmExecutor.stop(1);
            } catch (Throwable ignored) {}
        }
        running = false;
    }

    public static void extractRoms(Context context, File targetDir) throws IOException {
        if (!targetDir.exists() && !targetDir.mkdirs())
            throw new IOException("CANNOT_CREATE_ROMS_DIR");
        String[] romFiles = {"bios-256k.bin", "vgabios-stdvga.bin", "kvmvapic.bin"};
        for (String name : romFiles) {
            File dest = new File(targetDir, name);
            if (dest.exists() && dest.length() > 0) continue;
            try (InputStream in = context.getAssets().open("roms/" + name);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                out.getFD().sync();
            } catch (IOException e) {
                Log.w(TAG, "Asset rom not found: " + name + " (will rely on engine bundled paths)");
            }
        }
    }
}
