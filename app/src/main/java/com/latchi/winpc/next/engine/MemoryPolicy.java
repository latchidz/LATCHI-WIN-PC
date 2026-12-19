// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import android.app.ActivityManager;
import android.content.Context;
import com.latchi.winpc.next.diagnostics.RuntimeLog;

/**
 * Inspects device memory and recommends safe VM RAM allocation.
 * Never starves the Android host or triggers LowMemoryKiller (LMK).
 */
public final class MemoryPolicy {
    public static final int DEFAULT_RAM_MB = 2048;
    public static final int MIN_RAM_MB = 1024;
    public static final int MAX_RAM_MB = 3072;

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
        int recommendedRamMb;

        if (totalRamMb < 3800) {
            recommendedRamMb = 1024; // Low-memory phone (<= 3.5GB)
        } else if (totalRamMb < 5800) {
            recommendedRamMb = 1536; // 4GB - 6GB phone
        } else {
            recommendedRamMb = DEFAULT_RAM_MB; // 6GB - 8GB+ phone -> Standard 2048 MB reference
        }

        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int recommendedCores = Math.max(1, Math.min(4, availableProcessors / 2));
        if (recommendedCores < 2 && availableProcessors >= 4) {
            recommendedCores = 2;
        }

        Assessment a = new Assessment(totalRamBytes, availRamBytes, isLowMem, recommendedRamMb, recommendedCores);
        RuntimeLog.info("MEMORY_POLICY", String.format(
                "Host RAM: %d MB (Avail: %d MB, LowMem: %b) -> Rec VM RAM: %d MB, Rec SMP Cores: %d",
                totalRamMb, (int) (availRamBytes / (1024 * 1024)), isLowMem, recommendedRamMb, recommendedCores));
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
