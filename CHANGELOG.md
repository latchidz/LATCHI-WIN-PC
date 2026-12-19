# LATCHI WIN PC — Changelog

## [1.0.0-alpha4-next] - 2026-10-09

### Fixed
- **Resolved 100% Copy Crash:** Isolated QEMU runtime execution inside a dedicated foreground service (`com.latchi.winpc.next:vm`). Native engine errors or calls to `exit()` no longer terminate the main UI process.
- **Embedded SeaBIOS & VGA ROMs:** Bundled complete SeaBIOS package (`bios.bin`, `bios-256k.bin`, `vgabios-stdvga.bin`, `vgabios.bin`, `vgabios-cirrus.bin`, `kvmvapic.bin`, `acpi-dsdt.aml`) in APK assets. Eliminates `could not load PC BIOS 'bios.bin'` startup abort.
- **Removed Premature Activity Finish:** Eliminated `runOnUiThread(this::finish)` from `VncActivity` engine completion callbacks; replaced with on-screen error/diagnostic recovery cards.
- **VNC Connection Handshake Retry:** Enhanced `VncView` to poll local loopback port 5901 with up to 40 attempts and on-screen status feedback during QEMU engine warm-up.

### Added
- **Modern Material 3 Virtualization Dashboard:** Rebuilt `MainActivity` with dark virtualization theme (`#0D1117`, `#161B22`, `#21262D`), host device metrics card, step-by-step setup progress, and prominent Windows 10 launcher.
- **In-App Control Center Drawer:** Slide-out drawer in `VncActivity` providing virtual keyboard toggle, special keys bar (Esc, Tab, Ctrl, Alt, Win, Del, Enter, Arrows), Ctrl+Alt+Del macro, and safe ACPI shutdown.
- **Persistent RuntimeLog:** Thread-safe logger writing timestamped transitions to app-private `diagnostics/runtime.log`.
- **ExitDiagnostics (ApplicationExitInfo):** Automatic capture of historical native process exit codes, signals, and tombstones on Android 11+ (API 30–35).
- **Diagnostics Exporter:** One-tap export generating Markdown diagnostic reports for clipboard and Android Sharesheet.
- **Dynamic Memory Policy:** Intelligent guest RAM calculation preventing LowMemoryKiller host thrashing.
- **Full Localization:** Native Arabic (RTL), English, and French string resources.

---

## [1.0.0-alpha3-test] - 2026-10-09

### Fixed
- Fixed keysym type mismatch in `VncView.java:197` (`long keysym = RfbKeys.keysymForKeyCode(keyCode)`).
- Resolved Javac compilation failure in Codemagic CI build.

---

## [1.0.0-alpha2-test] - 2026-10-09

### Added
- Initial next-generation codebase setup with decoupled protocol cores (`qcow2`, `qmp`, `rfb`).
- Integrated SAF file picker and atomic disk importer.
- Low-level JNI bridge to pinned `libqube.so` engine.
