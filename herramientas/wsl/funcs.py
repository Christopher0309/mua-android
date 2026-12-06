"""Resume funciones del código generado: líneas, llamadas y constantes.
    funcs.py <carpeta_generada> <sub_XXXXXXXX> ...
"""
import glob, re, sys
carpeta, nombres = sys.argv[1], sys.argv[2:]
cuerpos = {}
for p in glob.glob(carpeta + "/marvel_ultimate_alliance_recomp.*.cpp"):
    t = open(p, encoding="utf-8", errors="replace").read()
    for n in nombres:
        i = t.find("DEFINE_REX_FUNC(" + n + ")")
        if i >= 0:
            j = t.find("\n}\n", i)
            cuerpos[n] = t[i:j]
for n in nombres:
    c = cuerpos.get(n, "")
    llamadas = sorted(set(re.findall(r"(sub_8[0-9A-F]{7})\(ctx", c)) - {n})
    consts = sorted(set(re.findall(r"(?<![0-9a-fx])(-?\d{6,})", c)))[:8]
    print(n, "líneas", c.count("\n"), "llama", " ".join(llamadas[:12]), "| const", " ".join(consts))
