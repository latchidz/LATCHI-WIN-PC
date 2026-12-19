// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import com.latchi.winpc.next.core.rfb.RfbKeys;
import com.latchi.winpc.next.core.rfb.RfbProtocol;
import com.latchi.winpc.next.diagnostics.RuntimeLog;
import com.latchi.winpc.next.display.RfbConnection;
import com.latchi.winpc.next.engine.VncEndpoint;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * High-performance SurfaceView VNC client renderer using verified RfbProtocol core.
 * Features atomic session generations, instant cancellation on service death, stepped backoff,
 * detailed stage progression, and robust touch/key bridges.
 */
public class VncView extends SurfaceView implements SurfaceHolder.Callback {
    private static final String TAG = "LATCHI_VNCVIEW";

    public interface StateListener {
        void onStageChanged(String stage, String detail);
        void onFirstFrameRendered();
        void onConnectionFailed(String reason, Throwable cause);
        void onDisconnected(String reason);
    }

    private StateListener stateListener;
    private volatile boolean running;
    private final AtomicInteger sessionGeneration = new AtomicInteger(0);
    private Thread worker;
    private RfbConnection rfbConnection;
    private OutputStream out;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix drawMatrix = new Matrix();
    private final RectF srcRect = new RectF();
    private final RectF dstRect = new RectF();
    private float scaleX = 1f, scaleY = 1f, offsetX = 0f, offsetY = 0f;
    private int guestW = 1024, guestH = 768;
    private boolean firstFrameDrawn = false;

    public VncView(Context context) {
        super(context);
        getHolder().addCallback(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    public void setStateListener(StateListener listener) {
        this.stateListener = listener;
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        startClient();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        updateMatrix(width, height);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        stopClient();
    }

    public synchronized void startClient() {
        if (running) return;
        running = true;
        firstFrameDrawn = false;
        int gen = sessionGeneration.incrementAndGet();
        worker = new Thread(() -> vncLoop(gen), "vnc-render-worker-gen-" + gen);
        worker.start();
    }

    public synchronized void stopClient() {
        sessionGeneration.incrementAndGet();
        running = false;
        if (rfbConnection != null) {
            try { rfbConnection.close(); } catch (Exception ignored) {}
            rfbConnection = null;
        }
        if (worker != null) {
            try { worker.join(1000); } catch (InterruptedException ignored) {}
            worker = null;
        }
    }

    /**
     * Instantly terminates all active connection loops and socket attempts.
     * Prevents zombie retries when the background engine service terminates.
     */
    public synchronized void cancelConnection(String reason) {
        Log.i(TAG, "CANCELLING_CONNECTION: " + reason);
        RuntimeLog.info("VNC_CLIENT", "Cancelling VNC connection loop: " + reason);
        sessionGeneration.incrementAndGet();
        running = false;
        if (rfbConnection != null) {
            try { rfbConnection.close(); } catch (Exception ignored) {}
            rfbConnection = null;
        }
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        if (stateListener != null) {
            post(() -> stateListener.onConnectionFailed("CANCELLED: " + reason, null));
        }
    }

    private void updateMatrix(int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0 || guestW <= 0 || guestH <= 0) return;
        srcRect.set(0, 0, guestW, guestH);
        dstRect.set(0, 0, viewW, viewH);
        drawMatrix.setRectToRect(srcRect, dstRect, Matrix.ScaleToFit.CENTER);
        float[] values = new float[9];
        drawMatrix.getValues(values);
        scaleX = values[Matrix.MSCALE_X];
        scaleY = values[Matrix.MSCALE_Y];
        offsetX = values[Matrix.MTRANS_X];
        offsetY = values[Matrix.MTRANS_Y];
    }

    private void notifyStage(String stage, String detail) {
        Log.i(TAG, "STAGE: " + stage + " | " + detail);
        RuntimeLog.info("VNC_STAGE", stage + ": " + detail);
        if (stateListener != null) {
            post(() -> stateListener.onStageChanged(stage, detail));
        }
    }

    private void vncLoop(int gen) {
        int[] backoffMs = {100, 200, 400, 800, 1000, 1200, 1500, 2000};
        int attempt = 0;
        final int maxAttempts = 25;
        Throwable lastError = null;

        notifyStage("TCP_CONNECT_BEGIN", "Connecting to " + VncEndpoint.HOST + ":" + VncEndpoint.PORT);

        while (running && sessionGeneration.get() == gen && attempt < maxAttempts) {
            attempt++;
            try {
                notifyStage("TCP_CONNECT_ATTEMPT", "Attempt " + attempt + "/" + maxAttempts);
                rfbConnection = RfbConnection.open(VncEndpoint.HOST, VncEndpoint.PORT, 2000, 3000);
                notifyStage("TCP_CONNECTED", "Connected to local display socket.");
                break;
            } catch (Throwable t) {
                lastError = t;
                if (!running || sessionGeneration.get() != gen) {
                    Log.i(TAG, "Connection loop aborted during attempt " + attempt + " due to session invalidation.");
                    return;
                }
                int delay = backoffMs[Math.min(attempt - 1, backoffMs.length - 1)];
                try { Thread.sleep(delay); } catch (InterruptedException ie) { return; }
            }
        }

        if (!running || sessionGeneration.get() != gen) {
            Log.i(TAG, "VNC worker terminating: session invalidated or client stopped.");
            return;
        }

        if (rfbConnection == null) {
            String errStr = (lastError != null) ? lastError.getClass().getSimpleName() + ": " + lastError.getMessage() : "TIMEOUT";
            Log.e(TAG, "VNC_CONNECTION_FAILED: " + errStr);
            RuntimeLog.warn("VNC_CLIENT", "Failed to connect to local display: " + errStr);
            final Throwable finalErr = lastError;
            if (stateListener != null) {
                post(() -> stateListener.onConnectionFailed(errStr, finalErr));
            }
            return;
        }

        try (RfbConnection conn = rfbConnection;
             InputStream in = conn.getInputStream();
             OutputStream os = conn.getOutputStream()) {
            this.out = os;

            // 1. Version Handshake
            notifyStage("RFB_GREETING_RECEIVED", "Server banner: " + conn.getServerVersion().trim());
            RfbProtocol.readServerVersion(in);
            os.write(RfbProtocol.VERSION);
            os.flush();
            notifyStage("RFB_VERSION_NEGOTIATED", "Protocol 3.8 selected.");

            // 2. Security Handshake
            byte[] chosen = RfbProtocol.readSecurityTypesAndChoose(in);
            os.write(chosen);
            os.flush();
            notifyStage("RFB_SECURITY_NEGOTIATED", "Security None selected.");

            RfbProtocol.readSecurityResult(in);
            notifyStage("RFB_SECURITY_RESULT_OK", "Security result confirmed OK.");

            // 3. Client & Server Init
            os.write(RfbProtocol.clientInit());
            os.flush();
            notifyStage("RFB_CLIENT_INIT_SENT", "ClientInit shared-flag sent.");

            RfbProtocol.ServerInit init = RfbProtocol.readServerInit(in);
            guestW = init.width;
            guestH = init.height;
            notifyStage("RFB_SERVER_INIT_RECEIVED", "Guest Desktop: " + guestW + "x" + guestH + " (" + init.name + ")");
            post(() -> updateMatrix(getWidth(), getHeight()));

            // 4. Pixel Format & Encodings
            os.write(RfbProtocol.setPixelFormat());
            notifyStage("RFB_PIXEL_FORMAT_CONFIGURED", "32-bit ARGB configured.");

            os.write(RfbProtocol.setEncodings());
            os.flush();
            notifyStage("RFB_ENCODINGS_CONFIGURED", "Encodings Raw + CopyRect + DesktopSize configured.");

            // 5. Allocate Framebuffer & Bitmap
            RfbProtocol.Framebuffer fb = new RfbProtocol.Framebuffer(guestW, guestH);
            Bitmap bitmap = Bitmap.createBitmap(guestW, guestH, Bitmap.Config.ARGB_8888);

            // 6. Request First Full Frame
            os.write(RfbProtocol.framebufferUpdateRequest(false, 0, 0, guestW, guestH));
            os.flush();
            notifyStage("RFB_UPDATE_REQUESTED", "Initial full frame requested.");

            // 7. Steady-state render loop
            while (running && sessionGeneration.get() == gen) {
                int rects = RfbProtocol.readServerMessage(in, fb);
                if (rects > 0) {
                    if (!firstFrameDrawn) {
                        firstFrameDrawn = true;
                        notifyStage("RFB_FIRST_FRAME_RECEIVED", "Received " + rects + " rects.");
                        if (stateListener != null) {
                            post(stateListener::onFirstFrameRendered);
                        }
                    }

                    if (fb.resized) {
                        guestW = fb.width;
                        guestH = fb.height;
                        bitmap = Bitmap.createBitmap(guestW, guestH, Bitmap.Config.ARGB_8888);
                        fb.resized = false;
                        post(() -> updateMatrix(getWidth(), getHeight()));
                    }

                    bitmap.setPixels(fb.px, 0, fb.width, 0, 0, fb.width, fb.height);
                    SurfaceHolder holder = getHolder();
                    if (holder != null) {
                        Canvas canvas = holder.lockCanvas();
                        if (canvas != null) {
                            try {
                                canvas.drawColor(Color.BLACK);
                                canvas.drawBitmap(bitmap, drawMatrix, paint);
                            } finally {
                                holder.unlockCanvasAndPost(canvas);
                            }
                        }
                    }

                    // Request incremental update for next frame
                    os.write(RfbProtocol.framebufferUpdateRequest(true, 0, 0, guestW, guestH));
                    os.flush();
                }
            }
        } catch (Throwable t) {
            if (running && sessionGeneration.get() == gen) {
                Log.w(TAG, "VNC loop stopped: " + t.getMessage());
                RuntimeLog.warn("VNC_CLIENT", "VNC display loop terminated: " + t.getMessage());
                if (stateListener != null) {
                    post(() -> stateListener.onDisconnected(t.getMessage()));
                }
            }
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (out == null || scaleX <= 0 || scaleY <= 0) return super.onTouchEvent(event);
        float touchX = event.getX();
        float touchY = event.getY();
        int guestX = (int) ((touchX - offsetX) / scaleX);
        int guestY = (int) ((touchY - offsetY) / scaleY);
        guestX = Math.max(0, Math.min(guestW - 1, guestX));
        guestY = Math.max(0, Math.min(guestH - 1, guestY));

        int buttonMask = 0;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            buttonMask = 1; // Left mouse button
        } else if (action == MotionEvent.ACTION_UP) {
            buttonMask = 0; // Released
        }

        final int bm = buttonMask, gx = guestX, gy = guestY;
        new Thread(() -> {
            try {
                if (out != null) {
                    out.write(RfbProtocol.pointerEvent(bm, gx, gy));
                    out.flush();
                }
            } catch (Exception ignored) {}
        }).start();

        return true;
    }

    public void sendKey(int keyCode, boolean down) {
        long keysym = RfbKeys.keysymForKeyCode(keyCode);
        if (keysym <= 0 || out == null) return;
        new Thread(() -> {
            try {
                if (out != null) {
                    out.write(RfbProtocol.keyEvent(down, keysym));
                    out.flush();
                }
            } catch (Exception ignored) {}
        }).start();
    }

    public void sendKeysymDirect(long keysym, boolean down) {
        if (keysym <= 0 || out == null) return;
        new Thread(() -> {
            try {
                if (out != null) {
                    out.write(RfbProtocol.keyEvent(down, keysym));
                    out.flush();
                }
            } catch (Exception ignored) {}
        }).start();
    }
}
