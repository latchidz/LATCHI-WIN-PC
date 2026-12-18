# Licenses, attribution and corresponding source

## Application and foundation

LATCHI changes: Copyright (C) 2026 LATCHI contributors, GPL-3.0-only unless a file states
otherwise. Full GPLv3: [COPYING](COPYING). This is a fresh project (the retired 0.4.x app
was permanently deleted by owner decision); only reviewed, self-contained units were
carried over: the RFB/QCOW2 protocol cores (original LATCHI code), and the unchanged
selected native engine libraries.

The native engine **reuses unchanged** selected libraries from the stable QEMU 7.2.22/ARM64
QubeVM 7.1.8 upstream APK (GPL), whose whole-archive SHA256 and extracted-entry hashes are
pinned in `engine.lock.json`. The stable tag resolves to the same audited source commit
(95e2967d750981e106901cba1fde1853bc15bc23). VNC/QMP support is present in the pinned
library (verified symbolically); functional verification happens on-device. No upstream
public test keystore is included or used. If/when QubeVM-derived JNI launcher source is
carried into `engine/` in a later phase, original Max Kastanas 2012/Limbo and Rhn 2026
copyright headers and notices will be retained and recorded here.

The corresponding source for the engine is fetched by hash in CI (sources.lock.json) and
published as a build artifact with every build (`LATCHI-WIN-PC-NEXT-corresponding-source.zip`).

## Native and Java components

Component-specific licenses remain in force; this application does not relicense
QEMU/firmware/dependencies as GPLv3 merely because the Java application is GPLv3.

| Component | Source/version/provenance | License summary |
|---|---|---|
| QEMU | 7.2.22 official source plus pinned QubeVM 7.2.22 patch/addons | Whole-program GPLv2; individual files/components have their own GPL/LGPL/BSD/MIT notices; see QEMU LICENSE/COPYING/COPYING.LIB |
| SeaBIOS / standard VGA / kvmvapic firmware | Selected firmware exactly matches corresponding QEMU source tarball; relevant roms/pc-bios source included | Firmware-specific GPL/LGPL/per-file notices |
| GLib | 2.90.2 and QubeVM qemu7 patch | LGPL-2.1-or-later and per-file notices |
| libffi | 3.8.3 upstream build dependency | MIT-style |
| pixman | 0.46.4 | MIT-style |
| libslirp | 4.9.8 and QubeVM patch | BSD-style/per-file notices |
| libepoxy / virglrenderer | pinned in sources.lock.json | MIT-style |
| JUnit / Robolectric / AndroidX Test | 4.13.2 / 4.16.1 / 1.7.0 | EPL-1.0 / Apache-2.0 / Apache-2.0 — tests only, not in the APK runtime path |
| org.json (host tests only) | 20240303, pinned SHA-256 in tools/test_core.py | MIT-style — host-test classpath only; on Android org.json is a framework class |

Windows itself is **not** included: the user supplies their own licensed Windows disk
image; the app never downloads or redistributes Microsoft binaries.
