"""Saca los .engb/.itab incrustados en todos los paquetes .fb del wad.
    fb_textos.py <wad> <indice.tsv> <carpeta_salida>
Guarda cada texto una vez (el primero) y anota en paquetes.tsv en qué paquetes aparece cada uno.
"""
import os
import sys
import zlib

sys.path.insert(0, os.path.dirname(__file__))
import fb  # noqa: E402

wad, indice, salida = sys.argv[1:4]
os.makedirs(salida, exist_ok=True)
f = open(wad, "rb")
vistos = {}
distintos = 0
log = open(os.path.join(salida, "paquetes.tsv"), "w")
entradas = [l.rstrip("\n").split("\t") for l in open(indice)]
entradas = [e for e in entradas if e[0].endswith(".fb")]
for i, (name, method, cs, us, data) in enumerate(entradas):
    f.seek(int(data))
    raw = f.read(int(cs))
    if method == "8":
        raw = zlib.decompress(raw, -15)
    try:
        regs = list(fb.registros(raw))
    except ValueError as e:
        print("formato raro:", name, e)
        continue
    for pos, ruta, nombre, d0, tam in regs:
        if not ruta.endswith((".engb", ".itab")):
            continue
        contenido = raw[d0:d0 + tam]
        log.write(f"{name}\t{ruta}\t{nombre}\n")
        if ruta in vistos:
            if vistos[ruta] != hash(contenido):
                distintos += 1
            continue
        vistos[ruta] = hash(contenido)
        destino = os.path.join(salida, ruta)
        os.makedirs(os.path.dirname(destino), exist_ok=True)
        open(destino, "wb").write(contenido)
    if i % 50 == 0:
        print(i, "/", len(entradas), name, len(vistos), flush=True)
print("textos únicos:", len(vistos), "con versiones distintas:", distintos)
