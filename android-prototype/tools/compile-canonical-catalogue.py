"""Compile the existing LAB equivalences into a streaming display index.
Usage: python3 catalogue.py logical-corridors-v1.json.gz canonical.bin
Only public reference data. No discovery or route data here.
"""
import sys, gzip, json, struct, collections, hashlib
raw=open(sys.argv[1],"rb").read()
assert hashlib.sha256(raw).hexdigest()=="25cf2efe7bece9cd4ad72e26ce7fe890adbfe92489a592ff6a2976edf86115af"
d=json.loads(gzip.decompress(raw))
assert d['version']=='logical-corridors-v1'
def coords(a,b):
 return tuple(round(x*1e7) for p in sorted([a,b]) for x in p)
axes={k:(name,coords(a,b)) for _,name,ls in d['corridors'] for k,a,b in ls}
groups=collections.defaultdict(list)
for rec in d['aliases']:groups[rec[0]].append(rec)
rows=[]
for sid,ls in groups.items():
 if sid in axes or not 0<len(ls)<=64:continue
 s=coords(*ls[0][1:3]);targets=[];cursor=0
 for _,a,b,f,t,z,g,h,reason in ls:
  if (coords(a,b)!=s or f!=cursor or not f<t<=1 or not 0<=min(g,h)<max(g,h)<=1
      or reason not in ('mapped-sidewalk','street-frontage-topology') or z not in axes):break
  cursor=t
  targets.append((z,axes[z][1]))
 else:
  if cursor==1 and len({axes[z][0] for z,_ in targets})==1:rows.append((sid,s,targets))
def pack(k,s):
 return struct.pack('>2q4i',*map(int,k.split(':')),*s)
with open(sys.argv[2],'wb') as out:
 out.write(struct.pack('>ii',0x52504331,len(rows)))
 for k,s,targets in rows:
  out.write(pack(k,s)+bytes([len(targets)]))
  for z,p in targets:out.write(pack(z,p))
print(len(rows))
