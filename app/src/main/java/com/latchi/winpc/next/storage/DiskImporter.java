// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.storage;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import com.latchi.winpc.next.core.qcow2.Qcow2;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Copies the ready user disk from SAF to app-private storage atomically with progress reporting.
 * Original file in Download is opened READ-ONLY and is never altered.
 */
public final class DiskImporter {
    public interface ProgressCallback {
        void onProgress(long bytesCopied, long totalBytes, int percent, double mbPerSec);
    }

    private DiskImporter() {}

    public static File getWorkingDisk(Context context) {
        File disksDir = new File(context.getFilesDir(), "disks");
        return new File(disksDir, "win10.qcow2");
    }

    public static boolean isDiskReady(Context context) {
        File f = getWorkingDisk(context);
        if (!f.exists() || f.length() < 65536) return false;
        try (InputStream in = new FileInputStream(f)) {
            Qcow2.Header h = Qcow2.inspectHeader(in);
            return h.virtualBytes > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static File importFromSaf(Context context, Uri sourceUri, ProgressCallback callback) throws IOException {
        ContentResolver cr = context.getContentResolver();
        long totalBytes = queryFileSize(cr, sourceUri);

        File disksDir = new File(context.getFilesDir(), "disks");
        if (!disksDir.exists() && !disksDir.mkdirs())
            throw new IOException("CANNOT_CREATE_DISKS_DIR");

        File staging = new File(disksDir, "win10.qcow2.staging");
        File target = new File(disksDir, "win10.qcow2");

        if (staging.exists()) staging.delete();

        long copied = 0;
        long startTime = System.currentTimeMillis();
        long lastReportTime = 0;

        try (InputStream in = cr.openInputStream(sourceUri);
             FileOutputStream out = new FileOutputStream(staging)) {
            if (in == null) throw new IOException("CANNOT_OPEN_SOURCE_STREAM");
            byte[] buf = new byte[1048576]; // 1 MiB buffer for high copy throughput
            int r;
            while ((r = in.read(buf)) != -1) {
                out.write(buf, 0, r);
                copied += r;
                long now = System.currentTimeMillis();
                if (now - lastReportTime >= 150 || (totalBytes > 0 && copied == totalBytes)) {
                    lastReportTime = now;
                    int percent = totalBytes > 0 ? (int) (copied * 100 / totalBytes) : -1;
                    double elapsedSec = Math.max(0.001, (now - startTime) / 1000.0);
                    double mbPerSec = (copied / (1024.0 * 1024.0)) / elapsedSec;
                    if (callback != null) {
                        callback.onProgress(copied, totalBytes, percent, mbPerSec);
                    }
                }
            }
            out.getFD().sync();
        }

        // Verify copied disk header before activating
        try (InputStream in = new FileInputStream(staging)) {
            Qcow2.inspectHeader(in);
        }

        if (target.exists()) target.delete();
        if (!staging.renameTo(target))
            throw new IOException("CANNOT_ATOMIC_RENAME_STAGING_DISK");

        return target;
    }

    private static long queryFileSize(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0) return c.getLong(idx);
            }
        } catch (Exception ignored) {}
        return -1;
    }
}
