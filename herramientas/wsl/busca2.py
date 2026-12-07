import struct, glob, os, zlib
x=open('/mnt/e/Port Aliance/logs/cache_shaders/shareable/415607DA.xsh','rb').read()
pos=8; shaders=[]
while pos+12<=len(x):
    h,cnt=struct.unpack_from('<QI',x,pos); n=cnt&0x7fffffff; t=cnt>>31
    uc=x[pos+12:pos+12+n*4]
    if len(uc)<n*4: break
    shaders.append((h,t,uc)); pos+=12+n*4
print('shaders',len(shaders),'VS',sum(1 for s in shaders if s[1]==0),'PS',sum(1 for s in shaders if s[1]==1))
img=open('/root/mua/mua1.bin','rb').read()
def busca(datos):
    return sum(1 for s in shaders if datos.find(s[2][:min(48,len(s[2]))])>=0)
print('en default.xex:',busca(img))
game='/mnt/e/Port Aliance/extraido/mua1'
import collections
ext=collections.Counter(os.path.splitext(f)[1] for f in glob.glob(game+'/**/*',recursive=True) if os.path.isfile(f))
print(ext)
tot=0
for f in glob.glob(game+'/z/**/*',recursive=True)[:400]:
    if not os.path.isfile(f): continue
    d=open(f,'rb').read()
    c=busca(d)
    if c: print(os.path.relpath(f,game),len(d),c); tot+=c
print('total en z (sin descomprimir):',tot)
w=[f for f in glob.glob(game+'/**/*.wad',recursive=True)][0]
print('wad',w,os.path.getsize(w))
d=open(w,'rb').read()
print('crudo en wad:',busca(d))
print(d[:64])
