"""Lista las entradas de assetsfb.wad (ZIP sin índice central): wad_list.py <wad> <salida.tsv>"""
import struct, sys
f = open(sys.argv[1], "rb"); out = open(sys.argv[2], "w")
pos = 0; n = 0
while True:
    f.seek(pos); h = f.read(30)
    if len(h) < 30 or h[:4] != b"PK\x03\x04":
        print("fin en", pos, h[:4]); break
    _, ver, flags, method, t, d, crc, cs, us, nl, xl = struct.unpack("<IHHHHHIIIHH", h)
    name = f.read(nl).decode("latin-1")
    data = pos + 30 + nl + xl
    if flags & 8:
        print("descriptor de datos, no soportado:", name); break
    out.write(f"{name}\t{method}\t{cs}\t{us}\t{data}\n")
    pos = data + cs; n += 1
print("entradas", n)
