// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.engine;

import java.net.InetSocketAddress;

/**
 * Unified source of truth for VNC server endpoints across QEMU engine and RFB client.
 * Strictly binds to local loopback (127.0.0.1) on display :1 (TCP 5901).
 */
public final class VncEndpoint {
    public static final String HOST = "127.0.0.1";
    public static final int DISPLAY_NUMBER = 1;
    public static final int BASE_PORT = 5900;
    public static final int PORT = BASE_PORT + DISPLAY_NUMBER;

    public static String qemuArgument() {
        return HOST + ":" + DISPLAY_NUMBER;
    }

    public static InetSocketAddress socketAddress() {
        return new InetSocketAddress(HOST, PORT);
    }

    private VncEndpoint() {}
}
