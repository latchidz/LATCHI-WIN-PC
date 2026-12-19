// SPDX-License-Identifier: GPL-3.0-only
package com.latchi.winpc.next.tests;

import com.latchi.winpc.next.core.qcow2.*;
import com.latchi.winpc.next.core.qmp.*;
import com.latchi.winpc.next.core.rfb.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Host self-test for the salvaged, reviewed protocol cores (LATCHI WIN PC next). */
public final class CoreSelfTest {
    private static int checks;
    private static final List<String> names = new ArrayList<>();
    interface Work { void run() throws Exception; }
    static void check(String name, boolean value) { if (!value) throw new AssertionError(name); checks++; names.add(name); }
    static void rejects(String name, Work run) throws Exception {
        try { run.run(); } catch (IOException | IllegalArgumentException | IllegalStateException e) { checks++; names.add(name); return; }
        throw new AssertionError("Expected rejection: " + name);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("latchi-next-core");

        // ---------- qcow2 validator (salvaged from the retired app, reviewed) ----------
        File disk = dir.resolve("fresh.qcow2").toFile();
        Qcow2.create(disk, 40L << 30); // user's real capacity: 40 GiB virtual
        Qcow2.Info info = Qcow2.check(disk, true);
        check("qcow2 create+deep check 40GiB", info.virtualBytes == (40L << 30) && !info.dirty && info.snapshots == 0);
        rejects("qcow2 never overwrites existing disk", () -> Qcow2.create(disk, 40L << 30));
        long before = Files.size(disk.toPath());
        rejects("qcow2 truncated rejected", () -> Qcow2.check(writeBytes(dir, "trunc.qcow2", new byte[1024]), true));
        check("qcow2 existing bytes preserved", Files.size(disk.toPath()) == before);
        // lazy_refcounts compat bit accepted; safe compatible bits ignored per QCOW2 spec; dirty flag reported
        File lazy = dir.resolve("lazy.qcow2").toFile(); Files.copy(disk.toPath(), lazy.toPath());
        try (RandomAccessFile f = new RandomAccessFile(lazy, "rw")) { f.seek(80); f.writeLong(1); }
        check("qcow2 lazy_refcounts accepted", Qcow2.check(lazy, true).virtualBytes == (40L << 30));
        try (RandomAccessFile f = new RandomAccessFile(lazy, "rw")) { f.seek(80); f.writeLong(2); }
        check("qcow2 compatible bits safely ignored per spec", Qcow2.check(lazy, true).virtualBytes == (40L << 30));
        try (RandomAccessFile f = new RandomAccessFile(lazy, "rw")) { f.seek(80); f.writeLong(0); f.seek(72); f.writeLong(1); }
        check("qcow2 dirty flag reported not repaired", Qcow2.check(lazy, true).dirty);
        File backing = dir.resolve("backing.qcow2").toFile(); Files.copy(disk.toPath(), backing.toPath());
        try (RandomAccessFile f = new RandomAccessFile(backing, "rw")) { f.seek(8); f.writeLong(4096); }
        rejects("qcow2 backing file rejected", () -> Qcow2.check(backing, true));
        // header inspection via stream (SAF path): content-based recognition
        try (InputStream in = new FileInputStream(lazy)) {
            Qcow2.Header h = Qcow2.inspectHeader(in);
            check("qcow2 header inspect: capacity+flags", h.virtualBytes == (40L << 30) && h.dirty && !h.lazyRefcounts && h.snapshots == 0);
        }
        // Test modern QEMU header length = 112
        File qemuModern = dir.resolve("modern112.qcow2").toFile(); Files.copy(disk.toPath(), qemuModern.toPath());
        try (RandomAccessFile f = new RandomAccessFile(qemuModern, "rw")) { f.seek(100); f.writeInt(112); }
        try (InputStream in = new FileInputStream(qemuModern)) {
            Qcow2.Header hm = Qcow2.inspectHeader(in);
            check("header inspect accepts QEMU modern header_length=112", hm.headerLength == 112 && hm.version == 3);
        }
        // Test QCOW2 version 2 header inspection
        File v2Disk = dir.resolve("v2.qcow2").toFile(); Files.copy(disk.toPath(), v2Disk.toPath());
        try (RandomAccessFile f = new RandomAccessFile(v2Disk, "rw")) { f.seek(4); f.writeInt(2); }
        try (InputStream in = new FileInputStream(v2Disk)) {
            Qcow2.Header h2 = Qcow2.inspectHeader(in);
            check("header inspect accepts QCOW2 v2", h2.version == 2 && h2.virtualBytes == (40L << 30));
        }
        try (RandomAccessFile f = new RandomAccessFile(lazy, "rw")) { f.seek(72); f.writeLong(2); }
        rejects("qcow2 unknown incompat bit rejected", () -> Qcow2.check(lazy, true));
        rejects("header inspect rejects truncated", () -> Qcow2.inspectHeader(new ByteArrayInputStream(new byte[50])));
        rejects("header inspect rejects non-qcow2", () -> Qcow2.inspectHeader(new ByteArrayInputStream(new byte[104])));
        File lz2 = dir.resolve("lazy2.qcow2").toFile(); Files.copy(disk.toPath(), lz2.toPath());
        try (RandomAccessFile f = new RandomAccessFile(lz2, "rw")) { f.seek(80); f.writeLong(1); }
        try (InputStream in = new FileInputStream(lz2)) {
            check("header inspect accepts lazy_refcounts", Qcow2.inspectHeader(in).lazyRefcounts);
        }

        // ---------- RFB/VNC protocol core (salvaged, reviewed) ----------
        byte[] pf = RfbProtocol.setPixelFormat();
        check("rfb SetPixelFormat wire layout", pf.length == 20 && pf[0] == 0 && pf[4] == 32 && pf[5] == 24 && pf[6] == 0 && pf[7] == 1
                && (pf[8] & 0xFF) == 0 && (pf[9] & 0xFF) == 255 && pf[14] == 16 && pf[15] == 8 && pf[16] == 0);
        byte[] enc = RfbProtocol.setEncodings();
        check("rfb SetEncodings copyrect+raw+desktopsize", enc.length == 16 && enc[0] == 2 && enc[3] == 3 && enc[7] == 1 && enc[11] == 0 && (enc[12] & 0xFF) == 0xFF);
        ByteArrayOutputStream srv = new ByteArrayOutputStream();
        DataOutputStream so = new DataOutputStream(srv);
        so.write("RFB 003.008\n".getBytes("US-ASCII"));
        so.writeByte(2); so.writeByte(1); so.writeByte(2);
        so.writeInt(0);
        so.writeShort(1024); so.writeShort(768); so.write(new byte[16]);
        so.writeInt(4); so.write("qemu".getBytes("UTF-8"));
        ByteArrayInputStream hi = new ByteArrayInputStream(srv.toByteArray());
        RfbProtocol.readServerVersion(hi);
        check("rfb security picks None", RfbProtocol.readSecurityTypesAndChoose(hi)[0] == 1);
        RfbProtocol.readSecurityResult(hi);
        RfbProtocol.ServerInit init = RfbProtocol.readServerInit(hi);
        check("rfb server init parsed", init.width == 1024 && init.height == 768 && "qemu".equals(init.name));
        ByteArrayOutputStream upd = new ByteArrayOutputStream();
        DataOutputStream uo = new DataOutputStream(upd);
        uo.writeByte(0); uo.writeByte(0); uo.writeShort(3);
        uo.writeShort(1); uo.writeShort(1); uo.writeShort(2); uo.writeShort(2); uo.writeInt(0);
        uo.write(new byte[]{10, 20, 30, 0, 40, 50, 60, 0, 70, 80, 90, 0, 100, 110, 120, 0});
        uo.writeShort(2); uo.writeShort(2); uo.writeShort(2); uo.writeShort(2); uo.writeInt(1);
        uo.writeShort(1); uo.writeShort(1);
        uo.writeShort(0); uo.writeShort(0); uo.writeShort(800); uo.writeShort(600); uo.writeInt(-223);
        RfbProtocol.Framebuffer fb = new RfbProtocol.Framebuffer(4, 4);
        check("rfb update applied 3 rects", RfbProtocol.readServerMessage(new ByteArrayInputStream(upd.toByteArray()), fb) == 3);
        check("rfb desktop resize applied", fb.width == 800 && fb.height == 600 && fb.resized);
        RfbProtocol.Framebuffer fb2 = new RfbProtocol.Framebuffer(4, 4);
        byte[] rawMsg = Arrays.copyOf(upd.toByteArray(), 4 + 12 + 16); rawMsg[3] = 1;
        RfbProtocol.readServerMessage(new ByteArrayInputStream(rawMsg), fb2);
        check("rfb raw B,G,R,X to ARGB", fb2.px[5] == (0xFF000000 | (30 << 16) | (20 << 8) | 10) && fb2.px[6] == (0xFF000000 | (60 << 16) | (50 << 8) | 40));
        byte[] full = upd.toByteArray();
        byte[] copyMsg = Arrays.copyOfRange(full, 0, 4 + 12 + 16 + 12 + 4);
        System.arraycopy(full, 4 + 12 + 16, copyMsg, 4, 12 + 4); copyMsg[3] = 1;
        RfbProtocol.Framebuffer fb3 = new RfbProtocol.Framebuffer(4, 4);
        fb3.px[5] = 0xFF112233; fb3.px[6] = 0xFF445566; fb3.px[9] = 0xFF778899; fb3.px[10] = 0xFFAABBCC;
        RfbProtocol.readServerMessage(new ByteArrayInputStream(copyMsg), fb3);
        check("rfb copyrect moves region", fb3.px[10] == 0xFF112233 && fb3.px[11] == 0xFF445566 && fb3.px[14] == 0xFF778899 && fb3.px[15] == 0xFFAABBCC);
        rejects("rfb unknown encoding rejected", () -> RfbProtocol.readServerMessage(new ByteArrayInputStream(new byte[]{0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 7}), new RfbProtocol.Framebuffer(4, 4)));
        rejects("rfb rect out of bounds rejected", () -> RfbProtocol.readServerMessage(new ByteArrayInputStream(new byte[]{0, 0, 0, 1, 0, 3, 0, 3, 0, 2, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0}), new RfbProtocol.Framebuffer(4, 4)));
        check("rfb key+pointer message layout", RfbProtocol.keyEvent(true, 0xFF0D)[1] == 1 && RfbProtocol.keyEvent(false, 0xFF0D)[7] == 0x0D
                && RfbProtocol.pointerEvent(3, 511, 255)[1] == 3 && RfbProtocol.pointerEvent(1, 511, 255)[2] == 1);
        check("rfb keys letters/digits", RfbKeys.keysymForKeyCode(29) == 'a' && RfbKeys.keysymForKeyCode(54) == 'z' && RfbKeys.keysymForKeyCode(7) == '0');
        check("rfb keys specials", RfbKeys.keysymForKeyCode(66) == 0xFF0D && RfbKeys.keysymForKeyCode(111) == 0xFF1B && RfbKeys.keysymForKeyCode(135) == 0xFFC2);
        check("rfb keys modifiers/unmapped", RfbKeys.keysymForKeyCode(113) == 0xFFE3 && RfbKeys.keysymForKeyCode(117) == 0xFFEB && RfbKeys.keysymForKeyCode(9999) == -1);

        // ---------- QMP protocol core (new, reviewed allowlist) ----------
        JSONObject v = QmpProtocol.readGreeting("{\"QMP\":{\"version\":{\"qemu\":{\"major\":7,\"minor\":2,\"micro\":0},\"package\":\"qube\"},\"capabilities\":[]}}");
        check("qmp greeting parsed", v.getJSONObject("qemu").getInt("major") == 7 && v.getJSONObject("qemu").getInt("minor") == 2);
        check("qmp handshake frame", "{\"execute\":\"qmp_capabilities\"}".equals(QmpProtocol.capabilitiesHandshake()));
        check("qmp execute frame", QmpProtocol.execute("query-status").contains("\"execute\":\"query-status\""));
        check("qmp powerdown allowed", QmpProtocol.execute("system_powerdown").contains("system_powerdown"));
        check("qmp savevm via human-monitor allowed",
                QmpProtocol.execute("human-monitor-command", new JSONObject().put("command-line", "savevm session-current")).contains("savevm session-current"));
        rejects("qmp arbitrary command rejected", () -> QmpProtocol.execute("migrate"));
        rejects("qmp raw monitor injection rejected", () -> QmpProtocol.execute("human-monitor-command", new JSONObject().put("command-line", "stop; quit")));
        rejects("qmp blockcommit rejected", () -> QmpProtocol.execute("human-monitor-command", new JSONObject().put("command-line", "block commit all")));
        check("qmp return parsed", "running".equals(((JSONObject) QmpProtocol.parseResponse("{\"return\":{\"status\":\"running\",\"singlestep\":false}}", null)).getString("status")));
        QmpProtocol.Event[] ev = new QmpProtocol.Event[1];
        check("qmp event surfaced", QmpProtocol.parseResponse("{\"event\":\"SHUTDOWN\",\"data\":{\"guest\":true}}", ev) == null && "SHUTDOWN".equals(ev[0].name));
        try { QmpProtocol.parseResponse("{\"error\":{\"class\":\"GenericError\",\"desc\":\"boom\"}}", null); throw new AssertionError("qmp error must throw"); }
        catch (QmpProtocol.QmpError e) { check("qmp error classified", "GenericError".equals(e.cls)); }

        System.out.println("NEXT_CORE_TESTS_PASS=" + checks);
    }

    private static File writeBytes(Path dir, String name, byte[] data) throws IOException {
        File f = dir.resolve(name).toFile(); Files.write(f.toPath(), data); return f;
    }
}
