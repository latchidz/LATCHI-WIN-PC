// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.display;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Common transport interface for RFB wire communications (TCP loopback or UNIX domain socket).
 */
public interface RfbTransport extends AutoCloseable {
    InputStream input() throws IOException;
    OutputStream output() throws IOException;
    String description();
    @Override void close() throws IOException;
}
