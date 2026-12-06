"""Mide las barras del héroe del HUD (vida = arco rojo, energía = arco azul) en capturas de 2340x1080.
    python3 barras.py captura1.png [captura2.png ...]
"""
import sys
from PIL import Image

# Zona del retrato del héroe activo, abajo a la izquierda.
CAJA = (110, 730, 310, 880)

for ruta in sys.argv[1:]:
    im = Image.open(ruta).convert("RGB").crop(CAJA)
    rojo = azul = 0
    for r, g, b in im.getdata():
        if r > 180 and g < 90 and b < 90:
            rojo += 1
        elif b > 180 and r < 90 and g > 90:
            azul += 1
    print(f"{ruta}: vida(rojo)={rojo} energia(azul)={azul}")
