"""Extrae entradas de assetsfb.wad usando el índice de wad_list.py.
    wad_extract.py <wad> <indice.tsv> <carpeta_salida> <patrón regex>
"""
import os
import re
import sys
import zlib

wad, indice, salida, patron = sys.argv[1:5]
rx = re.compile(patron)
f = open(wad, "rb")
n = 0
for linea in open(indice):
    name, method, cs, us, data = linea.rstrip("\n").split("\t")
    if not rx.search(name) or name.endswith("/"):
        continue
    f.seek(int(data))
    raw = f.read(int(cs))
    if method == "8":
        raw = zlib.decompress(raw, -15)
    elif method != "0":
        print("método no soportado", method, name)
        continue
    destino = os.path.join(salida, name)
    os.makedirs(os.path.dirname(destino), exist_ok=True)
    open(destino, "wb").write(raw)
    n += 1
print("extraídos", n)
