#!/usr/bin/env bash
# LATCHI WIN PC (next) — CI preparation: signer material, engine, sources, host tests.
set -euo pipefail
mkdir -p "$CM_BUILD_DIR/.private-ci" "$CM_EXPORT_DIR"
chmod 700 "$CM_BUILD_DIR/.private-ci"
SIGNER="$CM_BUILD_DIR/.private-ci/winpc-test.keystore"
# An owner installation already exists. A missing secret must never mint a replacement signer.
if [[ -z "${WINPC_TEST_KEYSTORE_B64:-}" ]]; then
  echo 'PRESERVED_WINPC_TEST_SIGNER_REQUIRED_NO_REPLACEMENT_GENERATED' >&2
  exit 1
fi
printf '%s' "$WINPC_TEST_KEYSTORE_B64" | base64 --decode > "$SIGNER"
chmod 600 "$SIGNER"
echo "WINPC_TEST_KEYSTORE=$SIGNER" >> "$CM_ENV"
python3 -m pip install --quiet cryptography==46.0.3
python3 tools/protect_test_signer.py "$SIGNER" "$CM_EXPORT_DIR/LATCHI-WIN-PC-NEXT-test-signer.ENCRYPTED.json"
python3 tools/prepare_engine.py
python3 tools/prepare_sources.py
python3 tools/validate_project.py
python3 tools/test_core.py
python3 tools/package_legal.py
