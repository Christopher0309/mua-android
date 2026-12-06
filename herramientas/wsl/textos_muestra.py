"""Muestra rasgos de los textos: bytes no ASCII, marcas especiales y ejemplos por archivo."""
import json
import re
import sys
from collections import Counter

d = json.load(open(sys.argv[1], encoding="utf-8"))
no_ascii = Counter()
marcas = Counter()
for f, lista in d.items():
    for _, k, en, it in lista:
        for c in en + it:
            if ord(c) > 126 or ord(c) < 32:
                no_ascii[repr(c)] += 1
        for m in re.findall(r"%%|%[a-z0-9]+|\{[^}]*\}|\[[^\]]*\]|<[^>]*>|\\.|\^.|~.|#\w+", en):
            marcas[re.sub(r"\d", "0", m)] += 1
print("no ascii:", no_ascii.most_common(40))
print("marcas:", marcas.most_common(40))
for f in list(d)[:64]:
    lista = d[f]
    if lista:
        print(f, len(lista), "|", lista[0][1], "|", lista[0][2][:100], "|", lista[-1][2][:100])
