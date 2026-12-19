#!/usr/bin/env bash
# LATCHI WIN PC (next) — verify the assembled APK and collect matching evidence only.
set -euo pipefail
APK="$CM_EXPORT_DIR/LATCHI-WIN-PC-NEXT-1.0.0-alpha6-runtime-arm64-v8a.apk"
cp app/build/outputs/apk/debug/app-debug.apk "$APK"
python3 tools/verify_apk.py --apk "$APK" --tools "$ANDROID_HOME/build-tools/36.0.0" --output verification/apk-static.json
python3 tools/bundle_sources.py --output "$CM_EXPORT_DIR/LATCHI-WIN-PC-NEXT-corresponding-source.zip"
python3 - <<'PY'
from pathlib import Path
import hashlib,json,os,subprocess,zipfile
root=Path.cwd();out=Path(os.environ['CM_EXPORT_DIR']);commit=subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip();rows=[]
for p in sorted(out.iterdir()):
 if p.name.endswith(('.apk','source.zip')):
  h=hashlib.sha256()
  with p.open('rb')as f:
   for b in iter(lambda:f.read(262144),b''):h.update(b)
  rows.append({'file':p.name,'bytes':p.stat().st_size,'sha256':h.hexdigest()})
evidence={'build_service':'Codemagic','source_commit':commit,'artifacts':rows,'native_ARM64_runtime':'NOT TESTED','Windows_boot_desktop':'NOT TESTED','phone_acceptance':'NOT TESTED','GitHub_Release_published':False};(root/'verification/build-artifacts.json').write_text(json.dumps(evidence,indent=2)+'\n')
with zipfile.ZipFile(out/'LATCHI-WIN-PC-NEXT-verification.zip','w',zipfile.ZIP_DEFLATED)as z:
 for folder in ['verification','app/build/test-results','app/build/reports']:
  for f in (root/folder).rglob('*'):
   if f.is_file()and f.stat().st_size<5*1024*1024:z.write(f,str(f.relative_to(root)))
print(json.dumps(evidence,indent=2))
PY
