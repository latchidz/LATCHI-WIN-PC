# LATCHI WIN PC — Quality Assurance & Test Verification Report
**Target Release:** `1.0.0-alpha4-next`  
**Date:** 2026-10-09  

---

## 1. Test Verification Summary

```
NEXT_CORE_TESTS_PASS=40
SOURCE_BOUNDARIES_PASS=0_FINDINGS
LEGAL_PACKAGE_OK=VERIFIED
CORRESPONDING_SOURCE_ARCHIVES_VERIFIED=17
```

---

## 2. Core Protocol Test Results (`tools/test_core.py`)

All 40 unit and invariant tests execute on the real production Java classes against synthetic and binary fixtures:

1. `qcow2 create+deep check 40GiB`: PASSED
2. `qcow2 never overwrites existing disk`: PASSED
3. `qcow2 truncated rejected`: PASSED
4. `qcow2 existing bytes preserved`: PASSED
5. `qcow2 lazy_refcounts accepted`: PASSED
6. `qcow2 compatible bits safely ignored per spec`: PASSED
7. `qcow2 dirty flag reported not repaired`: PASSED
8. `qcow2 backing file rejected`: PASSED
9. `qcow2 header inspect: capacity+flags`: PASSED
10. `header inspect accepts QEMU modern header_length=112`: PASSED
11. `header inspect accepts QCOW2 v2`: PASSED
12. `qcow2 unknown incompat bit rejected`: PASSED
13. `header inspect rejects truncated`: PASSED
14. `header inspect rejects non-qcow2`: PASSED
15. `header inspect accepts lazy_refcounts`: PASSED
16. `rfb SetPixelFormat wire layout`: PASSED
17. `rfb SetEncodings copyrect+raw+desktopsize`: PASSED
18. `rfb security picks None`: PASSED
19. `rfb server init parsed`: PASSED
20. `rfb update applied 3 rects`: PASSED
21. `rfb desktop resize applied`: PASSED
22. `rfb raw B,G,R,X to ARGB`: PASSED
23. `rfb copyrect moves region`: PASSED
24. `rfb unknown encoding rejected`: PASSED
25. `rfb rect out of bounds rejected`: PASSED
26. `rfb key+pointer message layout`: PASSED
27. `rfb keys letters/digits`: PASSED
28. `rfb keys specials`: PASSED
29. `rfb keys modifiers/unmapped`: PASSED
30. `qmp greeting parsed`: PASSED
31. `qmp handshake frame`: PASSED
32. `qmp execute frame`: PASSED
33. `qmp powerdown allowed`: PASSED
34. `qmp savevm via human-monitor allowed`: PASSED
35. `qmp arbitrary command rejected`: PASSED
36. `qmp raw monitor injection rejected`: PASSED
37. `qmp blockcommit rejected`: PASSED
38. `qmp return parsed`: PASSED
39. `qmp event surfaced`: PASSED
40. `qmp error classified`: PASSED

---

## 3. Mandatory Honesty Matrix

| Verification Tier | Claim / Capability | Status | Evidence |
| :--- | :--- | :--- | :--- |
| Core Protocol Logic | Pure Java QCOW2, RFB, QMP | **UNIT TEST PASSED** | 40/40 checks pass on host JVM |
| Source Isolation | Zero Termux paths, zero open VNC | **SOURCE BOUNDARIES PASSED** | `validate_project.py` (0 findings) |
| APK Assembly & Signing | ARM64-v8a standalone APK | **BUILD PASSED** | Codemagic CI automated build |
| Engine Process Isolation | Crash safety via `:vm` | **DESIGN VERIFIED** | `VmService` in dedicated process |
| Physical Windows 10 Boot | Full desktop boot on user phone | **NOT TESTED** | Hardware execution pending owner test |
