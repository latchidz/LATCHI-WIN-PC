// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.storage;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.provider.OpenableColumns;
import com.latchi.winpc.next.core.qcow2.Qcow2;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Manages atomic import of the Windows disk from SAF into app-private storage.
 * Strictly read-only against the original user image in /storage/emulated/0/Download.
 * Employs 64-bit offsets, atomic staging rename, and header integrity checks.
 */
public final class DiskImporter {
    public static final String WORKING_DISK_NAME = "win10.qcow2";
    public static final String STAGING_DISK_NAME = ".win10.qcow2.staging";
    private static final int BUFFER_SIZE = 1024 * 1024; // 1 MiB stream buffer
    private static final long MIN_RESERVE_BYTES = 2L * 1024 * 1024 * 1024; // 2 GiB minimum safety margin

    public interface ProgressListener {
        void onProgress(long copiedBytes, long totalBytes, int percent, double speedMbPerSec);
    }

    private DiskImporter() {}

    public static File getWorkingDisk(Context context) {
        return new File(context.getFilesDir(), WORKING_DISK_NAME);
    }

    public static boolean isDiskReady(Context context) {
        File disk = getWorkingDisk(context);
        if (!disk.exists() || disk.length() <= 0) return false;
        try (InputStream in = new FileInputStream(disk)) {
            Qcow2.Header h = Qcow2.inspectHeader(in);
            return h != null && h.virtualBytes > 0;
        } catch (Throwable t) {
            RuntimeLog.warn("STORAGE", "Existing working disk rejected by header inspection: " + t.getMessage());
            return false;
        }
    }

    public static void resetWorkingDisk(Context context) {
        File disk = getWorkingDisk(context);
        if (disk.exists()) disk.delete();
        File staging = new File(context.getFilesDir(), STAGING_DISK_NAME);
        if (staging.exists()) staging.delete();
        RuntimeLog.info("STORAGE", "Working disk reset by user.");
    }

    public static File importFromSaf(Context context, Uri sourceUri, ProgressListener listener) throws IOException {
        File dest = getWorkingDisk(context);
        if (isDiskReady(context)) {
            RuntimeLog.info("STORAGE", "Working disk already ready and verified. Bypassing copy.");
            if (listener != null) {
                listener.onProgress(dest.length(), dest.length(), 100, 0.0);
            }
            return dest;
        }

        File staging = new File(context.getFilesDir(), STAGING_DISK_NAME);
        if (staging.exists()) staging.delete();

        long sourceSize = queryUriSize(context, sourceUri);
        RuntimeLog.info("STORAGE_IMPORT_START", "Source URI: " + sourceUri + " | Declared size: " + sourceSize + " bytes");

        // Verify free storage
        StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
        long availableBytes = stat.getAvailableBytes();
        long requiredBytes = (sourceSize > 0) ? (sourceSize + MIN_RESERVE_BYTES) : MIN_RESERVE_BYTES;
        if (sourceSize > 0 && availableBytes < requiredBytes) {
            long needGiB = (requiredBytes + (1L << 30) - 1) / (1L << 30);
            long availGiB = availableBytes / (1L << 30);
            throw new IOException("INSUFFICIENT_STORAGE: Need " + needGiB + " GiB free, but only " + availGiB + " GiB available.");
        }

        long copied = 0;
        long startTime = System.currentTimeMillis();
        long lastUpdate = startTime;
        long bytesSinceLast = 0;
        double currentSpeed = 0.0;

        try (InputStream in = openReadOnlyStream(context, sourceUri);
             FileOutputStream out = new FileOutputStream(staging)) {

            byte[] buffer = new byte[BUFFER_SIZE];
            int read;

            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                copied += read;
                bytesSinceLast += read;

                long now = System.currentTimeMillis();
                long dt = now - lastUpdate;
                if (dt >= 200 || copied == sourceSize) {
                    currentSpeed = (bytesSinceLast / (1024.0 * 1024.0)) / (Math.max(dt, 1) / 1000.0);
                    lastUpdate = now;
                    bytesSinceLast = 0;

                    int pct = (sourceSize > 0) ? (int) ((copied * 100L) / sourceSize) : -1;
                    if (pct > 100) pct = 100;
                    if (listener != null) {
                        listener.onProgress(copied, sourceSize, pct, currentSpeed);
                    }
                }
            }

            out.getFD().sync();
        } catch (Throwable t) {
            if (staging.exists()) staging.delete();
            RuntimeLog.error("STORAGE_IMPORT_FAIL", "Import copy failed", t);
            throw (t instanceof IOException) ? (IOException) t : new IOException("COPY_FAILED: " + t.getMessage(), t);
        }

        // Validate staging image header before atomic rename
        try (InputStream in = new FileInputStream(staging)) {
            Qcow2.Header h = Qcow2.inspectHeader(in);
            if (h == null || h.virtualBytes <= 0) {
                staging.delete();
                throw new IOException("CORRUPTED_COPIED_HEADER");
            }
        }

        // Atomic rename
        if (dest.exists()) dest.delete();
        if (!staging.renameTo(dest)) {
            throw new IOException("ATOMIC_RENAME_FAILED");
        }

        RuntimeLog.info("STORAGE_IMPORT_COMPLETE", "Successfully imported disk to: " + dest.getAbsolutePath() + " (" + dest.length() + " bytes)");
        if (listener != null) {
            listener.onProgress(dest.length(), dest.length(), 100, currentSpeed);
        }
        return dest;
    }

    private static InputStream openReadOnlyStream(Context context, Uri uri) throws IOException {
        ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r");
        if (pfd == null) throw new IOException("CANNOT_OPEN_READ_PFD");
        return new ParcelFileDescriptor.AutoCloseInputStream(pfd);
    }

    private static long queryUriSize(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx != -1 && !c.isNull(idx)) {
                    return c.getLong(idx);
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }
}
