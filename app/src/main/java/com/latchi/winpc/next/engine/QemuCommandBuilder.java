// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the exact COMPATIBILITY_REFERENCE execution profile for QEMU.
 * Unifies VNC display argument via VncEndpoint, adds explicit -display none to prevent
 * SDL/host graphics initialization errors, and supports standalone ENGINE_SELF_TEST mode.
 */
public final class QemuCommandBuilder {
    private File diskFile;
    private File romsDir;
    private int ramMb = MemoryPolicy.DEFAULT_RAM_MB;
    private int smpCores = 2;
    private int vncPort = VncEndpoint.PORT;
    private File qmpSocketFile;
    private boolean selfTestMode = false;

    public QemuCommandBuilder setDiskFile(File disk) {
        this.diskFile = disk;
        return this;
    }

    public QemuCommandBuilder setRomsDir(File roms) {
        this.romsDir = roms;
        return this;
    }

    public QemuCommandBuilder setRamMb(int ram) {
        this.ramMb = ram;
        return this;
    }

    public QemuCommandBuilder setSmpCores(int cores) {
        this.smpCores = cores;
        return this;
    }

    public QemuCommandBuilder setVncPort(int port) {
        this.vncPort = port;
        return this;
    }

    public QemuCommandBuilder setQmpSocketFile(File qmp) {
        this.qmpSocketFile = qmp;
        return this;
    }

    public QemuCommandBuilder setSelfTestMode(boolean selfTest) {
        this.selfTestMode = selfTest;
        return this;
    }

    public String[] build() {
        if (!selfTestMode && (diskFile == null || !diskFile.exists())) {
            throw new IllegalStateException("QEMU cannot start: disk file does not exist or is not set.");
        }
        if (romsDir == null || !romsDir.exists()) {
            throw new IllegalStateException("QEMU cannot start: roms directory does not exist or is not set.");
        }

        List<String> args = new ArrayList<>();
        args.add("qemu");

        // SeaBIOS and ROM directory path
        args.add("-L");
        args.add(romsDir.getAbsolutePath());

        // Explicit SeaBIOS binary pointer
        File biosFile = new File(romsDir, "bios-256k.bin");
        if (!biosFile.exists() || biosFile.length() <= 0) {
            biosFile = new File(romsDir, "bios.bin");
        }
        if (biosFile.exists() && biosFile.length() > 0) {
            args.add("-bios");
            args.add(biosFile.getAbsolutePath());
        }

        // Standard PC machine type (i440FX + PIIX, 1996)
        args.add("-M");
        args.add("pc");

        if (selfTestMode) {
            // Standalone Engine Self Test: verify BIOS, TCG, VGA, and VNC without guest disk
            args.add("-accel");
            args.add("tcg");
            args.add("-m");
            args.add("256");
            args.add("-smp");
            args.add("1");
            args.add("-vga");
            args.add("std");
            args.add("-nic");
            args.add("none");
        } else {
            // Full Windows 10 VM execution
            args.add("-m");
            args.add(String.valueOf(ramMb));
            args.add("-smp");
            args.add(String.valueOf(smpCores));
            args.add("-drive");
            args.add("file=" + diskFile.getAbsolutePath() + ",format=qcow2,if=ide");
            args.add("-vga");
            args.add("std");
            args.add("-net");
            args.add("nic");
            args.add("-net");
            args.add("user");
            args.add("-usb");
            args.add("-device");
            args.add("usb-tablet");
        }

        // Disable host windowing / SDL / Wayland backends
        args.add("-display");
        args.add("none");

        // Local loopback VNC server
        args.add("-vnc");
        args.add(VncEndpoint.qemuArgument());

        // QMP control socket for ACPI lifecycle management and status queries
        if (qmpSocketFile != null) {
            args.add("-qmp");
            args.add("unix:" + qmpSocketFile.getAbsolutePath() + ",server=on,wait=off");
        }

        return args.toArray(new String[0]);
    }
}
