"""Compare bundled CRS names with ORR table 1410 and points with the pinned national rail graph."""
import csv, sqlite3, re, hashlib
from math import sin, cos, tan, sqrt, radians, hypot
def project(lon,lat):
    p = radians(lat)
    a = radians(lon+3)*cos(p)
    e = 0.0066943799901413165
    n = 6378137/sqrt(1-e*pow(sin(p),2))
    t = pow(tan(p),2)
    c = e/(1-e)*pow(cos(p),2)
    m = 6378137*((1-e/4-3*e*e/64-5*e*e*e/256)*p-(3*e/8+3*e*e/32+45*e*e*e/1024)*sin(2*p)+(15*e*e/256+45*e*e*e/1024)*sin(4*p)-35*e*e*e/3072*sin(6*p))
    x = 500000+.9996*n*(a+(1-t+c)*pow(a,3)/6+(5-18*t+t*t+72*c-58*e/(1-e))*pow(a,5)/120)
    y = .9996*(m+n*tan(p)*(a*a/2+(5-t+9*c+4*c*c)*pow(a,4)/24+(61-58*t+t*t+600*c-330*e/(1-e))*pow(a,6)/720))
    return x,y

db=sqlite3.connect('/tmp/n.db')
stations=list(db.execute('select name,x,y from station where exists(select 1 from attachment where station=station.id)'))
print('ORR',hashlib.sha256(open('/tmp/orr.csv','rb').read()).hexdigest())
with open('/tmp/orr.csv',encoding='utf-8-sig') as f:
    rows=csv.reader(f)
    assert 'Three Letter Code' in next(rows)[14]
    official={row[14].strip():row[0].strip() for row in rows if len(row)>14}
def norm(s):
    return re.sub('[^a-z0-9]','',s.lower().removeprefix('london ').removesuffix(' international').replace('&','and'))
names={}
far=[]
missing=[]
different=[]
with open('android-prototype/app/src/main/assets/rail-stations/stations.csv') as f:
    for row in csv.DictReader(f):
        code=row['crsCode']
        name=row['stationName']
        assert code not in names and len(code)==3
        names[code]=name
        x,y=project(float(row['long']),float(row['lat']))
        dist,near=min((hypot(a-x,b-y),n) for n,a,b in stations)
        radius={'STP':650,'SHF':350}.get(code,250)
        if dist>radius: far.append((code,x,y,radius))
        if code not in official: missing.append(code)
        elif name!=official[code]: different.append((code,name,official[code]))
        if code in 'KGX STP WAT WAE SWM NFL EBD YRK'.split():
            print('FOCUS',code,round(dist),near,official.get(code))
print('COUNTS',len(names),len(official),len(different),len(missing),len(far))
print('MISSING',missing)
for code,name,target in different:
    print('LABEL',code,name,'=>',target)

# Stations without platform links can still have valid track geometry.
from collections import defaultdict
bins=defaultdict(list)
for code,x,y,radius in far:
    bins[int(x//1000),int(y//1000)].append((code,x,y,radius))
best={code:float('inf') for code,*_ in far}
for ax,ay,bx,by in db.execute('select ax,ay,bx,by from edge'):
    dx,dy=bx-ax,by-ay
    for i in range(int((min(ax,bx)-650)//1000),int((max(ax,bx)+650)//1000)+1):
        for j in range(int((min(ay,by)-650)//1000),int((max(ay,by)+650)//1000)+1):
            for code,x,y,radius in bins.get((i,j),()):
                t=max(0,min(1,((x-ax)*dx+(y-ay)*dy)/(dx*dx+dy*dy or 1)))
                best[code]=min(best[code],hypot(x-ax-t*dx,y-ay-t*dy))
print('OUTSIDE',[(code,best[code]) for code,x,y,radius in far if best[code]>radius])
print('OVER100',[(code,round(d)) for code,d in best.items() if 100<d<1000])

# Independently check coordinates against DfT national railway station access nodes.
import urllib.request, io
url='https://naptan.api.dft.gov.uk/v1/access-nodes?dataFormat=csv&atcoAreaCodes=910'
data=urllib.request.urlopen(url,timeout=90).read()
print('DFT',len(data),hashlib.sha256(data).hexdigest(),data[:600])
import subprocess, sys
subprocess.run([sys.executable,'-m','pip','install','--target','/tmp/railproj','--only-binary=:all:','pyproj==3.7.2'],check=True)
sys.path.insert(0,"/tmp/railproj")
from pyproj import Transformer
osgb=Transformer.from_crs(27700,32630,always_xy=True)
points=[]
for row in csv.DictReader(io.StringIO(data.decode('utf-8-sig'))):
    if row['StopType']=='RLY' and row['Status'].lower()=='active':
        if row['Easting'] and row['Northing']:
            points.append((*osgb.transform(float(row['Easting']),float(row['Northing'])),row['CommonName']))
        elif row['Longitude'] and row['Latitude']:
            points.append((*project(float(row['Longitude']),float(row['Latitude'])),row['CommonName']))
print('NODES',len(points),points[:2])
distant=[]
mismatch=[]
with open('android-prototype/app/src/main/assets/rail-stations/stations.csv') as f:
    for row in csv.DictReader(f):
        code=row['crsCode']
        x,y=project(float(row['long']),float(row['lat']))
        d,label=min((hypot(a-x,b-y),name) for a,b,name in points)
        if d>{'STP':650,'SHF':350}.get(code,250): distant.append((code,round(d),label))
        if norm(row['stationName'])!=norm(label.replace('Rail Station','').strip()): mismatch.append((code,label))
        if code in 'KGX STP WAT WAE SWM NFL EBD YRK'.split(): print('NODE',code,round(d),label)
print('DISTANT',len(distant),distant)
print('MISMATCH',len(mismatch),mismatch)
