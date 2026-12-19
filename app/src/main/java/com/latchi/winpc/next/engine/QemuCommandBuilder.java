// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the exact COMPATIBILITY_REFERENCE execution profile for QEMU.
 * Strictly adheres to the proven reference Termux command line:
 * -m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -vga std -net nic -net user -vnc 127.0.0.1:1
 * with -bios for SeaBIOS resolution, -qmp for clean shutdown, and -device usb-tablet for absolute touch.
 */
public final class QemuCommandBuilder {
    private File diskFile;
    private File romsDir;
    private int ramMb = MemoryPolicy.DEFAULT_RAM_MB;
    private int smpCores = 2;
    private int vncPort = 5901;
    private File qmpSocketFile;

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

    public String[] build() {
        if (diskFile == null || !diskFile.exists()) {
            throw new IllegalStateException("QEMU cannot start: disk file does not exist or is not set.");
        }
        if (romsDir == null || !romsDir.exists()) {
            throw new IllegalStateException("QEMU cannot start: roms directory does not exist or is not set.");
        }

        List<String> args = new ArrayList<>();
        args.add("qemu");

        // BIOS and ROM directory path
        args.add("-L");
        args.add(romsDir.getAbsolutePath());

        // Explicit BIOS pointer to eliminate fallback ambiguity
        File biosFile = new File(romsDir, "bios-256k.bin");
        if (biosFile.exists() && biosFile.length() > 0) {
            args.add("-bios");
            args.add(biosFile.getAbsolutePath());
        }

        // Standard PC machine type (i440FX + PIIX, 1996)
        args.add("-M");
        args.add("pc");

        // System resources
        args.add("-m");
        args.add(String.valueOf(ramMb));

        args.add("-smp");
        args.add(String.valueOf(smpCores));

        // Primary IDE hard disk with strict QCOW2 format
        args.add("-drive");
        args.add("file=" + diskFile.getAbsolutePath() + ",format=qcow2,if=ide");

        // Standard VGA graphics
        args.add("-vga");
        args.add("std");

        // In-app display bridge: strictly bound to local loopback (never wildcard ':')
        args.add("-vnc");
        args.add("127.0.0.1:" + (vncPort - 5900));

        // QMP control socket for clean ACPI shutdown
        if (qmpSocketFile != null) {
            args.add("-qmp");
            args.add("unix:" + qmpSocketFile.getAbsolutePath() + ",server=on,wait=off");
        }

        // User-mode networking
        args.add("-net");
        args.add("nic");
        args.add("-net");
        args.add("user");

        // USB tablet for absolute touch screen coordination
        args.add("-usb");
        args.add("-device");
        args.add("usb-tablet");

        return args.toArray(new String[0]);
    }
}
