# THIRD_PARTY_LICENSES — LATCHI WIN PC (Next Generation)

The app bundles/uses only open-source components with compatible licenses. No closed-source
application (including RealVNC or similar) was decompiled or copied. Windows itself is
**not** included: the user supplies their own licensed Windows disk image; the app never
downloads or redistributes Microsoft binaries.

| Component | Version / source | License | Use |
|---|---|---|---|
| QEMU (qemu-system-x86_64 + firmware) | 7.2.22, from GPL QubeVM 7.1.8 pinned build (source commit 95e2967) | GPL-2.0 | x86_64 emulation engine (TCG), SeaBIOS boot, VNC server, QMP |
| SeaBIOS | bundled with QEMU build | LGPL-3.0 | BIOS firmware |
| QubeVM | 7.1.8 (95e2967d750981e106901cba1fde1853bc15bc23) | GPL-3.0 | provenance of the pinned engine binaries (attribution retained) |
| GLib / libffi / pixman / libslirp / libepoxy / virglrenderer | versions pinned in sources.lock.json | LGPL-2.1 / MIT / MIT / BSD-3 / MIT / MIT | QEMU dependencies (prebuilt, unchanged) |
| JUnit / Robolectric / AndroidX Test | 4.13.2 / 4.16.1 / 1.7.0 | EPL-1.0 / Apache-2.0 / Apache-2.0 | tests only, not in APK runtime path |
| org.json | 20240303 | MIT-style | host-test classpath only (framework class on Android) |
