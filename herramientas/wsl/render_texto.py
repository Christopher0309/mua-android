"""Dibuja un texto con una fuente del juego (tabla .xmlb + atlas .rgba de language_pack_tool).
    render_texto.py <tabla.xmlb> <atlas.WxH.rgba> <salida.png> <texto> [zoom]
"""
import os
import re
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(__file__))
import xmlb  # noqa: E402

tabla, atlas_p, salida, texto = sys.argv[1:5]
zoom = int(sys.argv[5]) if len(sys.argv) > 5 else 4
w, h = map(int, re.search(r"\.(\d+)x(\d+)\.rgba$", atlas_p).groups())
atlas = Image.frombytes("RGBA", (w, h), open(atlas_p, "rb").read())
r = xmlb.parse(open(tabla, "rb").read())
glifos = {}
for n in r.children:
    a = dict(n.attrs)
    if n.name == "glyph" and a.get("width", "0") != "0":
        glifos[int(a["num"])] = a
alto = int(dict(r.attrs)["height"]) * 2
lineas = texto.split("|")
lienzo = Image.new("RGBA", (900, alto * len(lineas) + 20), (40, 50, 70, 255))
y0 = 10
for linea in lineas:
    x = 10
    for ch in linea:
        g = glifos.get(ord(ch))
        if not g:
            x += 8
            continue
        s, t, s2, t2 = (float(g[k]) for k in ("s", "t", "s2", "t2"))
        celda = atlas.crop((round(s * w), round(t * h), round(s2 * w), round(t2 * h)))
        if celda.width != int(g["width"]):
            celda = celda.resize((int(g["width"]), int(g["height"])), Image.LANCZOS)
        base = y0 + alto * 3 // 4
        lienzo.alpha_composite(celda, (x + int(g["horizoffset"]), base - int(g["baseline"])))
        x += int(g["horizadvance"])
    y0 += alto
lienzo = lienzo.resize((lienzo.width * zoom // 2, lienzo.height * zoom // 2), Image.NEAREST)
lienzo.save(salida)
