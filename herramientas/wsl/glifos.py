"""Lista los glifos de una tabla de fuente: glifos.py <tabla.xmlb> [caracteres a detallar]"""
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))
import xmlb  # noqa: E402

r = xmlb.parse(open(sys.argv[1], "rb").read())
print(r.name, r.attrs)
glifos = {}
for n in r.walk():
    a = dict(n.attrs)
    if "num" in a and a.get("width", "0") != "0":
        glifos[int(a["num"])] = a
print("".join(chr(c) for c in sorted(glifos)))
for ch in (sys.argv[2] if len(sys.argv) > 2 else "aoóAOÓnN~!?¿eéEÉuú"):
    print(repr(ch), glifos.get(ord(ch)))
