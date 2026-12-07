import re, glob, struct
tot=0
for f in sorted(glob.glob('/root/mua/shaders_*.igb')):
    d=open(f,'rb').read()
    ms=[m.start() for m in re.finditer(rb'\x10\x2a\x11[\x00\x01]', d)]
    tot+=len(ms)
    print(f.split('shaders_')[1], len(d), 'contenedores', len(ms))
print('total', tot)
d=open('/root/mua/shaders_lit.igb','rb').read()
m=[m.start() for m in re.finditer(rb'\x10\x2a\x11[\x00\x01]', d)][:2]
for o in m: print(o, d[o:o+48].hex(' ',4))
