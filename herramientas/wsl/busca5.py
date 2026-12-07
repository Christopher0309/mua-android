import struct
x=open('/mnt/e/Port Aliance/logs/cache_shaders/shareable/415607DA.xsh','rb').read()
pos=8; shaders=[]
while pos+12<=len(x):
    h,cnt=struct.unpack_from('<QI',x,pos); n=cnt&0x7fffffff; t=cnt>>31
    shaders.append((h,t,x[pos+12:pos+12+n*4])); pos+=12+n*4
d=open('/root/mua/shaders_lit.igb','rb').read()
print('lit.igb',len(d))
k=0
for h,t,uc in shaders:
    i=d.find(uc)
    if i<0: continue
    pre=d[i-32:i]
    print('%s %s off=%d len=%d pre=%s' % ('PS' if t else 'VS', hex(h), i, len(uc), pre.hex(' ',4)))
    k+=1
    if k>8: break
