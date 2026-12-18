#!/usr/bin/env python3
"""Equivalent-source-access companion for the owner test APK. No ISO/disk/APK/keystore/private CI data."""
from pathlib import Path
import argparse,hashlib,json,subprocess,zipfile
from prepare_sources import sha
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--cache',type=Path,default=ROOT/'.cache/corresponding-sources');p.add_argument('--output',type=Path,required=True);args=p.parse_args()
lock=json.loads((ROOT/'sources.lock.json').read_text());files=subprocess.check_output(['git','ls-files','-z'],cwd=ROOT).decode().split('\0');commit=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip();args.output.parent.mkdir(parents=True,exist_ok=True)
for extra in ['app/gradle.lockfile','gradle/verification-metadata.xml']:
 if (ROOT/extra).is_file()and extra not in files:files.append(extra)
with zipfile.ZipFile(args.output,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=3,allowZip64=True)as z:
 z.writestr('LATCHI-WIN-PC/SOURCE_REVISION.txt','Source commit: '+commit+'\nAndroid identity: com.latchi.winpc\nNative engine reused unchanged from engine.lock.json, not rebuilt.\nNo Windows media or guest disks included.\nSee ARCHITECTURE.md, LICENSES.md and sources.lock.json.\n')
 for relative in sorted(set(files)):
  if not relative:continue
  assert not relative.startswith('/')and'..'not in Path(relative).parts
  assert not relative.lower().endswith(('.apk','.aab','.iso','.qcow2','.keystore','.jks','.p12','.pem','.key','.fd','.img'))
  assert '.private'not in relative and '/build/'not in relative
  path=ROOT/relative
  if path.is_file():z.write(path,'LATCHI-WIN-PC/'+relative)
 for item in lock['archives']:
  path=args.cache/item['file'];assert path.stat().st_size==item['bytes']and sha(path)==item['sha256'];z.write(path,'LATCHI-WIN-PC/native-corresponding-sources/'+item['file'],compress_type=zipfile.ZIP_STORED)
print(json.dumps({'artifact':args.output.name,'bytes':args.output.stat().st_size,'sha256':sha(args.output),'source_commit':commit,'corresponding_archives':len(lock['archives'])}))
