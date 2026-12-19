// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the exact working reference execution profile for QEMU:
 * -m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -net nic -net user -display none -vnc 127.0.0.1:1 -L <firmwareDir>
 * Also supports standalone ENGINE_SELF_TEST mode without guest disk.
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

        if (selfTestMode) {
            // Standalone Engine Self Test: verify BIOS, TCG, VGA, and VNC without guest disk
            args.add("-accel");
            args.add("tcg");
            args.add("-m");
            args.add("256");
            args.add("-smp");
            args.add("1");
            args.add("-net");
            args.add("none");
            args.add("-display");
            args.add("none");
            args.add("-vnc");
            args.add(VncEndpoint.qemuArgument());
            args.add("-L");
            args.add(romsDir.getAbsolutePath());
        } else {
            // Standard Reference Windows 10 VM execution profile:
            // -m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -net nic -net user -display none -vnc 127.0.0.1:1 -L <firmwareDir>
            args.add("-m");
            args.add(String.valueOf(ramMb));
            args.add("-smp");
            args.add(String.valueOf(smpCores));
            args.add("-drive");
            args.add("file=" + diskFile.getAbsolutePath() + ",format=qcow2,if=ide");
            args.add("-net");
            args.add("nic");
            args.add("-net");
            args.add("user");
            args.add("-display");
            args.add("none");
            args.add("-vnc");
            args.add(VncEndpoint.qemuArgument());
            args.add("-L");
            args.add(romsDir.getAbsolutePath());
        }

        return args.toArray(new String[0]);
    }
}
