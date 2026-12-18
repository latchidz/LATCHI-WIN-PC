#!/usr/bin/env python3
"""Fetch exact corresponding-source archives using SHA256/size locks; NEVER execute downloaded scripts."""
from pathlib import Path
import argparse,concurrent.futures,hashlib,json,urllib.request
ROOT=Path(__file__).resolve().parents[1]
def sha(p):
 h=hashlib.sha256()
 with p.open('rb')as f:
  for b in iter(lambda:f.read(262144),b''):h.update(b)
 return h.hexdigest()
def main():
 p=argparse.ArgumentParser();p.add_argument('--cache',type=Path,default=ROOT/'.cache/corresponding-sources');args=p.parse_args();args.cache.mkdir(parents=True,exist_ok=True)
 lock=json.loads((ROOT/'sources.lock.json').read_text())
 def one(item):
  assert '/'not in item['file']and'..'not in item['file'];dest=args.cache/item['file']
  if not dest.is_file()or dest.stat().st_size!=item['bytes']or sha(dest)!=item['sha256']:
   temp=dest.with_suffix(dest.suffix+'.partial');count=0
   with urllib.request.urlopen(item['url'],timeout=120)as r,temp.open('wb')as out:
    while True:
     b=r.read(262144)
     if not b:break
     count+=len(b);assert count<=item['bytes'],'Source archive exceeded locked size';out.write(b)
   assert count==item['bytes']and sha(temp)==item['sha256'],'Corresponding-source digest mismatch';temp.replace(dest)
  print('SOURCE_VERIFIED',item['file'],item['sha256'],flush=True)
 with concurrent.futures.ThreadPoolExecutor(max_workers=5)as e:list(e.map(one,lock['archives']))
 print('ALL_CORRESPONDING_SOURCE_ARCHIVES_VERIFIED',len(lock['archives']))
if __name__=='__main__':main()
