package com.latchi.winpc.next.core.rfb;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Minimal RFB 3.8 (VNC) client protocol core — no Android dependencies, host-testable.
 *
 * The engine bundle (QubeVM QEMU 7.2.22) ships a full VNC server: the pinned
 * libqemu-system-x86_64.so contains "RFB 003.008", the VNC auth tracepoints and the
 * QMP change-vnc-password/query-vnc commands (verified against the engine.lock.json
 * sha256). QEMU is launched with "-display none -vnc unix:<run>/vnc.sock", so the
 * trust boundary is the app-private unix socket: security type "None" is the only
 * acceptable type here. QEMU disconnects clients that cannot handle desktop resizes,
 * so DesktopSize (-223) is advertised and handled. Raw + CopyRect are the pixel
 * encodings; both are mandatory for QEMU interop. Threading/lifecycle (surface lock,
 * reconnect) lives in the Android layer above; this class is pure protocol.
 */
public final class RfbProtocol {
    public static final int ENC_RAW = 0;
    public static final int ENC_COPYRECT = 1;
    public static final int ENC_DESKTOP_SIZE = -223;
    public static final byte[] VERSION = "RFB 003.008\n".getBytes(StandardCharsets.US_ASCII);

    private RfbProtocol() {}

    /** Guest framebuffer (ARGB_8888 ints). Mutable: DesktopSize pseudo-rects resize it. */
    public static final class Framebuffer {
        public int width, height;
        public int[] px;
        public boolean resized;
        public Framebuffer(int w, int h) { resize(w, h); resized = false; }
        public void resize(int w, int h) { width = w; height = h; px = new int[w * h]; resized = true; }
    }

    public static final class ServerInit {
        public final int width, height;
        public final String name;
        ServerInit(int w, int h, String n) { width = w; height = h; name = n; }
    }

    // ---- handshake (client is the initiator after server version) ----

    public static void readServerVersion(InputStream in) throws IOException {
        String s = new String(readFully(in, 12), StandardCharsets.US_ASCII);
        if (!s.startsWith("RFB 003.00")) throw new IOException("RFB_VERSION_UNSUPPORTED:" + s.trim());
    }

    /** Chooses security type None (1); the unix socket is the access control. */
    public static byte[] readSecurityTypesAndChoose(InputStream in) throws IOException {
        int n = in.read();
        if (n < 0) throw new EOFException("RFB_SECURITY_EOF");
        if (n == 0) {
            long len = readU32(in);
            byte[] r = readFully(in, (int) Math.min(len, 4096));
            throw new IOException("RFB_SECURITY_REJECTED:" + new String(r, StandardCharsets.UTF_8));
        }
        byte[] types = readFully(in, n);
        for (byte t : types) if (t == 1) return new byte[]{1};
        throw new IOException("RFB_SECURITY_NONE_UNAVAILABLE:" + Arrays.toString(types));
    }

    public static void readSecurityResult(InputStream in) throws IOException {
        if (readU32(in) != 0) {
            long len = readU32(in);
            byte[] msg = readFully(in, (int) Math.min(len, 4096));
            throw new IOException("RFB_SECURITY_FAILED:" + new String(msg, StandardCharsets.UTF_8));
        }
    }

    public static byte[] clientInit() { return new byte[]{1}; } // shared session

    public static ServerInit readServerInit(InputStream in) throws IOException {
        int w = readU16(in), h = readU16(in);
        readFully(in, 16); // server pixel format is superseded by our SetPixelFormat
        long nameLen = readU32(in);
        String name = new String(readFully(in, (int) Math.min(nameLen, 1024)), StandardCharsets.UTF_8);
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) throw new IOException("RFB_DESKTOP_SIZE_INVALID:" + w + "x" + h);
        return new ServerInit(w, h, name);
    }

    // ---- client messages ----

    /** 32bpp depth-24 true colour, little-endian, (r<<16)|(g<<8)|b — matches Android ARGB_8888. */
    public static byte[] setPixelFormat() {
        return new byte[]{0, 0, 0, 0, 32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0};
    }

    public static byte[] setEncodings() {
        return new byte[]{2, 0, 0, 3, 0, 0, 0, ENC_COPYRECT, 0, 0, 0, ENC_RAW,
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) (ENC_DESKTOP_SIZE & 0xFF)};
    }

    public static byte[] framebufferUpdateRequest(boolean incremental, int x, int y, int w, int h) {
        return new byte[]{3, (byte) (incremental ? 1 : 0), (byte) (x >> 8), (byte) x,
                (byte) (y >> 8), (byte) y, (byte) (w >> 8), (byte) w, (byte) (h >> 8), (byte) h};
    }

    public static byte[] keyEvent(boolean down, long keysym) {
        return new byte[]{4, (byte) (down ? 1 : 0), 0, 0,
                (byte) (keysym >> 24), (byte) (keysym >> 16), (byte) (keysym >> 8), (byte) keysym};
    }

    public static byte[] pointerEvent(int buttonMask, int x, int y) {
        return new byte[]{5, (byte) buttonMask, (byte) (x >> 8), (byte) x, (byte) (y >> 8), (byte) y};
    }

    // ---- server messages ----

    /** @return number of update rectangles applied (0 for non-update messages). */
    public static int readServerMessage(InputStream in, Framebuffer fb) throws IOException {
        int type = in.read();
        if (type < 0) throw new EOFException("RFB_EOF");
        switch (type) {
            case 0: return readFramebufferUpdate(in, fb);
            case 1: { // SetColourMapEntries (never sent after our true-color SetPixelFormat; skip defensively)
                in.read(); readU16(in); int n = readU16(in); skipFully(in, n * 6L); return 0; }
            case 2: return 0; // Bell
            case 3: { // ServerCutText
                in.read(); in.read(); in.read(); long len = readU32(in); skipFully(in, Math.min(len, 16L << 20)); return 0; }
            default: throw new IOException("RFB_MESSAGE_UNKNOWN:" + type);
        }
    }

    private static int readFramebufferUpdate(InputStream in, Framebuffer fb) throws IOException {
        in.read(); // padding
        int n = readU16(in);
        for (int i = 0; i < n; i++) {
            int x = readU16(in), y = readU16(in), w = readU16(in), h = readU16(in);
            long enc = readS32(in);
            if (enc == ENC_DESKTOP_SIZE) {
                if (w <= 0 || h <= 0 || w > 8192 || h > 8192) throw new IOException("RFB_DESKTOP_SIZE_INVALID:" + w + "x" + h);
                fb.resize(w, h);
                continue;
            }
            if (w < 0 || h < 0 || x + w > fb.width || y + h > fb.height) throw new IOException("RFB_RECT_OUT_OF_BOUNDS");
            if (enc == ENC_RAW) {
                byte[] data = readFully(in, w * h * 4);
                int o = 0;
                for (int yy = 0; yy < h; yy++) {
                    int base = (y + yy) * fb.width + x;
                    for (int xx = 0; xx < w; xx++) {
                        int b = data[o++] & 0xFF, g = data[o++] & 0xFF, r = data[o++] & 0xFF;
                        o++; // padding byte
                        fb.px[base + xx] = 0xFF000000 | (r << 16) | (g << 8) | b;
                    }
                }
            } else if (enc == ENC_COPYRECT) {
                int sx = readU16(in), sy = readU16(in);
                if (sx + w > fb.width || sy + h > fb.height) throw new IOException("RFB_RECT_OUT_OF_BOUNDS");
                int[] tmp = new int[w * h]; // overlap-safe: snapshot source region first
                for (int yy = 0; yy < h; yy++)
                    System.arraycopy(fb.px, (sy + yy) * fb.width + sx, tmp, yy * w, w);
                for (int yy = 0; yy < h; yy++)
                    System.arraycopy(tmp, yy * w, fb.px, (y + yy) * fb.width + x, w);
            } else {
                throw new IOException("RFB_ENCODING_UNSUPPORTED:" + enc);
            }
        }
        return n;
    }

    // ---- wire helpers ----

    static int readU16(InputStream in) throws IOException {
        int a = in.read(), b = in.read();
        if ((a | b) < 0) throw new EOFException("RFB_EOF");
        return (a << 8) | b;
    }

    static long readU32(InputStream in) throws IOException {
        long v = readS32(in);
        return v & 0xFFFFFFFFL;
    }

    static long readS32(InputStream in) throws IOException {
        int a = in.read(), b = in.read(), c = in.read(), d = in.read();
        if ((a | b | c | d) < 0) throw new EOFException("RFB_EOF");
        return (a << 24) | (b << 16) | (c << 8) | d;
    }

    static byte[] readFully(InputStream in, int n) throws IOException {
        if (n < 0 || n > (64 << 20)) throw new IOException("RFB_READ_SIZE_INVALID:" + n);
        byte[] out = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(out, off, n - off);
            if (r < 0) throw new EOFException("RFB_EOF");
            off += r;
        }
        return out;
    }

    static void skipFully(InputStream in, long n) throws IOException {
        byte[] buf = new byte[8192];
        while (n > 0) {
            long r = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (r < 0) throw new EOFException("RFB_EOF");
            n -= r;
        }
    }
}
