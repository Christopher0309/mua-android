import struct, zlib, collections, os, sys
w='/mnt/e/Port Aliance/extraido/mua1/z/assetsfb.wad'
f=open(w,'rb'); size=os.path.getsize(w)
ents=[]; pos=0
while pos<size:
    f.seek(pos); h=f.read(30)
    if len(h)<30 or h[:4]!=b'PK\x03\x04': break
    ver,flag,meth,t,d,crc,csz,usz,nl,el=struct.unpack('<HHHHHIIIHH',h[4:30])
    name=f.read(nl).decode('latin1')
    data_off=pos+30+nl+el
    ents.append((name,meth,csz,usz,data_off,flag))
    pos=data_off+csz
print('entradas',len(ents),'fin en',pos,'de',size)
ext=collections.Counter(os.path.splitext(e[0])[1] for e in ents)
print(ext.most_common(25))
print(collections.Counter(e[0].split('/')[0] for e in ents).most_common(30))
for e in ents:
    n=e[0].lower()
    if 'shader' in n or 'fx' in n.split('/')[0]: print(e[0],e[3])
import pickle; pickle.dump(ents,open('/root/mua/wad_index.pkl','wb'))
