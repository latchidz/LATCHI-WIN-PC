// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.content.Context;
import android.util.Log;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.max2idea.android.qube.jni.VMExecutor;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages extraction of SeaBIOS / VGA ROMs and keymaps, guaranteed native bootstrap stderr
 * redirection via liblatchi_bootstrap.so, and invocation of the QEMU engine.
 */
public final class QemuEngine {
    private static final String TAG = "LATCHI_ENGINE";
    private static final ExecutorService engineExecutor = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static volatile VMExecutor vmExecutor;
    private static volatile Integer lastExitCode = null;
    private static volatile String lastStderr = "";

    private QemuEngine() {}

    public static boolean isRunning() {
        return running.get();
    }

    public static Integer getLastExitCode() {
        return lastExitCode;
    }

    public static String getLastStderr() {
        return lastStderr;
    }

    public static synchronized void start(Context context, QemuConfig config, Runnable onExit) {
        if (!running.compareAndSet(false, true)) {
            RuntimeLog.warn("ENGINE_START", "Engine start ignored: already running.");
            return;
        }

        engineExecutor.submit(() -> {
            lastExitCode = null;
            lastStderr = "";

            try {
                Log.i(TAG, "NATIVE_BOOTSTRAP_ENTER");
                RuntimeLog.info("ENGINE_START", "Initializing native bootstrap stderr redirection...");

                // 1. Guaranteed native stderr & stdout redirection via NativeBootstrap JNI BEFORE QEMU load
                NativeBootstrap.init(context);
                File activeLog = NativeBootstrap.getActiveLogFile();
                if (activeLog == null) {
                    activeLog = new File(context.getFilesDir(), "diagnostics/qemu-stderr.log");
                }

                // 2. Extract and verify ROMs and keymaps
                File romsDir = new File(context.getFilesDir(), "roms");
                extractRoms(context, romsDir);

                // 3. Build command parameters aligned with working reference baseline
                String nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
                String qemuLibPath = nativeLibDir + "/libqemu-system-x86_64.so";
                String[] args = config.buildArgs(romsDir.getAbsolutePath());

                StringBuilder argSummary = new StringBuilder();
                for (String a : args) argSummary.append(a).append(" ");
                Log.i(TAG, "ARGV (count=" + args.length + "): " + argSummary.toString().trim());
                RuntimeLog.info("ENGINE_LAUNCH", "Command: " + argSummary.toString().trim());

                // 4. Initialize and enter QEMU main loop (blocking)
                vmExecutor = new VMExecutor();
                String exitResult = vmExecutor.start(
                        context.getFilesDir().getAbsolutePath(),
                        romsDir.getAbsolutePath(),
                        "libqemu-system-x86_64.so",
                        qemuLibPath,
                        args);

                lastExitCode = 0;
                Log.i(TAG, "NATIVE_QEMU_RETURNED: " + exitResult);
                RuntimeLog.info("ENGINE_RETURN", "QEMU main loop returned cleanly: " + (exitResult != null ? exitResult : "0"));
            } catch (Throwable t) {
                lastExitCode = -1;
                Log.e(TAG, "QEMU_START_FAILED", t);
                RuntimeLog.error("ENGINE_FATAL", "QEMU engine execution failed", t);
            } finally {
                running.set(false);
                NativeBootstrap.flushStderr();
                NativeBootstrap.syncToStandardLog(context);

                File activeLog = NativeBootstrap.getActiveLogFile();
                if (activeLog == null || !activeLog.exists()) {
                    activeLog = new File(context.getFilesDir(), "diagnostics/qemu-stderr.log");
                }
                lastStderr = readRecentStderr(activeLog, 40);

                Log.i(TAG, "ENGINE_THREAD_FINISHED lastStderr=\n" + lastStderr);
                RuntimeLog.info("ENGINE_STOP", "Engine worker thread finished with code "
                        + (lastExitCode != null ? lastExitCode : "null/abrupt") + " | Stderr:\n" + lastStderr);
                if (onExit != null) onExit.run();
            }
        });
    }

    public static synchronized void stop() {
        if (running.get() && vmExecutor != null) {
            try {
                Log.i(TAG, "ENGINE_STOP_REQUEST");
                RuntimeLog.info("ENGINE_STOP_REQUEST", "Sending force stop signal to VMExecutor");
                vmExecutor.stop(1);
            } catch (Throwable t) {
                Log.w(TAG, "ENGINE_STOP_ERROR: " + t.getMessage());
                RuntimeLog.warn("ENGINE_STOP_ERROR", "Error during VMExecutor.stop: " + t.getMessage());
            }
        }
        running.set(false);
    }

    public static String readRecentStderr(File logFile, int maxLines) {
        if (logFile == null || !logFile.exists()) return "";
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(logFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                lines.add(line);
                if (lines.size() > maxLines * 2) {
                    lines.subList(0, maxLines).clear();
                }
            }
        } catch (Throwable ignored) {}
        if (lines.size() > maxLines) {
            lines = lines.subList(lines.size() - maxLines, lines.size());
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append("\n");
        return sb.toString().trim();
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

        // Extract all keymap definitions into roms/keymaps/
        File keymapsDir = new File(targetDir, "keymaps");
        if (!keymapsDir.exists()) keymapsDir.mkdirs();
        try {
            String[] keymapAssets = context.getAssets().list("roms/keymaps");
            if (keymapAssets != null) {
                for (String km : keymapAssets) {
                    File kmDest = new File(keymapsDir, km);
                    if (kmDest.exists() && kmDest.length() > 0) continue;
                    try (InputStream in = context.getAssets().open("roms/keymaps/" + km);
                         FileOutputStream out = new FileOutputStream(kmDest)) {
                        byte[] buf = new byte[16384];
                        int r;
                        while ((r = in.read(buf)) != -1) out.write(buf, 0, r);
                        out.getFD().sync();
                    }
                }
            }
        } catch (IOException ignored) {}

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
