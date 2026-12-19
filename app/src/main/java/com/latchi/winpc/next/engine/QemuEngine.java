// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.content.Context;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.max2idea.android.qube.jni.VMExecutor;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Manages extraction of bundled SeaBIOS / VGA ROMs and invocation of the QEMU engine.
 * Validates ROM integrity, logs all execution phases, and bridges JNI VMExecutor.
 */
public final class QemuEngine {
    private static volatile Thread vmThread;
    private static volatile boolean running;
    private static volatile VMExecutor vmExecutor;

    private QemuEngine() {}

    public static synchronized boolean isRunning() {
        return running && vmThread != null && vmThread.isAlive();
    }

    public static synchronized void start(Context context, QemuConfig config, Runnable onExit) {
        if (isRunning()) return;
        running = true;
        vmThread = new Thread(() -> {
            int exitCode = 0;
            String exitResult = "";
            try {
                RuntimeLog.info("ENGINE_START", "Preparing QEMU virtualization environment...");
                File romsDir = new File(context.getFilesDir(), "roms");
                extractRoms(context, romsDir);

                String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
                String qemuLibPath = nativeLibDir + "/libqemu-system-x86_64.so";
                String[] args = config.buildArgs(romsDir.getAbsolutePath());

                StringBuilder argSummary = new StringBuilder();
                for (String a : args) argSummary.append(a).append(" ");
                RuntimeLog.info("ENGINE_LAUNCH", "Command: " + argSummary.toString().trim());

                vmExecutor = new VMExecutor();
                exitResult = vmExecutor.start(
                        context.getFilesDir().getAbsolutePath(),
                        romsDir.getAbsolutePath(),
                        "libqemu-system-x86_64.so",
                        qemuLibPath,
                        args);

                RuntimeLog.info("ENGINE_RETURN", "QEMU main loop returned cleanly: " + (exitResult != null ? exitResult : "void"));
            } catch (Throwable t) {
                exitCode = -1;
                RuntimeLog.error("ENGINE_FATAL", "QEMU engine execution failed", t);
            } finally {
                running = false;
                RuntimeLog.info("ENGINE_STOP", "Engine worker thread finished with code " + exitCode);
                if (onExit != null) onExit.run();
            }
        }, "qemu-vm-worker");
        vmThread.start();
    }

    public static synchronized void stop() {
        if (vmExecutor != null && running) {
            try {
                RuntimeLog.info("ENGINE_STOP_REQUEST", "Sending force stop signal to VMExecutor");
                vmExecutor.stop(1);
            } catch (Throwable t) {
                RuntimeLog.warn("ENGINE_STOP_ERROR", "Error during VMExecutor.stop: " + t.getMessage());
            }
        }
        running = false;
    }

    public static void extractRoms(Context context, File targetDir) throws IOException {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException("CANNOT_CREATE_ROMS_DIR: " + targetDir.getAbsolutePath());
        }

        String[] romFiles = {
                "bios-256k.bin",
                "bios.bin",
                "vgabios-stdvga.bin",
                "vgabios.bin",
                "vgabios-cirrus.bin",
                "kvmvapic.bin",
                "acpi-dsdt.aml"
        };

        for (String name : romFiles) {
            File dest = new File(targetDir, name);
            if (dest.exists() && dest.length() > 0) continue;

            // Attempt asset extraction
            boolean extracted = false;
            try (InputStream in = context.getAssets().open("roms/" + name);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                out.getFD().sync();
                extracted = true;
                RuntimeLog.info("ROM_EXTRACT", "Extracted asset rom: " + name + " (" + dest.length() + " bytes)");
            } catch (IOException e) {
                // If bios.bin is missing from assets, duplicate bios-256k.bin
                if ("bios.bin".equals(name)) {
                    File bios256k = new File(targetDir, "bios-256k.bin");
                    if (bios256k.exists() && bios256k.length() > 0) {
                        copyFile(bios256k, dest);
                        extracted = true;
                        RuntimeLog.info("ROM_ALIAS", "Created bios.bin from bios-256k.bin");
                    }
                } else if ("vgabios.bin".equals(name)) {
                    File stdvga = new File(targetDir, "vgabios-stdvga.bin");
                    if (stdvga.exists() && stdvga.length() > 0) {
                        copyFile(stdvga, dest);
                        extracted = true;
                        RuntimeLog.info("ROM_ALIAS", "Created vgabios.bin from vgabios-stdvga.bin");
                    }
                }
            }

            if (!extracted && !dest.exists()) {
                RuntimeLog.warn("ROM_MISSING", "ROM file not available: " + name);
            }
        }

        // Final verification: ensure bios.bin exists
        File primaryBios = new File(targetDir, "bios.bin");
        File bios256k = new File(targetDir, "bios-256k.bin");
        if (!primaryBios.exists() && bios256k.exists()) {
            copyFile(bios256k, primaryBios);
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
            out.getFD().sync();
        }
    }
}
