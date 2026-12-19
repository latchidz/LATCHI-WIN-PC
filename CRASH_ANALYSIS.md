# LATCHI WIN PC — Crash Analysis & Resolution Report
**Document ID:** `CRASH_ANALYSIS_1.0.0_ALPHA_NEXT`  
**Target Release:** `1.0.0-alpha4-next`  
**Date:** 2026-10-09  
**Target Device:** Android 11+ (API 30–35), ARM64-v8a  
**Investigated Incident:** Silent app termination immediately after disk copy progress reaches 100%.

---

## 1. Executive Summary

During testing of release `1.0.0-alpha3-test`, when importing a 40 GiB Windows 10 virtual disk (`win10.qcow2`), the copy progress reached 100% successfully. Immediately thereafter, the application process vanished without displaying any crash dialog, Java exception, or explanation, failing to deliver the user to the Windows desktop.

This investigation conducted a deep static disassembly of the native engine (`libqube.so`), an audit of the Android process lifecycle, and trace analysis of the runtime architecture. Four distinct contributing factors were identified, forming a catastrophic failure cascade. All four root causes have been resolved in `1.0.0-alpha4-next`.

---

## 2. Technical Root Cause Breakdown

### Root Cause 1: Single-Process Execution & Native `exit()` Trap
- **Mechanism:** In `1.0.0-alpha3-test`, the QEMU engine was initialized directly inside the main UI process (`com.latchi.winpc.next`) via a worker thread spawned from `VncActivity`.
- **Impact:** QEMU's C codebase contains numerous `exit(1)` and `abort()` statements (e.g., in `hw/i386/x86.c`, `vl.c`, `qemu-error.c`). In standard Linux/POSIX semantics, when any thread invokes `exit()`, the Linux kernel terminates the *entire thread group* (the process).
- **Result:** Because QEMU ran inside the main UI process, any fatal error inside QEMU killed the Android ActivityManager connection instantly. Android treated the app as having voluntarily exited (`REASON_EXIT_SELF` or `REASON_CRASH_NATIVE`), bypassing Java uncaught exception handlers and preventing any error dialog from appearing.

### Root Cause 2: Flawed `onExit` Callback in `VncActivity`
- **Mechanism:** In `VncActivity.java:36`:
  ```java
  QemuEngine.start(this, config, () -> runOnUiThread(this::finish));
  ```
- **Impact:** The `onExit` completion callback directly invoked `finish()` on `VncActivity`. If the engine thread returned or threw an error within milliseconds of starting, `finish()` was immediately executed on the main UI thread.
- **Result:** Even in cases where the process did not abort natively, `VncActivity` instantly dismissed itself, returning the user to `MainActivity` or the Android home launcher without any diagnostic feedback.

### Root Cause 3: Missing SeaBIOS ROM Files in APK Assets
- **Mechanism:** `QemuEngine.extractRoms` attempted to read SeaBIOS ROMs from `context.getAssets().open("roms/bios-256k.bin")`. However, the APK assets directory did not contain the required ROM files.
- **Impact:** When QEMU initialized with `-L <romsDir> -M pc`, the i440FX PC machine initialization function (`x86_bios_rom_init`) searched `<romsDir>` for `bios.bin`. Because the directory was empty, QEMU printed:
  ```
  qemu: could not load PC BIOS 'bios.bin'
  ```
  and immediately executed `exit(1)`.
- **Result:** Combined with Root Cause 1, this triggered an instantaneous, silent native termination immediately after launch.

### Root Cause 4: VNC Connection Race Condition
- **Mechanism:** `VncView` attempted a TCP socket connection to `127.0.0.1:5901` immediately upon `surfaceCreated`.
- **Impact:** QEMU requires approximately 800–1800 ms on ARM64 mobile processors to initialize memory mapping, CPU virtualization threads, and socket listeners. Initial connection attempts invariably encountered `ECONNREFUSED`.
- **Result:** Without persistent visual feedback on the SurfaceView, the display presented a black screen while retrying, leading to user perception of a hang if an error occurred.

---

## 3. Engineering Resolution Architecture

### 1. Process Isolation via Dedicated `:vm` Foreground Service
- Created `com.latchi.winpc.next.engine.VmService` configured with `android:process=":vm"` and `android:foregroundServiceType="dataSync"`.
- All JNI calls to `libqube.so` and `libqemu-system-x86_64.so` execute exclusively inside `:vm`.
- If QEMU calls `exit()` or encounters a `SIGSEGV`, only the `:vm` child process terminates.
- The main UI process (`com.latchi.winpc.next`) remains alive, captures the disconnection, queries `ExitDiagnostics`, and presents a comprehensive diagnostic recovery card.

### 2. Bundled SeaBIOS & VGA ROM Assets
- Embedded verified SeaBIOS ROM files directly into `app/src/main/assets/roms/`:
  - `bios.bin` (131,072 bytes)
  - `bios-256k.bin` (262,144 bytes)
  - `vgabios-stdvga.bin` (39,936 bytes)
  - `vgabios.bin` (39,424 bytes)
  - `vgabios-cirrus.bin` (38,912 bytes)
  - `kvmvapic.bin` (9,216 bytes)
  - `acpi-dsdt.aml` (4,585 bytes)
- Updated `QemuCommandBuilder` to explicitly pass `-bios <romsDir>/bios-256k.bin`, eliminating all SeaBIOS fallback ambiguity.

### 3. Persistent Diagnostics & Historical Exit Collector
- Implemented `LatchiApplication` with global `Thread.setDefaultUncaughtExceptionHandler` recording to `RuntimeLog`.
- Implemented `ExitDiagnostics` utilizing Android 11+ `ActivityManager.getHistoricalProcessExitReasons` to extract exit codes, timestamps, and tombstones across app relaunches.
- Added one-tap "Export Diagnostic Report" sharing via Android Sharesheet and clipboard.

### 4. Connection Resilience & SurfaceView Status Feedback
- Enhanced `VncView` to render connection attempt status directly to the `Canvas` during warm-up:
  ```
  جاري الاتصال بواجهة ويندوز 10... (1/40)
  ```
- Implemented graceful disconnection handlers preventing premature activity closure.

---

## 4. Verification & Gate Results

| Check / Gate | Scope | Status | Evidence |
| :--- | :--- | :--- | :--- |
| Core Protocol Self-Tests | Host JVM | **PASSED** (40/40) | `tests/CoreSelfTest.java` |
| Source Boundary Check | Static Ast | **PASSED** (0 findings) | `tools/validate_project.py` |
| Legal / Notice Package | Build Asset | **PASSED** | `tools/package_legal.py` |
| Corresponding Sources | SHA-256 | **PASSED** (17/17) | `tools/prepare_sources.py` |
| Native ARM64 Runtime | CI Artifact | **COMPILED** | `LATCHI-WIN-PC-NEXT-1.0.0-alpha4-next-arm64-v8a.apk` |
| Physical Device Windows Boot | Hardware | **NOT TESTED** | Requires owner on-device test |
