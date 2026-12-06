"""Muestra el juego de fuentes de 360 y qué caracteres acentuados tiene cada fuente."""
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import xmlb  # noqa: E402

base = sys.argv[1]


def mostrar(n, nivel=0, max_hijos=12):
    print("  " * nivel + n.name, n.attrs)
    for c in n.children[:max_hijos]:
        mostrar(c, nivel + 1, max_hijos)


for f in ():
    print("==", f)
    mostrar(xmlb.parse(open(os.path.join(base, f), "rb").read()))

necesarios = "áéíóúñÑ¿¡üÁÉÍÓÚàèìòù"
for f in sorted(os.listdir(base)):
    if not f.startswith(("360_", "ng_360", "digital")):
        continue
    r = xmlb.parse(open(os.path.join(base, f), "rb").read())
    codigos = set()
    for n in r.walk():
        for k, v in n.attrs:
            if k == "num" and n.attrs and dict(n.attrs).get("width", "0") != "0":
                codigos.add(int(v))
    if not codigos:
        print(f, "sin códigos; ejemplo:", [c.attrs for c in list(r.walk())[1:3]])
        continue
    tiene = "".join(c for c in necesarios if ord(c) in codigos)
    falta = "".join(c for c in necesarios if ord(c) not in codigos)
    print(f"{f}: {len(codigos)} glifos, máx {max(codigos)} | tiene {tiene} | falta {falta}")
