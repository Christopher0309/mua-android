"""XML binario de Raven (MUA): leer y escribir.

Formato (little-endian): u32 magic 0x11B1, u32 1, luego nodos. Nodo = u32 nombre, u32 siguiente hermano (o -1),
u32 primer hijo (o -1), u32 nº de atributos, y por atributo (u32 nombre, u32 valor). Todo son posiciones dentro del
archivo; las cadenas (terminadas en 0) van al final.
"""
import struct

MAGIC = 0x11B1
NONE = 0xFFFFFFFF


class Node:
    __slots__ = ("name", "attrs", "children")

    def __init__(self, name, attrs=None, children=None):
        self.name = name
        self.attrs = attrs if attrs is not None else []
        self.children = children if children is not None else []

    def __eq__(self, other):
        return (self.name, self.attrs, self.children) == (other.name, other.attrs, other.children)

    def walk(self):
        yield self
        for c in self.children:
            yield from c.walk()


def _cadena(data, off, enc):
    fin = data.index(b"\0", off)
    return data[off:fin].decode(enc)


def parse(data, enc="latin-1"):
    magic, ver = struct.unpack_from("<II", data, 0)
    if magic != MAGIC:
        raise ValueError("no es XMLB")

    def nodo(off):
        name, nxt, child, count = struct.unpack_from("<IIII", data, off)
        attrs = []
        for i in range(count):
            k, v = struct.unpack_from("<II", data, off + 16 + 8 * i)
            attrs.append([_cadena(data, k, enc), _cadena(data, v, enc)])
        n = Node(_cadena(data, name, enc), attrs)
        c = child
        while c != NONE:
            hijo, c = nodo(c)
            n.children.append(hijo)
        return n, nxt

    raiz, _ = nodo(8)
    return raiz


def serialize(root, enc="latin-1"):
    orden = list(root.walk())
    pos = {}
    off = 8
    for n in orden:
        pos[id(n)] = off
        off += 16 + 8 * len(n.attrs)
    tabla = {}
    cadenas = bytearray()
    base = off

    def s(texto):
        if texto not in tabla:
            tabla[texto] = base + len(cadenas)
            cadenas.extend(texto.encode(enc) + b"\0")
        return tabla[texto]

    # Las cadenas en el mismo orden en que aparecen (como el original).
    for n in orden:
        s(n.name)
        for k, v in n.attrs:
            s(k)
            s(v)
    out = bytearray(struct.pack("<II", MAGIC, 1))

    def emitir(n, siguiente):
        primero = pos[id(n.children[0])] if n.children else NONE
        out.extend(struct.pack("<IIII", tabla[n.name], siguiente, primero, len(n.attrs)))
        for k, v in n.attrs:
            out.extend(struct.pack("<II", tabla[k], tabla[v]))

    def recorrer(n, siguiente):
        emitir(n, siguiente)
        for i, c in enumerate(n.children):
            sig = pos[id(n.children[i + 1])] if i + 1 < len(n.children) else NONE
            recorrer(c, sig)

    recorrer(root, NONE)
    assert len(out) == base
    return bytes(out + cadenas)


if __name__ == "__main__":
    import sys
    for p in sys.argv[1:]:
        d = open(p, "rb").read()
        r = parse(d)
        d2 = serialize(r)
        ok = parse(d2) == r
        print(("ok " if ok else "MAL"), len(d), len(d2), p)
