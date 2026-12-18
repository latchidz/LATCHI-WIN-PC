// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.core.qcow2;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Minimal audited QCOW2 v3 creation and READ-ONLY structural/refcount checking.
 * No image is resized/repaired/replaced by this class. Backing images are never accepted.
 * Internal snapshots (savevm "ready"/"last") are accepted only when the caller opts in;
 * the deep refcount walk is snapshot-unaware and is honestly skipped while snapshots exist.
 */
public final class Qcow2 {
    public static final int CLUSTER = 65536;
    private static final long MASK = 0x00fffffffffffe00L;
    public static final class Info {
        public final long virtualBytes, fileBytes; public final boolean dirty; public final int snapshots;
        Info(long v, long f, boolean d) { this(v, f, d, 0); }
        Info(long v, long f, boolean d, int s) { virtualBytes = v; fileBytes = f; dirty = d; snapshots = s; }
    }
    public static final class Snapshot {
        public final String name; public final long vmStateSize; public final long dateSec;
        Snapshot(String n, long s, long d) { name = n; vmStateSize = s; dateSec = d; }
    }
    private Qcow2() {}
    public static void create(File target, long virtualBytes) throws IOException {
        if (target.exists()) throw new IOException("DISK_ALREADY_EXISTS_NOT_OVERWRITTEN");
        if (virtualBytes <= 0 || virtualBytes > MediaSpec.DISK_BYTES || virtualBytes % 512 != 0) throw new IOException("INVALID_VIRTUAL_CAPACITY");
        File parent = target.getAbsoluteFile().getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("DISK_DIRECTORY_UNAVAILABLE");
        File staging = new File(parent, target.getName() + ".creating");
        // Exclusive creation also prevents a second install worker from replacing a staged disk.
        if (!staging.createNewFile()) throw new IOException("INCOMPLETE_DISK_CREATION_REQUIRES_RECOVERY");
        boolean success = false;
        try {
            try (RandomAccessFile f = new RandomAccessFile(staging, "rw")) {
                f.setLength(4L * CLUSTER);
                f.writeInt(0x514649fb); f.writeInt(3); f.writeLong(0); f.writeInt(0); f.writeInt(16);
                f.writeLong(virtualBytes); f.writeInt(0);
                f.writeInt((int)((virtualBytes + (1L << 29) - 1) >>> 29));
                f.writeLong(3L * CLUSTER); f.writeLong(CLUSTER); f.writeInt(1); f.writeInt(0); f.writeLong(0);
                f.writeLong(0); f.writeLong(0); f.writeLong(0); f.writeInt(4); f.writeInt(104);
                f.seek(CLUSTER); f.writeLong(2L * CLUSTER);
                f.seek(2L * CLUSTER); for (int n = 0; n < 4; n++) f.writeShort(1);
                f.getFD().sync();
            }
            check(staging, true);
            // No REPLACE_EXISTING: a working image must never be overwritten by install/recovery.
            Files.move(staging.toPath(), target.toPath()); success = true;
        } finally { if (!success && staging.length() == 0) staging.delete(); }
    }
    public static Info check(File file, boolean deep) throws IOException { return check(file, deep, false); }
    public static Info check(File file, boolean deep, boolean allowSnapshots) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            long length = f.length();
            if (length < 4L * CLUSTER || length > MediaSpec.DISK_BYTES + (1L << 30)) throw new IOException("QCOW2_FILE_LENGTH_INVALID");
            if (f.readInt() != 0x514649fb || f.readInt() != 3) throw new IOException("QCOW2_V3_REQUIRED");
            if (f.readLong() != 0 || f.readInt() != 0) throw new IOException("QCOW2_BACKING_FILE_FORBIDDEN");
            if (f.readInt() != 16) throw new IOException("QCOW2_CLUSTER_SIZE_UNSUPPORTED");
            long size = f.readLong();
            if (size <= 0 || size > MediaSpec.DISK_BYTES || size % 512 != 0) throw new IOException("QCOW2_CAPACITY_INVALID");
            if (f.readInt() != 0) throw new IOException("QCOW2_ENCRYPTION_UNSUPPORTED");
            int l1Size = f.readInt(); long l1Offset = f.readLong(), refOffset = f.readLong();
            int refClusters = f.readInt(); int snapshots = f.readInt(); long snapshotOffset = f.readLong();
            long incompat = f.readLong(), compat = f.readLong(), autoclear = f.readLong();
            int refOrder = f.readInt(), header = f.readInt();
            int expectedL1 = (int)((size + (1L << 29) - 1) >>> 29);
            // compat bit0 (lazy_refcounts) is written by every documented PC-builder command and is
            // safe for readers; autoclear bits are defined by the spec as safely ignorable. Header
            // extensions stay rejected (header==104): a compression-type extension could mean zstd
            // clusters this build cannot read. incompat allows only the dirty bit.
            if (l1Size != expectedL1 || refOrder != 4 || header != 104
                    || (incompat & ~1L) != 0 || (compat & ~1L) != 0 || refClusters < 1 || refClusters > 16)
                throw new IOException("QCOW2_FEATURES_OR_HEADER_UNSUPPORTED");
            if (snapshots != 0 && !allowSnapshots) throw new IOException("QCOW2_FEATURES_OR_HEADER_UNSUPPORTED");
            if (snapshots < 0 || snapshots > 8) throw new IOException("QCOW2_SNAPSHOT_COUNT_INVALID");
            if (snapshots == 0 && snapshotOffset != 0) throw new IOException("QCOW2_FEATURES_OR_HEADER_UNSUPPORTED");
            if (snapshots > 0) {
                if (snapshotOffset < CLUSTER || snapshotOffset > length - 8) throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
                parseSnapshots(f, snapshotOffset, snapshots, length); // validate table structure/ranges
            }
            checkRange(l1Offset, ((l1Size * 8L + CLUSTER - 1) / CLUSTER) * CLUSTER, length);
            checkRange(refOffset, refClusters * (long)CLUSTER, length);
            Info result = new Info(size, length, (incompat & 1) != 0, snapshots);
            // The refcount walk below is not snapshot-aware; never pretend a deep check happened.
            if (!deep || snapshots != 0) return result;
            int clusterCount = (int)((length + CLUSTER - 1) / CLUSTER);
            int[] used = new int[clusterCount]; used[0] = 1;
            mark(used, l1Offset, (l1Size * 8L + CLUSTER - 1) / CLUSTER);
            mark(used, refOffset, refClusters);
            long[] refs = new long[refClusters * CLUSTER / 8];
            f.seek(refOffset); for (int i = 0; i < refs.length; i++) refs[i] = f.readLong();
            for (long ref : refs) if (ref != 0) { checkRange(ref, CLUSTER, length); mark(used, ref, 1); }
            long[] l1 = new long[l1Size]; f.seek(l1Offset);
            for (int i = 0; i < l1.length; i++) l1[i] = f.readLong();
            for (long entry : l1) {
                if (entry == 0) continue;
                if ((entry & ~(MASK | Long.MIN_VALUE)) != 0) throw new IOException("QCOW2_L1_FLAGS_INVALID");
                long l2 = entry & MASK; checkRange(l2, CLUSTER, length); mark(used, l2, 1);
                f.seek(l2); long[] l2Entries = new long[CLUSTER / 8];
                for (int i = 0; i < l2Entries.length; i++) l2Entries[i] = f.readLong();
                for (long dataEntry : l2Entries) {
                    if (dataEntry == 0 || dataEntry == 1) continue; // unallocated / zero cluster
                    if ((dataEntry & ~(MASK | Long.MIN_VALUE | 1L)) != 0) throw new IOException("QCOW2_COMPRESSED_OR_L2_FLAGS_UNSUPPORTED");
                    long offset = dataEntry & MASK; checkRange(offset, CLUSTER, length); mark(used, offset, 1);
                }
            }
            // Compare every physical cluster's refcount, including detecting leaked allocated clusters.
            long currentBlock = -1; int[] counts = new int[CLUSTER / 2];
            for (int i = 0; i < clusterCount; i++) {
                int tableIndex = i / (CLUSTER / 2);
                long block = tableIndex < refs.length ? refs[tableIndex] : 0;
                if (block != currentBlock) {
                    if (block == 0) Arrays.fill(counts, 0);
                    else { f.seek(block); for (int j = 0; j < counts.length; j++) counts[j] = f.readUnsignedShort(); }
                    currentBlock = block;
                }
                if (counts[i % counts.length] != used[i]) throw new IOException("QCOW2_REFCOUNT_MISMATCH");
            }
            return result;
        } catch (EOFException e) { throw new IOException("QCOW2_TRUNCATED"); }
    }
    /** Public read-only snapshot list (names + VM-state sizes), used for space checks and resume decisions. */
    public static List<Snapshot> snapshots(File file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            if (f.length() < 4L * CLUSTER || f.readInt() != 0x514649fb || f.readInt() != 3) throw new IOException("QCOW2_V3_REQUIRED");
            f.seek(60); int count = f.readInt(); long offset = f.readLong();
            if (count <= 0) return new ArrayList<>();
            if (count > 8 || offset < CLUSTER || offset > f.length() - 8) throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
            return parseSnapshots(f, offset, count, f.length());
        }
    }
    private static List<Snapshot> parseSnapshots(RandomAccessFile f, long offset, int count, long length) throws IOException {
        List<Snapshot> out = new ArrayList<>();
        long p = offset;
        for (int i = 0; i < count; i++) {
            if (p > length - 40) throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
            f.seek(p);
            int idLen = f.readInt(), nameLen = f.readInt();
            long dateSec = Integer.toUnsignedLong(f.readInt()); f.readInt(); // date_nsec
            f.readLong(); // vm_clock_nsec
            long vmState = Integer.toUnsignedLong(f.readInt());
            int extra = f.readUnsignedShort();
            if (idLen < 0 || idLen > 64 || nameLen <= 0 || nameLen > 64 || extra > 4096 || vmState > (8L << 30))
                throw new IOException("QCOW2_SNAPSHOT_ENTRY_INVALID");
            byte[] id = new byte[idLen], name = new byte[nameLen]; f.readFully(id); f.readFully(name);
            String n = new String(name, java.nio.charset.StandardCharsets.UTF_8);
            if (!n.matches("[a-z][a-z0-9-]{0,31}")) throw new IOException("QCOW2_SNAPSHOT_NAME_INVALID");
            out.add(new Snapshot(n, vmState, dateSec));
            long entry = 30 + idLen + nameLen + extra; entry = (entry + 7) & ~7L;
            p += entry;
            if (i < count - 1 && p > length - 40) throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
        }
        return out;
    }
    private static void checkRange(long offset, long bytes, long length) throws IOException {
        if (offset < CLUSTER || offset % CLUSTER != 0 || bytes <= 0 || offset > length - bytes)
            throw new IOException("QCOW2_OFFSET_OUT_OF_BOUNDS");
    }
    private static void mark(int[] used, long offset, long clusters) throws IOException {
        long first = offset / CLUSTER;
        if (first < 0 || first + clusters > used.length) throw new IOException("QCOW2_CLUSTER_OUT_OF_BOUNDS");
        for (int i = 0; i < clusters; i++) if (++used[(int)first + i] > 65535) throw new IOException("QCOW2_REFCOUNT_OVERFLOW");
    }

    /** Header facts shown at first-run recognition; deep structural check happens after import. */
    public static final class Header {
        public final long virtualBytes;
        public final boolean dirty, lazyRefcounts;
        public final int snapshots;
        Header(long v, boolean d, boolean l, int s) { virtualBytes = v; dirty = d; lazyRefcounts = l; snapshots = s; }
    }

    /**
     * Parses the fixed 104-byte qcow2 header from any stream (SAF/ContentResolver
     * safe: sequential read, no seeking). Recognizes by CONTENT, not extension.
     * Applies the same feature policy as check(): qcow2 v3, no backing file,
     * 64KiB clusters, no encryption, no unknown incompatible bits, compatible
     * bits limited to lazy_refcounts, refcount order 4, header length 104.
     */
    public static Header inspectHeader(java.io.InputStream in) throws IOException {
        byte[] h = new byte[104];
        int off = 0;
        while (off < h.length) {
            int r = in.read(h, off, h.length - off);
            if (r < 0) throw new IOException("QCOW2_HEADER_TRUNCATED");
            off += r;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.BIG_ENDIAN);
        if (b.getInt() != 0x514649fb || b.getInt() != 3) throw new IOException("QCOW2_V3_REQUIRED");
        if (b.getLong() != 0 || b.getInt() != 0) throw new IOException("UNSUPPORTED_BACKING_FILE");
        if (b.getInt() != 16) throw new IOException("QCOW2_CLUSTER_SIZE_UNSUPPORTED");
        long size = b.getLong();
        if (size <= 0 || size > MediaSpec.DISK_BYTES || size % 512 != 0) throw new IOException("QCOW2_CAPACITY_INVALID");
        if (b.getInt() != 0) throw new IOException("QCOW2_ENCRYPTION_UNSUPPORTED");
        int l1Size = b.getInt(); b.getLong(); b.getLong(); // l1Size, l1Offset, refOffset
        int refClusters = b.getInt(); int snapshots = b.getInt(); long snapshotOffset = b.getLong();
        long incompat = b.getLong(), compat = b.getLong(), autoclear = b.getLong();
        int refOrder = b.getInt(), headerLen = b.getInt();
        int expectedL1 = (int) ((size + (1L << 29) - 1) >>> 29);
        if (l1Size != expectedL1 || refOrder != 4 || headerLen != 104
                || (incompat & ~1L) != 0 || (compat & ~1L) != 0 || refClusters < 1 || refClusters > 16)
            throw new IOException("QCOW2_FEATURES_OR_HEADER_UNSUPPORTED");
        if (snapshots < 0 || snapshots > 8) throw new IOException("QCOW2_SNAPSHOT_COUNT_INVALID");
        if (snapshots == 0 && snapshotOffset != 0) throw new IOException("QCOW2_FEATURES_OR_HEADER_UNSUPPORTED");
        return new Header(size, (incompat & 1) != 0, (compat & 1) != 0, snapshots);
    }
}
