"""Genera el ícono de MUA Android (emblema original: hexágono HUD cian, rayo dorado y cuatro estrellas).

    python3 generar_logo.py <carpeta_res>

Escribe mipmap-*/ic_launcher.png en <carpeta_res> y logo-512.png junto a este script.
"""
import math
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

S = 1024  # se dibuja grande y se reduce (antialias)
CYAN = (63, 224, 255)
GOLD = (242, 193, 78)
GOLD_DARK = (176, 120, 30)


def hexagono(cx, cy, r, rot=30):
    return [(cx + r * math.cos(math.radians(rot + 60 * i)), cy + r * math.sin(math.radians(rot + 60 * i)))
            for i in range(6)]


def estrella(cx, cy, r, puntas=5):
    pts = []
    for i in range(puntas * 2):
        a = -math.pi / 2 + i * math.pi / puntas
        rr = r if i % 2 == 0 else r * 0.42
        pts.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
    return pts


def dibujar():
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    c = S / 2

    # Fondo: placa redondeada con degradado radial azul noche.
    fondo = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    fd = ImageDraw.Draw(fondo)
    for i in range(60, 0, -1):
        t = i / 60
        col = (int(6 + 20 * (1 - t)), int(16 + 40 * (1 - t)), int(26 + 52 * (1 - t)), 255)
        fd.ellipse([c - S * 0.75 * t, c - S * 0.85 * t, c + S * 0.75 * t, c + S * 0.65 * t], fill=col)
    mascara = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mascara).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.22), fill=255)
    img.paste(fondo, (0, 0), mascara)

    # Halo cian detrás del hexágono.
    halo = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(halo).polygon(hexagono(c, c, S * 0.36), outline=CYAN + (255,), width=int(S * 0.05))
    img.alpha_composite(halo.filter(ImageFilter.GaussianBlur(S * 0.03)))

    d = ImageDraw.Draw(img)
    # Hexágono principal (doble aro, como el HUD de los controles).
    d.polygon(hexagono(c, c, S * 0.36), outline=CYAN + (255,), width=int(S * 0.028))
    d.polygon(hexagono(c, c, S * 0.30), fill=(8, 20, 30, 235), outline=CYAN + (130,), width=int(S * 0.01))
    # Marcas del HUD en los vértices.
    for x, y in hexagono(c, c, S * 0.41):
        d.ellipse([x - S * 0.012, y - S * 0.012, x + S * 0.012, y + S * 0.012], fill=CYAN + (200,))

    # Rayo dorado con borde oscuro (sombra desplazada + relleno).
    def rayo(dx=0, dy=0, esc=1.0):
        base = [(0.10, -0.98), (-0.50, 0.12), (0.00, 0.12), (-0.26, 0.98), (0.55, -0.18), (0.08, -0.18),
                (0.48, -0.98)]
        r = S * 0.24 * esc
        return [(c + dx + x * r, c + dy + y * r) for x, y in base]

    d.polygon(rayo(S * 0.012, S * 0.016), fill=(0, 0, 0, 150))
    d.polygon(rayo(), fill=GOLD + (255,), outline=GOLD_DARK + (255,))
    d.polygon(rayo(esc=0.62), fill=(255, 226, 140, 255))

    # Cuatro estrellas: el equipo de cuatro héroes.
    for ang in (-150, -30, 30, 150):
        x = c + S * 0.255 * math.cos(math.radians(ang))
        y = c + S * 0.20 * math.sin(math.radians(ang))
        d.polygon(estrella(x, y, S * 0.045), fill=(235, 250, 255, 255))
    return img


def main():
    res = Path(sys.argv[1])
    logo = dibujar()
    logo.resize((512, 512), Image.LANCZOS).save(Path(__file__).with_name("logo-512.png"))
    for carpeta, tam in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        destino = res / f"mipmap-{carpeta}"
        destino.mkdir(parents=True, exist_ok=True)
        logo.resize((tam, tam), Image.LANCZOS).save(destino / "ic_launcher.png")


if __name__ == "__main__":
    main()
