"""Package only existing r511 relationships validated against native v5 assets."""
from pathlib import Path
import json, struct, itertools
root = Path(__file__).resolve().parents[2]
assets = root / "android-prototype/app/src/main/assets/lab511"
data = json.loads((assets/"reference-network/logical-corridors-v1.json.gz.bin").read_bytes())
def fixed(p,q):
    return tuple(round(c*1e7) for c in (*p[:2],*q[:2]))
axes={}
for name,rows in itertools.groupby(sorted(data["classifiedAxes"],key=lambda r:r[1]),key=lambda r:r[1]):
    paths=json.loads((root/"canonical-a-roads-v5"/(name.replace(":","-")+".json")).read_bytes())["paths"]
    assert all(len(p)>=2 for p in paths),name
    for key,_,p,q in rows:
        prefix,os,region,ref,path,edge=key.split(":")
        assert (prefix,os,region)==("road","os","GB") and ref.startswith("A")
        i,j=int(path),int(edge)
        assert j>0 and fixed(*paths[i][j-1:j+1])==fixed(p,q),key
        axes[key]=(int(ref[1:]),i,j,*fixed(p,q))
records=[]
for key,a,b,l,h,target,u,v in data["classifiedAliases"]:
    x,y=map(int,key.split(":"))
    assert x<y and 0<=l<h<=1 and 0<=min(u,v)<max(u,v)<=1
    records.append((x,y,*fixed(a,b),l,h,*axes[target][:3],u,v))
if (assets.parent/"uk-road-reference-v1.bin").exists():
    import physical
    physical.package(root,assets,data,records)
with (assets/"classified.bin").open("wb") as out:
    out.write(struct.pack(">ii",len(axes),len(records)))
    for row in sorted(axes.values()):out.write(struct.pack(">7i",*row))
    for row in sorted(records):out.write(struct.pack(">qq4i2d3i2d",*row))
print("Validated reference axes",len(axes),"alias intervals",len(records))
