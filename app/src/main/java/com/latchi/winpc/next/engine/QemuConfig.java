// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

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
        diskFile = disk;
        ramMb = ram;
        smpCores = smp;
        vncPort = port;
        qmpSocketFile = qmp;
    }

    public String[] buildArgs(String romsDir) {
        List<String> args = new ArrayList<>();
        args.add("qemu");
        args.add("-L");
        args.add(romsDir);
        args.add("-M");
        args.add("pc");
        args.add("-m");
        args.add(String.valueOf(ramMb));
        args.add("-smp");
        args.add(String.valueOf(smpCores));
        args.add("-drive");
        args.add("file=" + diskFile.getAbsolutePath() + ",format=qcow2,if=ide");
        args.add("-vga");
        args.add("std");
        // Local loopback listener only; never exposed to public networks
        args.add("-vnc");
        args.add("127.0.0.1:" + (vncPort - 5900));
        args.add("-qmp");
        args.add("unix:" + qmpSocketFile.getAbsolutePath() + ",server=on,wait=off");
        args.add("-net");
        args.add("nic");
        args.add("-net");
        args.add("user");
        args.add("-usb");
        args.add("-device");
        args.add("usb-tablet");
        return args.toArray(new String[0]);
    }
}
