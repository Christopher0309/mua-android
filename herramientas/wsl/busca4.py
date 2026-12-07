import struct, zlib, pickle
ents=pickle.load(open('/root/mua/wad_index.pkl','rb'))
f=open('/mnt/e/Port Aliance/extraido/mua1/z/assetsfb.wad','rb')
x=open('/mnt/e/Port Aliance/logs/cache_shaders/shareable/415607DA.xsh','rb').read()
pos=8; shaders=[]
while pos+12<=len(x):
    h,cnt=struct.unpack_from('<QI',x,pos); n=cnt&0x7fffffff; t=cnt>>31
    shaders.append((h,t,x[pos+12:pos+12+n*4])); pos+=12+n*4
datos={}
for name,meth,csz,usz,off,flag in ents:
    if not name.startswith('shaders/') or usz==0: continue
    f.seek(off); c=f.read(csz)
    d=zlib.decompress(c,-15) if meth==8 else c
    datos[name]=d
    open('/root/mua/'+name.replace('/','_'),'wb').write(d)
hall=0; donde={}
for h,t,uc in shaders:
    for n,d in datos.items():
        if d.find(uc)>=0:
            hall+=1; donde[n]=donde.get(n,0)+1; break
print('shaders de la caché encontrados enteros en shaders/*.igb:',hall,'de',len(shaders))
print(donde)
