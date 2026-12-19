// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;

/**
 * Encapsulates VM execution parameters.
 * Supports standard Windows 10 boot and standalone ENGINE_SELF_TEST modes.
 */
public final class QemuConfig {
    public final File diskFile;
    public final int ramMb;
    public final int smpCores;
    public final int vncPort;
    public final File qmpSocketFile;
    public final boolean selfTestMode;

    public QemuConfig(File disk, int ram, int smp, int port, File qmp) {
        this(disk, ram, smp, port, qmp, false);
    }

    public QemuConfig(File disk, int ram, int smp, int port, File qmp, boolean selfTest) {
        this.diskFile = disk;
        this.ramMb = ram;
        this.smpCores = smp;
        this.vncPort = port;
        this.qmpSocketFile = qmp;
        this.selfTestMode = selfTest;
    }

    public static QemuConfig createSelfTest(File qmp) {
        return new QemuConfig(null, 256, 1, VncEndpoint.PORT, qmp, true);
    }

    public String[] buildArgs(String romsDir) {
        return new QemuCommandBuilder()
                .setDiskFile(diskFile)
                .setRomsDir(new File(romsDir))
                .setRamMb(ramMb)
                .setSmpCores(smpCores)
                .setVncPort(vncPort)
                .setQmpSocketFile(qmpSocketFile)
                .setSelfTestMode(selfTestMode)
                .build();
    }
}
