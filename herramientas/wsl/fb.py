"""Paquetes .fb de MUA: registros [ruta 128 bytes][nombre 64 bytes][u32 tamaño][datos].
    fb.py <archivo.fb>   lista los registros
"""
import struct
import sys

RUTA = 128
NOMBRE = 64


def registros(d):
    pos = 0
    while pos + RUTA + NOMBRE + 4 <= len(d):
        ruta = d[pos:pos + RUTA].split(b"\0")[0].decode("latin-1")
        nombre = d[pos + RUTA:pos + RUTA + NOMBRE].split(b"\0")[0].decode("latin-1")
        (tam,) = struct.unpack_from("<I", d, pos + RUTA + NOMBRE)
        datos = pos + RUTA + NOMBRE + 4
        if datos + tam > len(d):
            raise ValueError(f"registro fuera del archivo en {pos:#x}: {ruta!r} {tam}")
        yield pos, ruta, nombre, datos, tam
        pos = datos + tam
    if pos != len(d):
        raise ValueError(f"sobran {len(d) - pos} bytes en {pos:#x}")


if __name__ == "__main__":
    d = open(sys.argv[1], "rb").read()
    n = 0
    for pos, ruta, nombre, datos, tam in registros(d):
        n += 1
        if ruta.endswith(("engb", "itab")) or n < 6:
            print(hex(pos), ruta, nombre, tam)
    print("registros", n)
