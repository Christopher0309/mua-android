"""Compara cada .engb con su .itab y saca los textos traducibles (los valores que cambian entre idiomas).
    textos_diff.py <carpeta_textos> <salida.json>
Salida: {"archivo": [[ruta_nodo, clave, inglés, italiano], ...]} y un resumen por pantalla.
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import xmlb  # noqa: E402

raiz, salida = sys.argv[1:3]
resultado = {}
iguales_estructura = 0
distinta = []
total_chars = 0
unicos = set()
for carpeta, _, archivos in os.walk(raiz):
    for a in sorted(archivos):
        if not a.endswith(".engb"):
            continue
        en_p = os.path.join(carpeta, a)
        it_p = en_p[:-5] + ".itab"
        en = xmlb.parse(open(en_p, "rb").read())
        it = xmlb.parse(open(it_p, "rb").read())
        rel = os.path.relpath(en_p, raiz)[:-5]
        nodos_en = list(en.walk())
        nodos_it = list(it.walk())
        if len(nodos_en) != len(nodos_it) or any(
                x.name != y.name or [k for k, _ in x.attrs] != [k for k, _ in y.attrs]
                for x, y in zip(nodos_en, nodos_it)):
            distinta.append(rel)
            continue
        iguales_estructura += 1
        lista = []
        for i, (x, y) in enumerate(zip(nodos_en, nodos_it)):
            for (k, ve), (_, vi) in zip(x.attrs, y.attrs):
                if ve != vi:
                    lista.append([i, k, ve, vi])
                    if ve not in unicos:
                        unicos.add(ve)
                        total_chars += len(ve)
        resultado[rel] = lista
json.dump(resultado, open(salida, "w", encoding="utf-8"), ensure_ascii=False, indent=0)
print("misma estructura:", iguales_estructura, "distinta:", distinta)
print("textos:", sum(len(v) for v in resultado.values()), "únicos:", len(unicos), "caracteres:", total_chars)
claves = {}
for v in resultado.values():
    for _, k, _, _ in v:
        claves[k] = claves.get(k, 0) + 1
print("claves:", sorted(claves.items(), key=lambda x: -x[1])[:25])
