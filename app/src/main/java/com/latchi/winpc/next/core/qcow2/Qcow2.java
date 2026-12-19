// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.core.qcow2;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Audited QCOW2 v2 and v3 creation and READ-ONLY structural/refcount checking.
 * No image is resized/repaired/replaced by this class. Backing images are never accepted.
 * Internal snapshots are accepted only when the caller opts in;
 * the deep refcount walk is snapshot-unaware and is honestly skipped while snapshots exist.
 */
public final class Qcow2 {
    public static final int CLUSTER = 65536;
    private static final long MASK = 0x00fffffffffffe00L;

    public static final class Info {
        public final long virtualBytes, fileBytes;
        public final boolean dirty;
        public final int snapshots;
        Info(long v, long f, boolean d) { this(v, f, d, 0); }
        Info(long v, long f, boolean d, int s) { virtualBytes = v; fileBytes = f; dirty = d; snapshots = s; }
    }

    public static final class Snapshot {
        public final String name;
        public final long vmStateSize;
        public final long dateSec;
        Snapshot(String n, long s, long d) { name = n; vmStateSize = s; dateSec = d; }
    }

    private Qcow2() {}

    public static void create(File target, long virtualBytes) throws IOException {
        if (target.exists()) throw new IOException("DISK_ALREADY_EXISTS_NOT_OVERWRITTEN");
        if (virtualBytes <= 0 || virtualBytes > MediaSpec.DISK_BYTES || virtualBytes % 512 != 0)
            throw new IOException("INVALID_VIRTUAL_CAPACITY");
        File parent = target.getAbsoluteFile().getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("DISK_DIRECTORY_UNAVAILABLE");
        File staging = new File(parent, target.getName() + ".creating");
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
            Files.move(staging.toPath(), target.toPath());
            success = true;
        } finally {
            if (!success && staging.length() == 0) staging.delete();
        }
    }

    public static Info check(File file, boolean deep) throws IOException {
        return check(file, deep, false);
    }

    public static Info check(File file, boolean deep, boolean allowSnapshots) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            long length = f.length();
            if (length < 4L * CLUSTER || length > MediaSpec.DISK_BYTES + (1L << 30))
                throw new IOException("QCOW2_FILE_LENGTH_INVALID");
            int magic = f.readInt();
            int version = f.readInt();
            if (magic != 0x514649fb)
                throw new IOException("QCOW2_MAGIC_INVALID: 0x" + Integer.toHexString(magic));
            if (version != 2 && version != 3)
                throw new IOException("QCOW2_VERSION_UNSUPPORTED: v" + version + " (only v2 and v3 supported)");
            long backingOffset = f.readLong();
            int backingSize = f.readInt();
            if (backingOffset != 0 || backingSize != 0)
                throw new IOException("QCOW2_BACKING_FILE_FORBIDDEN");
            int clusterBits = f.readInt();
            if (clusterBits != 16)
                throw new IOException("QCOW2_CLUSTER_SIZE_UNSUPPORTED: " + clusterBits + " (expected 16 = 64KB)");
            long size = f.readLong();
            if (size <= 0 || size > MediaSpec.DISK_BYTES || size % 512 != 0)
                throw new IOException("QCOW2_CAPACITY_INVALID: " + size);
            int crypt = f.readInt();
            if (crypt != 0)
                throw new IOException("QCOW2_ENCRYPTION_UNSUPPORTED: " + crypt);
            int l1Size = f.readInt();
            long l1Offset = f.readLong();
            long refOffset = f.readLong();
            int refClusters = f.readInt();
            int snapshots = f.readInt();
            long snapshotOffset = f.readLong();

            int expectedL1 = (int)((size + (1L << 29) - 1) >>> 29);
            if (l1Size < expectedL1)
                throw new IOException("QCOW2_L1_TOO_SMALL: l1Size=" + l1Size + " < exp=" + expectedL1);
            if (refClusters < 1)
                throw new IOException("QCOW2_REFCOUNT_TABLE_INVALID: refClusters=" + refClusters);

            long incompat = 0, compat = 0, autoclear = 0;
            int refOrder = 4, header = 72;
            if (version == 3) {
                incompat = f.readLong();
                compat = f.readLong();
                autoclear = f.readLong();
                refOrder = f.readInt();
                header = f.readInt();
                if (refOrder != 4)
                    throw new IOException("QCOW2_REFCOUNT_ORDER_UNSUPPORTED: " + refOrder);
                // QCOW2 v3 headers are at least 104 bytes and multiples of 8 (e.g. 104, 112 with compression_type).
                if (header < 104 || (header % 8) != 0)
                    throw new IOException("QCOW2_HEADER_LENGTH_INVALID: " + header);
                if ((incompat & ~1L) != 0) {
                    if ((incompat & 2L) != 0) throw new IOException("QCOW2_CORRUPT_FLAG_SET");
                    if ((incompat & 4L) != 0) throw new IOException("QCOW2_EXTERNAL_DATA_FILE_UNSUPPORTED");
                    if ((incompat & 8L) != 0) throw new IOException("QCOW2_COMPRESSION_TYPE_UNSUPPORTED");
                    if ((incompat & 16L) != 0) throw new IOException("QCOW2_EXTENDED_L2_UNSUPPORTED");
                    throw new IOException("QCOW2_INCOMPATIBLE_FEATURES_UNSUPPORTED: 0x" + Long.toHexString(incompat));
                }
            }

            if (snapshots != 0 && !allowSnapshots)
                throw new IOException("QCOW2_SNAPSHOTS_NOT_PERMITTED");
            if (snapshots < 0 || snapshots > 64)
                throw new IOException("QCOW2_SNAPSHOT_COUNT_INVALID: " + snapshots);
            if (snapshots == 0 && snapshotOffset != 0)
                throw new IOException("QCOW2_SNAPSHOT_OFFSET_INVALID");
            if (snapshots > 0) {
                if (snapshotOffset < CLUSTER || snapshotOffset > length - 8)
                    throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
                parseSnapshots(f, snapshotOffset, snapshots, length);
            }

            checkRange(l1Offset, ((l1Size * 8L + CLUSTER - 1) / CLUSTER) * CLUSTER, length);
            checkRange(refOffset, refClusters * (long)CLUSTER, length);

            Info result = new Info(size, length, (incompat & 1) != 0, snapshots);
            if (!deep || snapshots != 0) return result;

            int clusterCount = (int)((length + CLUSTER - 1) / CLUSTER);
            int[] used = new int[clusterCount];
            used[0] = 1;
            mark(used, l1Offset, (l1Size * 8L + CLUSTER - 1) / CLUSTER);
            mark(used, refOffset, refClusters);
            long[] refs = new long[refClusters * CLUSTER / 8];
            f.seek(refOffset);
            for (int i = 0; i < refs.length; i++) refs[i] = f.readLong();
            for (long ref : refs) {
                if (ref != 0) {
                    checkRange(ref, CLUSTER, length);
                    mark(used, ref, 1);
                }
            }
            long[] l1 = new long[l1Size];
            f.seek(l1Offset);
            for (int i = 0; i < l1.length; i++) l1[i] = f.readLong();
            for (long entry : l1) {
                if (entry == 0) continue;
                if ((entry & ~(MASK | Long.MIN_VALUE)) != 0) throw new IOException("QCOW2_L1_FLAGS_INVALID");
                long l2 = entry & MASK;
                checkRange(l2, CLUSTER, length);
                mark(used, l2, 1);
                f.seek(l2);
                long[] l2Entries = new long[CLUSTER / 8];
                for (int i = 0; i < l2Entries.length; i++) l2Entries[i] = f.readLong();
                for (long dataEntry : l2Entries) {
                    if (dataEntry == 0 || dataEntry == 1) continue;
                    if ((dataEntry & ~(MASK | Long.MIN_VALUE | 1L)) != 0)
                        throw new IOException("QCOW2_COMPRESSED_OR_L2_FLAGS_UNSUPPORTED");
                    long offset = dataEntry & MASK;
                    checkRange(offset, CLUSTER, length);
                    mark(used, offset, 1);
                }
            }

            long currentBlock = -1;
            int[] counts = new int[CLUSTER / 2];
            for (int i = 0; i < clusterCount; i++) {
                int tableIndex = i / (CLUSTER / 2);
                long block = tableIndex < refs.length ? refs[tableIndex] : 0;
                if (block != currentBlock) {
                    if (block == 0) Arrays.fill(counts, 0);
                    else {
                        f.seek(block);
                        for (int j = 0; j < counts.length; j++) counts[j] = f.readUnsignedShort();
                    }
                    currentBlock = block;
                }
                if (counts[i % counts.length] != used[i]) throw new IOException("QCOW2_REFCOUNT_MISMATCH");
            }
            return result;
        } catch (EOFException e) {
            throw new IOException("QCOW2_TRUNCATED");
        }
    }

    public static List<Snapshot> snapshots(File file) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            if (f.length() < 4L * CLUSTER) throw new IOException("QCOW2_FILE_TOO_SHORT");
            int magic = f.readInt();
            int version = f.readInt();
            if (magic != 0x514649fb) throw new IOException("QCOW2_MAGIC_INVALID");
            if (version != 2 && version != 3) throw new IOException("QCOW2_VERSION_UNSUPPORTED");
            f.seek(60);
            int count = f.readInt();
            long offset = f.readLong();
            if (count <= 0) return new ArrayList<>();
            if (count > 64 || offset < CLUSTER || offset > f.length() - 8)
                throw new IOException("QCOW2_SNAPSHOT_TABLE_OUT_OF_BOUNDS");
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
            long dateSec = Integer.toUnsignedLong(f.readInt()); f.readInt();
            f.readLong();
            long vmState = Integer.toUnsignedLong(f.readInt());
            int extra = f.readUnsignedShort();
            if (idLen < 0 || idLen > 64 || nameLen <= 0 || nameLen > 64 || extra > 4096 || vmState > (8L << 30))
                throw new IOException("QCOW2_SNAPSHOT_ENTRY_INVALID");
            byte[] id = new byte[idLen], name = new byte[nameLen];
            f.readFully(id); f.readFully(name);
            String n = new String(name, java.nio.charset.StandardCharsets.UTF_8);
            if (!n.matches("[a-zA-Z0-9_-]{1,64}")) throw new IOException("QCOW2_SNAPSHOT_NAME_INVALID");
            out.add(new Snapshot(n, vmState, dateSec));
            long entry = 30 + idLen + nameLen + extra;
            entry = (entry + 7) & ~7L;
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
        for (int i = 0; i < clusters; i++) {
            if (++used[(int)first + i] > 65535) throw new IOException("QCOW2_REFCOUNT_OVERFLOW");
        }
    }

    /** Header facts shown at first-run recognition; deep structural check happens after import. */
    public static final class Header {
        public final int version;
        public final long virtualBytes;
        public final boolean dirty, lazyRefcounts;
        public final int snapshots;
        public final int clusterBits;
        public final int l1Size;
        public final int refcountTableClusters;
        public final int headerLength;
        public final long incompatFeatures;
        public final long compatFeatures;

        public Header(int ver, long v, boolean d, boolean l, int s, int cb, int l1, int rtc, int hl, long inc, long comp) {
            version = ver; virtualBytes = v; dirty = d; lazyRefcounts = l; snapshots = s;
            clusterBits = cb; l1Size = l1; refcountTableClusters = rtc; headerLength = hl;
            incompatFeatures = inc; compatFeatures = comp;
        }

        public Header(long v, boolean d, boolean l, int s) {
            this(3, v, d, l, s, 16, (int)((v + (1L << 29) - 1) >>> 29), 1, 104, d ? 1L : 0L, l ? 1L : 0L);
        }
    }

    /**
     * Parses the qcow2 header from any sequential stream (SAF/ContentResolver safe).
     * Recognizes both QCOW2 Version 2 (72-byte header) and Version 3 (104+ byte header).
     * Accepts modern headers with length >= 104 (including QEMU 4.2+ header_length=112).
     * Accepts lazy_refcounts and ignores unknown compatible bits per QCOW2 spec.
     * Reports unclean shutdown (dirty bit) honestly without rejecting.
     */
    public static Header inspectHeader(InputStream in) throws IOException {
        byte[] h = new byte[104];
        int off = 0;
        while (off < 72) {
            int r = in.read(h, off, 72 - off);
            if (r < 0)
                throw new IOException("QCOW2_HEADER_TRUNCATED: read " + off + " bytes, minimum required is 72");
            off += r;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.BIG_ENDIAN);
        int magic = b.getInt();
        int version = b.getInt();
        if (magic != 0x514649fb)
            throw new IOException("QCOW2_MAGIC_MISMATCH: expected 0x514649fb, got 0x" + Integer.toHexString(magic));
        if (version != 2 && version != 3)
            throw new IOException("QCOW2_VERSION_UNSUPPORTED: version=" + version + " (supported: v2, v3)");
        long backingOffset = b.getLong();
        int backingSize = b.getInt();
        if (backingOffset != 0 || backingSize != 0)
            throw new IOException("UNSUPPORTED_BACKING_FILE: backing file offset=" + backingOffset + ", size=" + backingSize);
        int clusterBits = b.getInt();
        if (clusterBits != 16)
            throw new IOException("QCOW2_CLUSTER_SIZE_UNSUPPORTED: cluster_bits=" + clusterBits + " (" + (1 << clusterBits) + " bytes, expected 64KB)");
        long size = b.getLong();
        if (size <= 0 || size > MediaSpec.DISK_BYTES || size % 512 != 0)
            throw new IOException("QCOW2_CAPACITY_INVALID: virtual size=" + size + " bytes (" + (size / (1L << 30)) + " GiB, limit=" + (MediaSpec.DISK_BYTES / (1L << 30)) + " GiB)");
        int cryptMethod = b.getInt();
        if (cryptMethod != 0)
            throw new IOException("QCOW2_ENCRYPTION_UNSUPPORTED: crypt_method=" + cryptMethod);
        int l1Size = b.getInt();
        long l1Offset = b.getLong();
        long refOffset = b.getLong();
        int refClusters = b.getInt();
        int snapshots = b.getInt();
        long snapshotOffset = b.getLong();

        int expectedL1 = (int) ((size + (1L << 29) - 1) >>> 29);
        if (l1Size < expectedL1)
            throw new IOException("QCOW2_L1_TOO_SMALL: l1Size=" + l1Size + " < expected=" + expectedL1);
        if (refClusters < 1)
            throw new IOException("QCOW2_REFCOUNT_TABLE_INVALID: refClusters=" + refClusters);
        if (snapshots < 0 || snapshots > 64)
            throw new IOException("QCOW2_SNAPSHOT_COUNT_INVALID: snapshots=" + snapshots);
        if (snapshots == 0 && snapshotOffset != 0)
            throw new IOException("QCOW2_SNAPSHOT_OFFSET_INVALID: snapshotOffset=" + snapshotOffset + " when snapshots=0");

        if (version == 2) {
            return new Header(2, size, false, false, snapshots, clusterBits, l1Size, refClusters, 72, 0L, 0L);
        }

        while (off < 104) {
            int r = in.read(h, off, 104 - off);
            if (r < 0)
                throw new IOException("QCOW2_V3_HEADER_TRUNCATED: read " + off + " bytes, expected 104");
            off += r;
        }
        b.position(72);
        long incompat = b.getLong();
        long compat = b.getLong();
        long autoclear = b.getLong();
        int refOrder = b.getInt();
        int headerLen = b.getInt();

        if (refOrder != 4)
            throw new IOException("QCOW2_REFCOUNT_ORDER_UNSUPPORTED: refcount_order=" + refOrder + " (expected 4 = 16-bit refcounts)");
        if (headerLen < 104 || (headerLen % 8) != 0)
            throw new IOException("QCOW2_HEADER_LENGTH_INVALID: header_length=" + headerLen + " (expected >= 104 and multiple of 8)");
        if ((incompat & ~1L) != 0) {
            if ((incompat & 2L) != 0)
                throw new IOException("QCOW2_CORRUPT_FLAG_SET: disk marked corrupt by previous crash (incompat bit 1)");
            if ((incompat & 4L) != 0)
                throw new IOException("QCOW2_EXTERNAL_DATA_FILE_UNSUPPORTED: disk requires external data file (incompat bit 2)");
            if ((incompat & 8L) != 0)
                throw new IOException("QCOW2_COMPRESSION_TYPE_UNSUPPORTED: disk uses non-default compression (incompat bit 3)");
            if ((incompat & 16L) != 0)
                throw new IOException("QCOW2_EXTENDED_L2_UNSUPPORTED: disk uses extended L2 subclusters (incompat bit 4)");
            throw new IOException("QCOW2_INCOMPATIBLE_FEATURES_UNSUPPORTED: incompat=0x" + Long.toHexString(incompat));
        }

        boolean dirty = (incompat & 1L) != 0;
        boolean lazy = (compat & 1L) != 0;
        return new Header(3, size, dirty, lazy, snapshots, clusterBits, l1Size, refClusters, headerLen, incompat, compat);
    }
}
