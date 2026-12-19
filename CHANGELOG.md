# LATCHI WIN PC — Changelog

## [1.0.0-alpha5-test] - 2026-10-09

### Fixed
- **Added Missing INTERNET & WAKE_LOCK Permissions:** Added `<uses-permission android:name="android.permission.INTERNET" />` and `<uses-permission android:name="android.permission.WAKE_LOCK" />` to `AndroidManifest.xml`. Fixes TCP socket creation and local loopback binding on `127.0.0.1:5901`.
- **Added `-display none` Flag:** Added `-display none` before `-vnc` to eliminate default SDL/GTK host backend initialization aborts.
- **Unified VNC Endpoint:** Created `VncEndpoint.java` as single source of truth for QEMU `-vnc 127.0.0.1:1` argument and RFB client `127.0.0.1:5901` socket address.
- **Real Stderr Capture:** Implemented kernel-level `Os.dup2` redirection of `STDERR_FILENO (2)` to `diagnostics/qemu-stderr.log`.
- **RfbConnection Diagnostic Handshake:** Implemented `RfbConnection` with granular stage logging (`TCP_CONNECT_BEGIN`, `TCP_CONNECTED`, `RFB_GREETING_RECEIVED`, etc.) and stepped backoff.

### Added
- **ENGINE SELF TEST Mode:** One-tap standalone engine test running SeaBIOS (256MB RAM, TCG, no disk) to prove engine, BIOS, VGA, and VNC rendering independently without touching `win10.qcow2`.
- **Interactive Waiting Screen:** Multi-step checklist display showing real-time disk, memory, engine, VNC, and frame arrival status.
- **In-Display Diagnostics Panel:** Slide-out drawer with real-time QMP VM status, QMP VNC status, and QEMU stderr inspection.

---

## [1.0.0-alpha4-next] - 2026-10-09

### Fixed
- Isolated QEMU runtime execution inside dedicated foreground service (`com.latchi.winpc.next:vm`).
- Bundled complete SeaBIOS package (`bios.bin`, `bios-256k.bin`, `vgabios-stdvga.bin`, `kvmvapic.bin`, `acpi-dsdt.aml`).
- Rebuilt Material 3 Virtualization Dashboard.
