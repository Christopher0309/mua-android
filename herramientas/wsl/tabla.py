"""Tabla de traducción para el port: une las traducciones (inglés -> español) en el formato que lee el juego.

    tabla.py <salida.tsv> <traducciones.tsv>...

Cada archivo de traducciones tiene líneas "inglés<TAB>español" (UTF-8, \\n y \\t como escapes). La salida usa el hash
FNV-1a 64 del texto inglés (en Latin-1, como en los archivos del juego), así la tabla no lleva el texto original.
"""
import sys


def fnv1a64(data: bytes) -> int:
    h = 0xcbf29ce484222325
    for b in data:
        h ^= b
        h = (h * 0x100000001b3) & 0xFFFFFFFFFFFFFFFF
    return h


def desescapar(s):
    return s.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\")


def escapar(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")


def main():
    salida = sys.argv[1]
    filas = {}
    for p in sys.argv[2:]:
        for n, linea in enumerate(open(p, encoding="utf-8"), 1):
            linea = linea.rstrip("\n").rstrip("\r")
            if not linea or linea.startswith("#"):
                continue
            if "\t" not in linea:
                print(f"{p}:{n}: falta el tabulador", file=sys.stderr)
                continue
            en, es = linea.split("\t", 1)
            filas[fnv1a64(desescapar(en).encode("latin-1"))] = es
    with open(salida, "w", encoding="utf-8", newline="\n") as f:
        f.write("# MUA Android - tabla de traducción (hash FNV-1a 64 del texto inglés -> texto)\n")
        for h in sorted(filas):
            f.write(f"{h:016x}\t{filas[h]}\n")
    print(len(filas), "textos")


if __name__ == "__main__":
    main()
