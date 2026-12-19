# LATCHI WIN PC — Architecture Specification
**Release:** `1.0.0-alpha4-next`  
**License:** GPL-3.0-only  

---

## 1. Process Separation Model

```
+-------------------------------------------------------------+
|                     Android Linux Kernel                    |
+-------------------------------------------------------------+
        |                                             |
        v                                             v
+-------------------------------+     +-------------------------------+
| Main UI Process               |     | Isolated Engine Process       |
| com.latchi.winpc.next         |     | com.latchi.winpc.next:vm      |
+-------------------------------+     +-------------------------------+
| - LatchiApplication           |     | - VmService (Foreground)      |
| - MainActivity (Dashboard)    |     | - QemuEngine (Worker Thread)  |
| - VncActivity (Display Host)  |     | - VMExecutor (JNI)            |
| - VncView (SurfaceView)       |     | - libqube.so                  |
| - RuntimeLog / Diagnostics    |     | - libqemu-system-x86_64.so    |
+-------------------------------+     +-------------------------------+
        |                                             |
        |=== BroadcastReceiver (ACTION_VM_STATE) =====|
        |=== TCP Loopback 127.0.0.1:5901 (VNC RFB) ===|
        |=== Unix Domain Socket (qmp.sock) ===========|
```

- **Fault Isolation:** The native QEMU engine runs strictly in `:vm`. Any native fault (`SIGSEGV`, `exit()`, abort) terminates only `:vm`. The main UI process remains active and presents diagnostic recovery options.
- **IPC Protocol:** Low-overhead Android Broadcasts and Service Intents communicate state changes (`VmState`). Display data flows over local loopback (`127.0.0.1:5901`). Lifecycle management uses a local QMP Unix socket.

---

## 2. Package Architecture

- `com.latchi.winpc.next`:
  - `core`:
    - `qcow2`: `Qcow2` header parser, cluster table inspector, and creator.
    - `qmp`: `QmpProtocol` JSON-RPC client allowlisting verified ACPI powerdown and status commands.
    - `rfb`: `RfbProtocol` client implementation (v3.8) and `RfbKeys` keysym translator.
  - `engine`:
    - `VmService`: Foreground Android service hosting `:vm`.
    - `VmState`: Finite state machine enum.
    - `QemuEngine`: ROM extractor and JNI worker thread supervisor.
    - `QemuCommandBuilder`: Proven `COMPATIBILITY_REFERENCE` profile constructor.
    - `QemuConfig`: Parameter holder.
    - `MemoryPolicy`: Dynamic host memory assessor.
  - `storage`:
    - `DiskImporter`: SAF stream reader with 1 MiB buffer, 64-bit offsets, atomic staging rename, and header integrity checks.
  - `diagnostics`:
    - `RuntimeLog`: Persistent thread-safe file logger.
    - `ExitDiagnostics`: Android 11+ `ApplicationExitInfo` collector.
    - `DiagnosticsExporter`: Markdown audit generator and sharesheet dispatcher.
  - `ui`:
    - `MainActivity`: Material 3 virtualization dashboard.
    - `VncActivity`: Fullscreen display activity with slide-out control drawer.
    - `VncView`: SurfaceView rendering RFB protocol at 60 FPS.
