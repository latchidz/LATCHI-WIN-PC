#!/usr/bin/env python3
"""Verify/reuse pinned GPL upstream engine. Extract no signer, Dex, unknown ABI or other guest backend.
Does NOT build Android; the Android compilation/signing venue is Codemagic only.
"""
import argparse,hashlib,json,os,struct,urllib.request,zipfile
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
def digest(p):
 h=hashlib.sha256()
 with p.open('rb')as f:
  for b in iter(lambda:f.read(262144),b''):h.update(b)
 return h.hexdigest()
def elf(data):
 assert data[:6]==b'\x7fELF\x02\x01'and struct.unpack_from('<H',data,18)[0]==183,'AArch64 ELF required'
 phoff=struct.unpack_from('<Q',data,32)[0];size,count=struct.unpack_from('<HH',data,54);align=[];stack_exec=False
 for i in range(count):
  t,flags,offset,vaddr,paddr,filesz,memsz,a=struct.unpack_from('<IIQQQQQQ',data,phoff+i*size)
  if t==1:assert a>=16384 and offset%16384==vaddr%16384,'16-KiB PT_LOAD incompatibility';align.append(a)
  if t==0x6474e551:stack_exec=bool(flags&1)
 assert align and not stack_exec,'Executable stack or absent load segments'
 return {'ELF64_AArch64':True,'PT_LOAD_16KiB_aligned':True,'executable_stack':False}
def main():
 p=argparse.ArgumentParser();p.add_argument('--apk',type=Path);p.add_argument('--cache',type=Path,default=ROOT/'.cache');args=p.parse_args()
 lock=json.loads((ROOT/'engine.lock.json').read_text());cache=args.cache;cache.mkdir(parents=True,exist_ok=True);apk=args.apk or cache/lock['artifact']
 if not apk.exists():
  tmp=apk.with_suffix('.partial');size=0
  req=urllib.request.Request(lock['url'],headers={'User-Agent':'LATCHI-WIN-PC-engine-lock'})
  with urllib.request.urlopen(req,timeout=90)as r,tmp.open('wb')as out:
   while True:
    b=r.read(262144)
    if not b:break
    size+=len(b);assert size<=lock['bytes'],'Oversized upstream artifact';out.write(b)
  assert size==lock['bytes']and digest(tmp)==lock['sha256'],'Upstream artifact checksum mismatch'
  tmp.replace(apk)
 assert apk.stat().st_size==lock['bytes']and digest(apk)==lock['sha256'],'Untrusted cached engine APK'
 out=[]
 with zipfile.ZipFile(apk)as z:
  for item in lock['selected_entries']:
   name=item['path'];assert '..'not in Path(name).parts
   data=(ROOT/item['source_file']).read_bytes()if 'source_file'in item else z.read(name);assert len(data)==item['bytes']and hashlib.sha256(data).hexdigest()==item['sha256'],'Engine-entry checksum mismatch'
   if name.startswith('lib/arm64-v8a/'):
    check=elf(data);dest=ROOT/'app/src/main/jniLibs/arm64-v8a'/Path(name).name
    if name.endswith('libqube.so'):
     for symbol in [b'Java_com_max2idea_android_qube_jni_VMExecutor_start',b'Java_com_max2idea_android_qube_jni_QubeGfx_']:
      assert symbol in data,'Expected upstream JNI namespace missing'
   else:
    assert name.startswith('assets/roms/');dest=ROOT/'app/src/main/assets'/name[len('assets/'):];check={}
   dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(data);out.append(dict(item,**check))
 assets=ROOT/'app/src/main/assets';assets.mkdir(parents=True,exist_ok=True)
 (assets/'QEMU_VERSION').write_text('7.2.22\n');(assets/'engine-manifest.json').write_text(json.dumps(lock,indent=2)+'\n')
 result={'status':'PINNED_ENGINE_SELECTED_ENTRIES_VERIFIED','upstream_apk_sha256':lock['sha256'],'entries':out,'runtime_tested':False}
 evidence=ROOT/'verification';evidence.mkdir(exist_ok=True);(evidence/'engine-static.json').write_text(json.dumps(result,indent=2)+'\n');print(json.dumps(result,indent=2))
if __name__=='__main__':main()
