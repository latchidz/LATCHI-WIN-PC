#!/usr/bin/env python3
"""Bundle the legal/attribution payload into app assets and assert test evidence is clean."""
from pathlib import Path
import json, os, xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
legal = ROOT / 'app/src/main/assets/legal'
legal.mkdir(parents=True, exist_ok=True)
(legal / 'LICENSES.md').write_bytes((ROOT / 'LICENSES.md').read_bytes())
(legal / 'THIRD_PARTY_NOTICES.md').write_bytes((ROOT / 'THIRD_PARTY_LICENSES.md').read_bytes())
(legal / 'TEST_REPORT.md').write_bytes((ROOT / 'TEST_REPORT.md').read_bytes())
(legal / 'GPL-3.0.txt').write_bytes((ROOT / 'COPYING').read_bytes())
rows = []
for f in (ROOT / 'app/build/test-results/testDebugUnitTest').glob('TEST-*.xml'):
    root = ET.parse(f).getroot()
    rows.append({'suite': root.attrib.get('name'), 'tests': int(root.attrib.get('tests', 0)),
                 'failures': int(root.attrib.get('failures', 0)), 'errors': int(root.attrib.get('errors', 0)),
                 'skipped': int(root.attrib.get('skipped', 0))})
if rows:
    assert all(r['failures'] == r['errors'] == 0 for r in rows), 'unit test failures must block packaging'
    evidence = {'source_commit': os.environ.get('CM_COMMIT', ''), 'build_service': 'Codemagic',
                'Android_JVM_resource_unit_tests': rows, 'native_ARM64_execution': 'NOT TESTED',
                'physical_phone_Windows_boot_desktop': 'NOT TESTED', 'performance_GPU_DirectX': 'NOT TESTED / NOT CLAIMED'}
    (legal / 'build-evidence.json').write_text(json.dumps(evidence, indent=2) + '\n')
    with (legal / 'TEST_REPORT.md').open('a') as out:
        out.write('\n\n## This test build: compiled Android/JVM resource tests\n\n' + json.dumps(evidence, indent=2) + '\n\n'
                  'Final APK signature/ABI/hash verification is a separate CI artifact gate.\n')
print('LEGAL_PACKAGE_OK')
