# LATCHI WIN PC — Build Specification
**Target Release:** `1.0.0-alpha4-next`  
**Target Platform:** Android (ARM64-v8a)  
**Compile SDK:** 36 | **Min SDK:** 30 | **Target SDK:** 35  

---

## 1. Local Verification Commands

Run the host validation test gates:

```bash
# 1. Run core protocol tests (40 assertions)
python3 tools/test_core.py

# 2. Run static source boundary validator
python3 tools/validate_project.py

# 3. Verify GPL-3.0 legal and third-party notices
python3 tools/package_legal.py

# 4. Verify corresponding source archives (17 packages)
python3 tools/prepare_sources.py
```

---

## 2. Codemagic Automated CI Pipeline

The CI workflow `winpc-owner-test` runs on a macOS M2 runner:
1. Configures Android SDK 36 and build-tools 36.0.0.
2. Unlocks preserved owner test keystore (`WINPC_TEST_KEYSTORE_B64`).
3. Executes static boundary, protocol, and license checks.
4. Compiles `:app:assembleDebug` and tests with Gradle 8.11.1 / Java 17.
5. Verifies static APK alignment, 16 KiB page boundary compliance, and ELF64 architecture.
6. Exports standalone APK: `LATCHI-WIN-PC-NEXT-1.0.0-alpha4-next-arm64-v8a.apk`.
