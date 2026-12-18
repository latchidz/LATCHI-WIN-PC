#!/usr/bin/env python3
"""Compile and run the REAL production pure-Java cores against the host self-test.
org.json is a host-test-only dependency (on Android it is a framework class),
fetched once from Maven Central and pinned by SHA-256."""
from pathlib import Path
import hashlib, json, subprocess, sys, urllib.request

ROOT = Path(__file__).resolve().parents[1]
JSON_JAR = ROOT / '.cache/test-libs/json-20240303.jar'
JSON_URL = 'https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar'
JSON_SHA256 = '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed'


def digest(p):
    h = hashlib.sha256()
    with open(p, 'rb') as f:
        for b in iter(lambda: f.read(262144), b''):
            h.update(b)
    return h.hexdigest()


def ensure_json():
    if not JSON_JAR.exists():
        JSON_JAR.parent.mkdir(parents=True, exist_ok=True)
        tmp = JSON_JAR.with_suffix('.partial')
        req = urllib.request.Request(JSON_URL, headers={'User-Agent': 'latchi-next-test-core'})
        with urllib.request.urlopen(req, timeout=60) as r, open(tmp, 'wb') as out:
            out.write(r.read())
        assert digest(tmp) == JSON_SHA256, 'org.json host-test jar hash mismatch'
        tmp.rename(JSON_JAR)
    assert digest(JSON_JAR) == JSON_SHA256


def run(cmd):
    print('+', ' '.join(map(str, cmd)))
    subprocess.run(list(map(str, cmd)), check=True)


def main():
    ensure_json()
    classes = ROOT / '.cache/test-classes'
    if classes.exists():
        import shutil; shutil.rmtree(classes)
    classes.mkdir(parents=True)
    sources = sorted((ROOT / 'app/src/main/java/com/latchi/winpc/next/core').rglob('*.java')) + [ROOT / 'tests/CoreSelfTest.java']
    assert sources, 'no core sources found'
    run(['javac', '-encoding', 'UTF-8', '-cp', str(JSON_JAR), '-d', classes] + sources)
    cp = f"{classes}:{JSON_JAR}"
    result = subprocess.run(['java', '-cp', cp, 'com.latchi.winpc.next.tests.CoreSelfTest'], capture_output=True, text=True)
    print(result.stdout)
    if result.returncode != 0:
        print(result.stderr)
        sys.exit(result.returncode)
    line = [l for l in result.stdout.splitlines() if l.startswith('NEXT_CORE_TESTS_PASS=')]
    assert line, 'host self-test did not report pass count'
    count = int(line[0].split('=')[1])
    out = ROOT / 'verification'
    out.mkdir(exist_ok=True)
    (out / 'core-tests.json').write_text(json.dumps({'assertions': count, 'scope': 'host JVM only; device/runtime NOT TESTED'}, indent=1) + '\n')
    print(f'NEXT_CORE_TESTS_PASS={count}')


if __name__ == '__main__':
    main()
