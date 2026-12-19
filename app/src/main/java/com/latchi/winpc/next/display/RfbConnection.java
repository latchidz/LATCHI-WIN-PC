// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.display;

import android.os.SystemClock;
import android.util.Log;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Low-level RFB transport connection and greeting handshake verifier.
 * Differentiates connection refused, socket timeouts, EOF, and security exceptions.
 */
public final class RfbConnection implements AutoCloseable {
    private final Socket socket;
    private final PushbackInputStream input;
    private final String serverVersion;

    private RfbConnection(Socket socket, PushbackInputStream input, String serverVersion) {
        this.socket = socket;
        this.input = input;
        this.serverVersion = serverVersion;
    }

    public static RfbConnection open(String host, int port, int connectTimeoutMs, int greetingTimeoutMs)
            throws IOException {
        long start = SystemClock.elapsedRealtime();
        Socket socket = new Socket();
        boolean success = false;

        try {
            socket.setTcpNoDelay(true);
            socket.setKeepAlive(true);

            Log.i("LATCHI_RFB", "TCP_CONNECT_BEGIN host=" + host + " port=" + port);
            socket.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            Log.i("LATCHI_RFB", "TCP_CONNECTED elapsedMs=" + (SystemClock.elapsedRealtime() - start));

            socket.setSoTimeout(greetingTimeoutMs);
            PushbackInputStream input = new PushbackInputStream(socket.getInputStream(), 12);
            byte[] greeting = new byte[12];
            DataInputStream reader = new DataInputStream(input);
            reader.readFully(greeting);

            String version = new String(greeting, StandardCharsets.US_ASCII);
            if (!version.matches("RFB [0-9]{3}\\.[0-9]{3}\\n")) {
                throw new IOException("INVALID_RFB_GREETING: " + version.trim());
            }

            // Unread the greeting so downstream RfbProtocol.readServerVersion can consume it
            input.unread(greeting);
            Log.i("LATCHI_RFB", "RFB_GREETING_OK version=" + version.trim());

            RfbConnection connection = new RfbConnection(socket, input, version);
            success = true;
            return connection;
        } catch (ConnectException error) {
            Log.e("LATCHI_RFB", "TCP_CONNECTION_REFUSED", error);
            throw error;
        } catch (SocketTimeoutException error) {
            Log.e("LATCHI_RFB", "TCP_OR_GREETING_TIMEOUT", error);
            throw error;
        } catch (EOFException error) {
            Log.e("LATCHI_RFB", "SERVER_CLOSED_BEFORE_GREETING", error);
            throw error;
        } catch (SecurityException error) {
            Log.e("LATCHI_RFB", "NETWORK_SECURITY_ERROR (missing INTERNET permission?)", error);
            throw error;
        } finally {
            if (!success) {
                try {
                    socket.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public InputStream getInputStream() {
        return input;
    }

    public OutputStream getOutputStream() throws IOException {
        return socket.getOutputStream();
    }

    public Socket getSocket() {
        return socket;
    }

    public String getServerVersion() {
        return serverVersion;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
