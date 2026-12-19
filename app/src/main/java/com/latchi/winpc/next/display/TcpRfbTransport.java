// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.display;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * TCP socket implementation of RfbTransport for local loopback connections.
 */
public final class TcpRfbTransport implements RfbTransport {
    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final String desc;

    public TcpRfbTransport(Socket socket, InputStream in, OutputStream out, String desc) {
        this.socket = socket;
        this.in = in;
        this.out = out;
        this.desc = desc;
    }

    @Override public InputStream input() { return in; }
    @Override public OutputStream output() { return out; }
    @Override public String description() { return desc; }
    @Override public void close() throws IOException { socket.close(); }
}
