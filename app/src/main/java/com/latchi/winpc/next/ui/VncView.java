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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * High-performance SurfaceView VNC client renderer using the verified RfbProtocol core.
 * Features retry connection with on-screen visual status, aspect-ratio scaling,
 * direct touch / USB-tablet pointer coordination, and thread-safe key event dispatch.
 */
public class VncView extends SurfaceView implements SurfaceHolder.Callback {
    private static final String TAG = "VncView";
    private final int port;
    private volatile boolean running;
    private Thread worker;
    private Socket socket;
    private OutputStream out;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix drawMatrix = new Matrix();
    private final RectF srcRect = new RectF();
    private final RectF dstRect = new RectF();
    private float scaleX = 1f, scaleY = 1f, offsetX = 0f, offsetY = 0f;
    private int guestW = 1024, guestH = 768;

    public interface ConnectionListener {
        void onConnected();
        void onDisconnected(String reason);
    }

    private ConnectionListener connectionListener;

    public VncView(Context context, int vncPort) {
        super(context);
        this.port = vncPort;
        getHolder().addCallback(this);
        setFocusable(true);
        setFocusableInTouchMode(true);

        statusPaint.setColor(Color.rgb(88, 166, 255));
        statusPaint.setTextSize(spToPx(16));
        statusPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setConnectionListener(ConnectionListener listener) {
        this.connectionListener = listener;
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        running = true;
        worker = new Thread(this::vncLoop, "vnc-render-worker");
        worker.start();
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        updateMatrix(width, height);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        running = false;
        if (socket != null) {
            try { socket.close(); } catch (Exception ignored) {}
        }
        if (worker != null) {
            try { worker.join(1000); } catch (InterruptedException ignored) {}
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

    private void drawStatus(String message) {
        SurfaceHolder holder = getHolder();
        if (holder == null) return;
        Canvas canvas = holder.lockCanvas();
        if (canvas != null) {
            try {
                canvas.drawColor(Color.rgb(13, 17, 23));
                float cx = getWidth() / 2.0f;
                float cy = getHeight() / 2.0f;
                canvas.drawText(message, cx, cy, statusPaint);
            } finally {
                holder.unlockCanvasAndPost(canvas);
            }
        }
    }

    private void vncLoop() {
        int retries = 0;
        final int maxRetries = 40;

        while (running && retries < maxRetries) {
            try {
                drawStatus("جاري الاتصال بواجهة ويندوز 10... (" + (retries + 1) + "/" + maxRetries + ")");
                socket = new Socket("127.0.0.1", port);
                socket.setTcpNoDelay(true);
                RuntimeLog.info("VNC_CLIENT", "Connected to local VNC server at 127.0.0.1:" + port);
                break;
            } catch (Exception e) {
                retries++;
                try { Thread.sleep(500); } catch (InterruptedException ie) { return; }
            }
        }

        if (socket == null || !socket.isConnected()) {
            RuntimeLog.warn("VNC_CLIENT", "Failed to connect to VNC server after " + maxRetries + " attempts.");
            drawStatus("تعذر الاتصال بخادم الشاشة المحلي (127.0.0.1:" + port + ")");
            if (connectionListener != null) {
                post(() -> connectionListener.onDisconnected("VNC_CONNECTION_TIMEOUT"));
            }
            return;
        }

        if (connectionListener != null) {
            post(connectionListener::onConnected);
        }

        try (InputStream in = socket.getInputStream();
             OutputStream os = socket.getOutputStream()) {
            this.out = os;

            // 1. RFB Handshake
            RfbProtocol.readServerVersion(in);
            os.write(RfbProtocol.VERSION);
            os.flush();

            byte[] chosen = RfbProtocol.readSecurityTypesAndChoose(in);
            os.write(chosen);
            os.flush();

            RfbProtocol.readSecurityResult(in);
            os.write(RfbProtocol.clientInit());
            os.flush();

            RfbProtocol.ServerInit init = RfbProtocol.readServerInit(in);
            guestW = init.width;
            guestH = init.height;
            post(() -> updateMatrix(getWidth(), getHeight()));

            // 2. Set pixel format and encodings
            os.write(RfbProtocol.setPixelFormat());
            os.write(RfbProtocol.setEncodings());
            os.flush();

            // 3. Framebuffer and Bitmap allocation
            RfbProtocol.Framebuffer fb = new RfbProtocol.Framebuffer(guestW, guestH);
            Bitmap bitmap = Bitmap.createBitmap(guestW, guestH, Bitmap.Config.ARGB_8888);

            // 4. Initial full frame update request
            os.write(RfbProtocol.framebufferUpdateRequest(false, 0, 0, guestW, guestH));
            os.flush();

            // 5. Main frame update event loop
            while (running) {
                int rects = RfbProtocol.readServerMessage(in, fb);
                if (rects > 0) {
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
        } catch (Exception e) {
            RuntimeLog.warn("VNC_CLIENT", "VNC display loop finished: " + e.getMessage());
            if (connectionListener != null) {
                post(() -> connectionListener.onDisconnected(e.getMessage()));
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
            buttonMask = 1; // Left button pressed / drag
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

    private float spToPx(float sp) {
        return sp * getResources().getDisplayMetrics().scaledDensity;
    }
}
