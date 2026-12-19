// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.core.qcow2;

/**
 * Hard limits for virtual disks. DISK_BYTES is an upper safety bound on the
 * VIRTUAL capacity accepted by the validator — never a size we impose on the
 * user's disk: a 40 GiB user disk keeps 40 GiB (spec: never shrink or reshape
 * the user's image). qcow2 grows only with data actually written.
 */
public final class MediaSpec {
    private MediaSpec() {}
    /** Maximum accepted virtual capacity: 512 GiB. */
    public static final long DISK_BYTES = 512L << 30;
    /** Required qcow2 cluster size for the engine profile: 64 KiB. */
    public static final int CLUSTER_BITS = 16;
    public static final int CLUSTER = 1 << CLUSTER_BITS;
}
