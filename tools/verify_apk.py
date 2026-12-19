#!/usr/bin/env python3
"""Independent static artifact verifier; no install/build/sign/guest-runtime claim."""
from pathlib import Path
import argparse, hashlib, json, re, subprocess, zipfile
from prepare_engine import elf, digest

ROOT = Path(__file__).resolve().parents[1]
APP_ID = 'com.latchi.winpc.next'
VERSION_CODE = '6'
VERSION_NAME = '1.0.0-alpha6-runtime'


def check(apk, tools):
    def cmd(name, *args):
        return subprocess.check_output([str(tools / name), *map(str, args)], stderr=subprocess.STDOUT, text=True)

    signer = cmd('apksigner', 'verify', '--verbose', '--print-certs', apk)
    certs = sorted(set(re.findall(r'certificate SHA-256 digest:\s*([a-f0-9]{64})', signer)))
    assert len(certs) == 1, 'Unexpected signer count'
    expected = json.loads((ROOT / 'ci/test-signer-certificate.json').read_text())
    assert expected['applicationId'] == APP_ID and certs[0] == expected['certificate_sha256'], 'Preserved owner test signer mismatch'
    badging = cmd('aapt2', 'dump', 'badging', apk)
    m = re.search(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging)
    assert m and m[1] == APP_ID and m[2] == VERSION_CODE and m[3] == VERSION_NAME, f'badging mismatch: {m and m.groups()}'
    assert 'application-debuggable' in badging, 'This stage must remain a clearly labeled test/debug APK'
    assert "native-code: 'arm64-v8a'" in badging
    permissions = cmd('aapt2', 'dump', 'permissions', apk)
    for p in ['MANAGE_EXTERNAL_STORAGE', 'READ_EXTERNAL_STORAGE', 'WRITE_EXTERNAL_STORAGE', 'RECORD_AUDIO', 'REQUEST_INSTALL_PACKAGES']:
        assert 'android.permission.' + p not in permissions, 'Unexpected sensitive permission'
    # zipalign -c -P 16 <align>: verify() in AOSP ZipAlign.cpp computes offset % alignTo for
    # every STORED entry. -P 16 makes .so entries require pageSize (16384) alignment; all other
    # stored entries use <align> as a BYTE alignment, so it MUST be a power of two. The legacy
    # value '6' is not a power of two and makes the check non-deterministic across packaging
    # layouts (e.g. a 16 KiB-aligned .so lands at offset%6 != 0). Use the standard 4-byte
    # default alignment that AOSP/AGP use for dex/arsc, keeping the -P 16 page check for .so.
    cmd('zipalign', '-c', '-P', '16', '4', apk)
    lock = json.loads((ROOT / 'engine.lock.json').read_text())
    rows = []
    with zipfile.ZipFile(apk) as z:
        assert z.testzip() is None
        names = z.namelist()
        assert all(not n.startswith('/') and '..' not in Path(n).parts for n in names)
        assert not any(n.lower().endswith(('.iso', '.qcow2', '.keystore', '.jks', '.p12', '.pem', '.key')) for n in names)
        native = {n for n in names if n.startswith('lib/')}
        expected = {x['path'] for x in lock['selected_entries'] if x['path'].startswith('lib/')}
        assert native == expected, 'Unexpected ABI/library set'
        for row in lock['selected_entries']:
            data = z.read(row['path'])
            assert len(data) == row['bytes'] and hashlib.sha256(data).hexdigest() == row['sha256']
            flags = elf(data) if row['path'].endswith('.so') else {}
            rows.append(dict(row, **flags))
        for n in ['assets/legal/GPL-3.0.txt', 'assets/legal/LICENSES.md', 'assets/legal/THIRD_PARTY_NOTICES.md', 'assets/legal/TEST_REPORT.md', 'assets/QEMU_VERSION']:
            assert n in names, f'missing {n}'
        assert z.read('assets/QEMU_VERSION').strip() == b'7.2.22'
    result = {'apk': str(apk), 'sha256': digest(apk), 'signer_certificate_sha256': certs[0], 'applicationId': APP_ID,
              'versionCode': VERSION_CODE, 'versionName': VERSION_NAME, 'engine_entries': rows,
              'device_runtime': 'NOT TESTED', 'windows_boot': 'NOT TESTED'}
    return result


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--apk', type=Path, required=True)
    p.add_argument('--tools', type=Path, required=True)
    p.add_argument('--output', type=Path, required=True)
    args = p.parse_args()
    result = check(args.apk, args.tools)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=1) + '\n')
    print(json.dumps(result, indent=1))


if __name__ == '__main__':
    main()
