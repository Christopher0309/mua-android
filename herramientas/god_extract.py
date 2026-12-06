"""Extrae los archivos de un juego de Xbox 360 en formato Games on Demand (GOD / SVOD).

Uso:
  python god_extract.py <archivo_cabecera_GOD> <carpeta_destino> [--solo default.xex] [--listar]

La carpeta <cabecera>.data contiene Data0000..DataNNNN. Cada DataNNNN tiene bloques de
0x1000 bytes: 1 bloque de hash maestro y luego 0xCB grupos de (1 bloque de hash + 0xCC
bloques de datos). Los datos forman una imagen GDFX (el sistema de archivos del disco).
Nunca modifica los archivos de origen.
"""
import os
import struct
import sys

BLOCK = 0x1000
DATA_PER_GROUP = 0xCC
GROUPS_PER_FILE = 0xCB
DATA_PER_FILE = DATA_PER_GROUP * GROUPS_PER_FILE
MAGIC = b"MICROSOFT*XBOX*MEDIA"
SECTOR = 0x800


class Svod:
    def __init__(self, header_path):
        data_dir = header_path + ".data"
        names = sorted(n for n in os.listdir(data_dir) if n.startswith("Data"))
        self.files = [open(os.path.join(data_dir, n), "rb") for n in names]
        self.size = len(self.files) * DATA_PER_FILE * BLOCK

    def read(self, offset, length):
        out = bytearray()
        while length > 0:
            block = offset // BLOCK
            within = offset % BLOCK
            f = self.files[block // DATA_PER_FILE]
            b = block % DATA_PER_FILE
            phys_block = 1 + (b // DATA_PER_GROUP) * (DATA_PER_GROUP + 1) + 1 + b % DATA_PER_GROUP
            n = min(length, BLOCK - within)
            f.seek(phys_block * BLOCK + within)
            chunk = f.read(n)
            if len(chunk) != n:
                raise IOError("lectura corta en offset 0x%X" % offset)
            out += chunk
            offset += n
            length -= n
        return bytes(out)


def find_volume(svod):
    # El descriptor GDFX está en el sector 32 de la partición; se busca en los primeros MB.
    for off in range(0, 0x400000, SECTOR):
        if svod.read(off, len(MAGIC)) == MAGIC:
            return off
    raise RuntimeError("no se encontró el descriptor GDFX")


def walk(svod, base, sector, size, prefix, out):
    data = svod.read(base + sector * SECTOR, size)

    def node(pos):
        if pos * 4 + 14 > len(data):
            return
        left, right, s, sz, attr, nlen = struct.unpack_from("<HHIIBB", data, pos * 4)
        if left == 0xFFFF and right == 0xFFFF and nlen in (0, 0xFF):
            return
        name = data[pos * 4 + 14: pos * 4 + 14 + nlen].decode("ascii", "replace")
        if left:
            node(left)
        path = prefix + name
        if attr & 0x10:
            out.append((path + "/", s, sz, True))
            if sz:
                walk(svod, base, s, sz, path + "/", out)
        else:
            out.append((path, s, sz, False))
        if right:
            node(right)

    node(0)


def main():
    args = sys.argv[1:]
    listar = "--listar" in args
    solo = None
    if "--solo" in args:
        solo = args[args.index("--solo") + 1].lower()
    pos = [a for a in args if not a.startswith("--") and a.lower() != (solo or "")]
    header, dest = pos[0], pos[1] if len(pos) > 1 else None

    svod = Svod(header)
    magic_off = find_volume(svod)
    base = magic_off - 32 * SECTOR
    root_sector, root_size = struct.unpack_from("<II", svod.read(magic_off + 20, 8))
    print("GDFX en 0x%X (base 0x%X), raíz sector %d, %d bytes" % (magic_off, base, root_sector, root_size))

    entries = []
    walk(svod, base, root_sector, root_size, "", entries)
    total = sum(e[2] for e in entries if not e[3])
    print("%d entradas, %.2f GB" % (len(entries), total / 1e9))

    for path, s, sz, is_dir in entries:
        if listar:
            print(("%12d  " % sz) + path)
        if dest is None or is_dir:
            continue
        if solo and path.lower() != solo:
            continue
        target = os.path.join(dest, *path.split("/"))
        os.makedirs(os.path.dirname(target), exist_ok=True)
        with open(target, "wb") as w:
            off, left = base + s * SECTOR, sz
            while left:
                n = min(left, 8 * 1024 * 1024)
                w.write(svod.read(off, n))
                off += n
                left -= n
    if dest:
        print("Listo:", dest)


if __name__ == "__main__":
    main()
