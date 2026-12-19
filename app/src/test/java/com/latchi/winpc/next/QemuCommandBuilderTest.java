// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next;

import static org.junit.Assert.*;
import com.latchi.winpc.next.engine.QemuCommandBuilder;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class QemuCommandBuilderTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void testReferenceCommandLineProfile() throws Exception {
        File disk = temp.newFile("win10.qcow2");
        File roms = temp.newFolder("roms");

        String[] args = new QemuCommandBuilder()
                .setDiskFile(disk)
                .setRomsDir(roms)
                .setRamMb(2048)
                .setSmpCores(2)
                .setVncPort(5901)
                .build();

        List<String> list = Arrays.asList(args);
        assertEquals("qemu", list.get(0));

        // Verify baseline arguments: -m 2048 -smp 2 -drive file=...,format=qcow2,if=ide -net nic -net user -display none -vnc 127.0.0.1:1 -L <firmwareDir>
        assertTrue(list.contains("-m"));
        assertEquals("2048", list.get(list.indexOf("-m") + 1));

        assertTrue(list.contains("-smp"));
        assertEquals("2", list.get(list.indexOf("-smp") + 1));

        assertTrue(list.contains("-drive"));
        assertEquals("file=" + disk.getAbsolutePath() + ",format=qcow2,if=ide", list.get(list.indexOf("-drive") + 1));

        assertTrue(list.contains("-net"));
        assertEquals("nic", list.get(list.indexOf("-net") + 1));

        assertTrue(list.contains("-display"));
        assertEquals("none", list.get(list.indexOf("-display") + 1));

        assertTrue(list.contains("-vnc"));
        assertEquals("127.0.0.1:1", list.get(list.indexOf("-vnc") + 1));

        assertTrue(list.contains("-L"));
        assertEquals(roms.getAbsolutePath(), list.get(list.indexOf("-L") + 1));

        // Verify problematic options that cause QEMU 7.2 exit(1) are removed
        assertFalse("Command must not contain -qmp", list.contains("-qmp"));
        assertFalse("Command must not contain -bios", list.contains("-bios"));
        assertFalse("Command must not contain -usb", list.contains("-usb"));
        assertFalse("Command must not contain -device", list.contains("-device"));
    }

    @Test
    public void testSelfTestCommandLineProfile() throws Exception {
        File roms = temp.newFolder("roms");

        String[] args = new QemuCommandBuilder()
                .setRomsDir(roms)
                .setSelfTestMode(true)
                .build();

        List<String> list = Arrays.asList(args);
        assertEquals("qemu", list.get(0));
        assertTrue(list.contains("-accel"));
        assertEquals("tcg", list.get(list.indexOf("-accel") + 1));
        assertTrue(list.contains("-m"));
        assertEquals("256", list.get(list.indexOf("-m") + 1));
        assertTrue(list.contains("-smp"));
        assertEquals("1", list.get(list.indexOf("-smp") + 1));
        assertTrue(list.contains("-net"));
        assertEquals("none", list.get(list.indexOf("-net") + 1));
        assertTrue(list.contains("-display"));
        assertEquals("none", list.get(list.indexOf("-display") + 1));
        assertTrue(list.contains("-vnc"));
        assertEquals("127.0.0.1:1", list.get(list.indexOf("-vnc") + 1));
        assertTrue(list.contains("-L"));
        assertEquals(roms.getAbsolutePath(), list.get(list.indexOf("-L") + 1));
    }
}
