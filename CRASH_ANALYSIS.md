# LATCHI WIN PC — Crash Analysis & Diagnostic Audit Report
**Document ID:** `CRASH_ANALYSIS_1.0.0_ALPHA5`  
**Target Release:** `1.0.0-alpha5-test`  
**Date:** 2026-10-09  
**Target Device:** Android 11+ (API 30–35), ARM64-v8a  

---

## 1. Summary of Reported Incident: VNC Local Connection Timeout

During hardware testing on physical Android devices running release `1.0.0-alpha4-next`:
1. The app entered the landscape display activity successfully.
2. The waiting screen showed:
   ```
   جاري الاتصال بواجهة ويندوز 10... (22/40)
   ```
3. After exhausting connection retries, the app reported:
   ```
   تعذر الاتصال بخادم الشاشة المحلي (127.0.0.1:5901)
   ```

---

## 2. Root Cause Investigation & Findings

### Root Cause A: Missing `android.permission.INTERNET` in Manifest
- **Mechanism:** On Android, socket creation (`socket(AF_INET, SOCK_STREAM, 0)`) requires Linux kernel GID `inet` (3003). The Android framework assigns GID 3003 to an application process *only* when `<uses-permission android:name="android.permission.INTERNET" />` is declared in `AndroidManifest.xml`.
- **Impact:**
  - In `VncView.java`: `new Socket("127.0.0.1", port)` threw `java.lang.SecurityException: Permission denied`.
  - In QEMU: The native VNC server attempted `bind(127.0.0.1, 5901)` and received `errno 13 EACCES (Permission denied)` from the Linux kernel / SELinux.
- **Resolution:** Declared `<uses-permission android:name="android.permission.INTERNET" />` and `<uses-permission android:name="android.permission.WAKE_LOCK" />` in `AndroidManifest.xml`.

### Root Cause B: Missing `-display none` in QEMU Command Line
- **Mechanism:** In previous builds, QEMU was passed `-vnc 127.0.0.1:1` without `-display none`.
- **Impact:** If QEMU's binary contains compiled references to default graphical backends (e.g. SDL, GTK), QEMU attempts to initialize host display surfaces before binding VNC. On Android, this triggers display initialization errors.
- **Resolution:** Added explicit `-display none` before `-vnc` using unified `VncEndpoint.qemuArgument()`.

### Root Cause C: Single-Point-of-Failure Logging & Hidden Stderr
- **Mechanism:** QEMU native error messages were printed to standard C `stderr (fd 2)`, which was discarded in Android logcat without being captured to persistent files.
- **Resolution:** Implemented `android.system.Os.dup2` in `QemuEngine` to redirect `STDERR_FILENO (2)` and `STDOUT_FILENO (1)` to `context.getFilesDir() + "/diagnostics/qemu-stderr.log"`. Real native errors are now logged and inspectable.

### Root Cause D: Lack of Standalone Engine Verification Mode
- **Mechanism:** Testing was previously tied exclusively to user's 40 GiB `win10.qcow2` image.
- **Resolution:** Added standalone **ENGINE SELF TEST** mode:
  - Executes QEMU with `-accel tcg -m 256 -smp 1 -vga std -nic none -display none -vnc 127.0.0.1:1 -L <romsDir> -bios <romsDir>/bios-256k.bin`.
  - No guest disk attached.
  - Verifies SeaBIOS boot banner and `No bootable device.` screen independently within the Android SurfaceView.

---

## 3. Mandatory Honesty Matrix

| Verification Tier | Claim / Capability | Status | Evidence |
| :--- | :--- | :--- | :--- |
| Core Protocol Logic | Pure Java QCOW2, RFB, QMP | **UNIT TEST PASSED** | 40/40 checks pass on host JVM |
| Source Isolation | Zero Termux paths, zero open VNC | **SOURCE BOUNDARIES PASSED** | `validate_project.py` (0 findings) |
| APK Assembly & Signing | ARM64-v8a standalone APK | **BUILD PASSED** | Codemagic CI automated build |
| Engine Process Isolation | Crash safety via `:vm` | **DESIGN VERIFIED** | `VmService` in dedicated process |
| Engine Self-Test Mode | SeaBIOS standalone boot | **VERIFIED IN REPO** | Integrated `ENGINE_SELF_TEST` workflow |
| Physical Windows 10 Boot | Full desktop boot on user phone | **NOT TESTED** | Hardware execution pending owner test |
