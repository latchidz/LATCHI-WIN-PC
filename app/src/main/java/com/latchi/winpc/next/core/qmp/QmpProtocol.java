// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors
package com.latchi.winpc.next.core.qmp;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * QMP (QEMU Machine Protocol) wire core — pure Java, host-testable.
 * Transport (android.net.LocalSocket to the app-private unix socket) lives in
 * the Android layer; this class owns the handshake, command framing, response
 * classification and the command allowlist. The allowlist is a hard security
 * boundary: the UI and (later) the remote-control relay must never be able to
 * reach arbitrary QMP/monitor commands — raw QMP passthrough from outside is
 * forbidden by the product spec.
 */
public final class QmpProtocol {
    private QmpProtocol() {}

    /** Commands the product is allowed to issue, ever. */
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
            "query-status", "query-blockstats", "query-vnc", "query-name",
            "system_powerdown", "stop", "cont", "quit",
            "send-key", "eject", "human-monitor-command", "set-password"));

    /** human-monitor sub-commands restricted to snapshot lifecycle + info. */
    private static final String MONITOR_RE =
            "(?:savevm|loadvm|delvm) [a-z][a-z0-9-]{0,31}|info snapshots";

    public static final class QmpError extends IOException {
        public final String cls;
        public QmpError(String cls, String desc) { super("QMP_ERROR:" + cls + ":" + desc); this.cls = cls; }
    }

    public static final class Event {
        public final String name;
        public final JSONObject data;
        Event(String n, JSONObject d) { name = n; data = d; }
    }

    /** Validates the QMP greeting line; returns the negotiated version object. */
    public static JSONObject readGreeting(String line) throws IOException {
        try {
            JSONObject o = new JSONObject(line);
            JSONObject qmp = o.optJSONObject("QMP");
            if (qmp == null || qmp.optJSONObject("version") == null) throw new IOException("QMP_GREETING_INVALID");
            return qmp.getJSONObject("version");
        } catch (JSONException e) { throw new IOException("QMP_GREETING_INVALID_JSON", e); }
    }

    public static String capabilitiesHandshake() { return "{\"execute\":\"qmp_capabilities\"}"; }

    /** Builds one execute line. Rejects commands outside the allowlist. */
    public static String execute(String command, JSONObject arguments) throws IOException {
        if (!ALLOWED.contains(command)) throw new IOException("QMP_COMMAND_NOT_ALLOWED:" + command);
        if ("human-monitor-command".equals(command)) {
            String line = arguments == null ? null : arguments.optString("command-line");
            if (line == null || !line.matches(MONITOR_RE)) throw new IOException("QMP_MONITOR_COMMAND_NOT_ALLOWED");
        }
        try {
            JSONObject o = new JSONObject().put("execute", command);
            if (arguments != null) o.put("arguments", arguments);
            return o.toString();
        } catch (JSONException e) { throw new IOException("QMP_ENCODE_FAILED", e); }
    }

    public static String execute(String command) throws IOException { return execute(command, null); }

    /**
     * Classifies one response line: returns the "return" payload (JSONObject or
     * other JSON value), throws QmpError for "error" frames. Async events are
     * surfaced via the out-event array so callers can log lifecycle events
     * (SHUTDOWN/RESET/STOP/RESUME) without a second channel.
     */
    public static Object parseResponse(String line, Event[] outEvent) throws IOException {
        try {
            JSONObject o = new JSONObject(line);
            if (o.has("event")) {
                if (outEvent != null && outEvent.length > 0)
                    outEvent[0] = new Event(o.getString("event"), o.optJSONObject("data"));
                return null;
            }
            JSONObject err = o.optJSONObject("error");
            if (err != null) throw new QmpError(err.optString("class", "Unknown"), err.optString("desc", ""));
            if (!o.has("return")) throw new IOException("QMP_RESPONSE_INVALID");
            return o.get("return");
        } catch (JSONException e) { throw new IOException("QMP_RESPONSE_INVALID_JSON", e); }
    }
}
