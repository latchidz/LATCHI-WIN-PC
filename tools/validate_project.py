#!/usr/bin/env python3
"""Static source-boundary checks for the next-generation project (spec-driven)."""
from pathlib import Path
import json, re, sys

ROOT = Path(__file__).resolve().parents[1]
JAVA = list((ROOT / 'app/src/main/java').rglob('*.java'))
assert JAVA, 'no java sources'
findings = []

def scan(pattern, label, files=JAVA):
    hits = []
    rx = re.compile(pattern)
    for f in files:
        for i, line in enumerate(f.read_text(encoding='utf-8').splitlines(), 1):
            if rx.search(line) and not line.strip().startswith(('//', '*')):
                hits.append(f'{f.relative_to(ROOT)}:{i}')
    if hits:
        findings.append((label, hits))

# The new app must never depend on Termux paths or shell out to external tools.
scan(r'com\.termux|/data/data/com\.termux', 'TERMUX_DEPENDENCY')
scan(r'pkill|kill -9|SIGKILL', 'FORCE_KILL_ROUTINE')
# VNC must never listen on a wildcard/open interface; unix socket only.
scan(r'-vnc\s+["\']?:', 'OPEN_VNC_LISTENER')
scan(r'file\.locking\s*=\s*off|cache\s*=\s*unsafe', 'DISK_SAFETY_BYPASS')
# Old project identity must not leak into the new app; only the exact pinned JNI stub namespace is referenced.
scan(r'com\.latchi\.winpc(?!\.next)', 'OLD_PACKAGE_LEAK', files=[p for p in JAVA if 'core' not in str(p) or True])
scan(r'com\.max2idea(?!\.android\.qube\.jni)', 'OLD_UPSTREAM_NAMESPACE')

status = 'SOURCE_BOUNDARIES_PASS' if not findings else 'SOURCE_BOUNDARIES_FAIL'
out = ROOT / 'verification'
out.mkdir(exist_ok=True)
report = {'status': status, 'findings': [{'check': c, 'locations': h} for c, h in findings]}
(out / 'source-boundaries.json').write_text(json.dumps(report, indent=1) + '\n')
print(json.dumps(report, indent=1))
sys.exit(0 if not findings else 1)
