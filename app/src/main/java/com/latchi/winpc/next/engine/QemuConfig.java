// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;

/**
 * Encapsulates the VM execution parameters.
 * Exactly matches the verified reference Termux command line:
 * -m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -vga std -net nic -net user
 * plus usb-tablet pointer coordination and QMP lifecycle control.
 */
public final class QemuConfig {
    public final File diskFile;
    public final int ramMb;
    public final int smpCores;
    public final int vncPort;
    public final File qmpSocketFile;

    public QemuConfig(File disk, int ram, int smp, int port, File qmp) {
        this.diskFile = disk;
        this.ramMb = ram;
        this.smpCores = smp;
        this.vncPort = port;
        this.qmpSocketFile = qmp;
    }

    public String[] buildArgs(String romsDir) {
        return new QemuCommandBuilder()
                .setDiskFile(diskFile)
                .setRomsDir(new File(romsDir))
                .setRamMb(ramMb)
                .setSmpCores(smpCores)
                .setVncPort(vncPort)
                .setQmpSocketFile(qmpSocketFile)
                .build();
    }
}
