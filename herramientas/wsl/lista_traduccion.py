"""Lista de textos a traducir, por prioridad, con un número fijo para cada uno.
    lista_traduccion.py <textos_diff.json> <textos_fb_diff.json> <salida_dir>
Escribe fuente.tsv (id, prioridad, archivo, clave, inglés) y lotes/NNN.tsv (id<TAB>inglés) de unos 120 textos.
"""
import json
import os
import sys


def prioridad(archivo):
    orden = [
        ("ui/", 0), ("data/strings", 1), ("data/team_bonus", 1), ("data/shared_talents", 1),
        ("data/herostat", 2), ("data/talents", 2), ("data/powerstyles", 2), ("data/items", 3),
        ("data/missions", 3), ("maps/", 4), ("data/npcstat", 4), ("dialogs/", 5), ("subtitles/", 5),
        ("movies/", 6), ("conversations/", 7), ("data/", 8),
    ]
    for prefijo, p in orden:
        if archivo.startswith(prefijo):
            return p
    return 9


def escapar(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r")


textos = {}
for p in sys.argv[1:3]:
    for archivo, lista in json.load(open(p, encoding="utf-8")).items():
        for _, clave, en, _ in lista:
            pr = prioridad(archivo)
            if en not in textos or pr < textos[en][0]:
                textos[en] = (pr, archivo, clave)
salida = sys.argv[3]
os.makedirs(os.path.join(salida, "lotes"), exist_ok=True)
orden = sorted(textos.items(), key=lambda kv: (kv[1][0], kv[1][1], kv[0]))
with open(os.path.join(salida, "fuente.tsv"), "w", encoding="utf-8", newline="\n") as f:
    for i, (en, (pr, archivo, clave)) in enumerate(orden):
        f.write(f"{i}\t{pr}\t{archivo}\t{clave}\t{escapar(en)}\n")
lote, tam, n = [], 0, 0
for i, (en, (pr, archivo, clave)) in enumerate(orden):
    lote.append(f"{i}\t{escapar(en)}\n")
    tam += len(en)
    if len(lote) >= 160 or tam > 7000 or i == len(orden) - 1:
        with open(os.path.join(salida, "lotes", f"{n:03d}.tsv"), "w", encoding="utf-8", newline="\n") as f:
            f.writelines(lote)
        lote, tam, n = [], 0, n + 1
print("textos", len(orden), "lotes", n)
from collections import Counter
print(Counter(v[0] for v in textos.values()))
