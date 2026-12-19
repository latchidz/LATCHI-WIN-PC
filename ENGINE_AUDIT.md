# LATCHI WIN PC — Native Engine Audit Report
**Document ID:** `ENGINE_AUDIT_1.0.0_ALPHA_NEXT`  
**Target Engine:** `libqube.so` & `libqemu-system-x86_64.so` (ARM64-v8a)  
**Toolchain:** `aarch64-linux-gnu-objdump` & static symbol analysis

---

## 1. JNI Symbol Disassembly Analysis

Disassembly of JNI entry point:
`Java_com_max2idea_android_qube_jni_VMExecutor_start` in `libqube.so`:

```asm
0000000000006948 <Java_com_max2idea_android_qube_jni_VMExecutor_start>:
    6948: sub sp, sp, #0xa0
    ...
    6984: mov x27, x6          ; arg5: params (Object[] string array)
    6a08: str x22, [sp, #8]    ; arg1: storageDir
    6a10: mov x26, x3          ; arg2: basefileDir (roms directory)
    6a14: mov x24, x4          ; arg3: qemuLibName ("libqemu-system-x86_64.so")
    6a18: mov x21, x5          ; arg4: qemuLibPath (absolute nativeLibraryDir path)
    ...
    6bd4: mov x0, x27          ; qemuLibName
    6bd8: mov x1, x24          ; qemuLibPath
    6bdc: bl loadLib           ; dlopen(qemuLibPath) -> dlopen(qemuLibName)
    ...
    6c58: dlsym(handle, "qemu_init")
    6cac: dlsym(handle, "qemu_main_loop")
    ...
    6d7c: blr x25              ; invoke qemu_init(argc, argv)
    ...
    6e24: blr x24              ; invoke qemu_main_loop()
```

### Key Technical Findings:
1. **Parameter Ordering:** The JNI function takes 5 parameters:
   - `String storageDir`: Files directory (`/data/user/0/com.latchi.winpc.next/files`)
   - `String basefileDir`: Base ROM directory (`/data/user/0/com.latchi.winpc.next/files/roms`)
   - `String qemuLibName`: Name of shared library (`libqemu-system-x86_64.so`)
   - `String qemuLibPath`: Full path (`/data/app/.../lib/arm64/libqemu-system-x86_64.so`)
   - `Object[] params`: Array of argument strings starting with `argv[0] = "qemu"`.
2. **Library Loading (`loadLib`):**
   Calls `dlopen(qemuLibPath, RTLD_NOW)`. If that fails, falls back to `dlopen(qemuLibName, RTLD_NOW)`.
3. **Execution Model:**
   Dynamically resolves `qemu_init` and `qemu_main_loop`. Calls `qemu_init(argc, argv)` followed by `qemu_main_loop()`.
4. **Blocking Behavior:**
   `qemu_main_loop()` is synchronous and blocks the calling thread until QEMU shuts down or exits. Therefore, it MUST execute on a background worker thread within an isolated process (`:vm`).

---

## 2. Command-Line Compatibility Matrix

The engine parameters constructed by `QemuCommandBuilder` match the verified reference Termux profile:

| QEMU Parameter | Reference Termux Value | LATCHI 1.0.0-alpha4-next Value | Purpose |
| :--- | :--- | :--- | :--- |
| Machine Type | `-M pc` | `-M pc` | Standard PC i440FX + PIIX machine |
| CPU Cores | `-smp 2` | `-smp 2` (or policy) | 2 virtual cores for Windows 10 |
| Memory | `-m 2048` | `-m 2048` | 2 GiB guest RAM allocation |
| Hard Drive | `-drive file=...,format=qcow2,if=ide` | `-drive file=...,format=qcow2,if=ide` | Primary IDE disk controller |
| Graphics | `-vga std` | `-vga std` | Standard Bochs VBE compliant VGA |
| Display / VNC | `-vnc :1` (Termux open) | `-vnc 127.0.0.1:1` | Strictly local loopback VNC server |
| Network | `-net nic -net user` | `-net nic -net user` | User-mode NAT networking |
| Input Device | `-usb -device usb-tablet` | `-usb -device usb-tablet` | Absolute pointer coordination |
| BIOS Image | Implicit | `-bios <roms>/bios-256k.bin` | Explicit SeaBIOS pointer |
| Management | None | `-qmp unix:...` | Unix domain socket for ACPI powerdown |

---

## 3. Security & Boundary Compliance

- **No Termux Dependency:** The engine runs as an embedded native binary component without referencing `/data/data/com.termux` or shelling out to external processes.
- **Loopback Isolation:** VNC listener is strictly bound to `127.0.0.1:5901`; zero external ports are opened.
- **Process Protection:** The engine executes inside `com.latchi.winpc.next:vm`. An unexpected native signal cannot terminate the Android UI.
