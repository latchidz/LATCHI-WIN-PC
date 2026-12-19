// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.app.ActivityManager;
import android.content.Context;
import com.latchi.winpc.next.diagnostics.RuntimeLog;

/**
 * Inspects host device memory and calculates safe VM RAM allocation.
 * Anchored to the reference 2048 MB / 2 vCPUs baseline with smart headroom checks
 * to prevent host memory starvation or LowMemoryKiller (LMK) triggers.
 */
public final class MemoryPolicy {
    public static final int DEFAULT_RAM_MB = 2048;
    public static final int DEFAULT_CORES = 2;
    public static final int MIN_RAM_MB = 1024;
    public static final int MAX_RAM_MB = 3072;
    public static final int MIN_HOST_HEADROOM_MB = 1536;

    private MemoryPolicy() {}

    public static Assessment assess(Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        long totalRamBytes = 0;
        long availRamBytes = 0;
        boolean isLowMem = false;

        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            totalRamBytes = mi.totalMem;
            availRamBytes = mi.availMem;
            isLowMem = mi.lowMemory;
        }

        int totalRamMb = (int) (totalRamBytes / (1024 * 1024));
        int availRamMb = (int) (availRamBytes / (1024 * 1024));
        int recommendedRamMb = DEFAULT_RAM_MB;

        // Headroom assessment
        if (totalRamMb < 3800 || availRamMb < MIN_HOST_HEADROOM_MB) {
            recommendedRamMb = MIN_RAM_MB; // Constrained host (<= 3.5GB or low available)
        } else if (totalRamMb < 5800) {
            recommendedRamMb = Math.min(DEFAULT_RAM_MB, 1536);
        } else {
            recommendedRamMb = DEFAULT_RAM_MB; // Reference 2048 MB
        }

        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int recommendedCores = DEFAULT_CORES;
        if (availableProcessors <= 2) {
            recommendedCores = 1;
        } else {
            recommendedCores = DEFAULT_CORES;
        }

        Assessment a = new Assessment(totalRamBytes, availRamBytes, isLowMem, recommendedRamMb, recommendedCores);
        RuntimeLog.info("MEMORY_POLICY", String.format(
                "Host RAM: %d MB (Avail: %d MB, LowMem: %b) -> Baseline VM RAM: %d MB, SMP Cores: %d",
                totalRamMb, availRamMb, isLowMem, recommendedRamMb, recommendedCores));
        return a;
    }

    public static final class Assessment {
        public final long totalBytes;
        public final long availBytes;
        public final boolean lowMemory;
        public final int recommendedRamMb;
        public final int recommendedCores;

        public Assessment(long total, long avail, boolean low, int ram, int cores) {
            this.totalBytes = total;
            this.availBytes = avail;
            this.lowMemory = low;
            this.recommendedRamMb = ram;
            this.recommendedCores = cores;
        }
    }
}
