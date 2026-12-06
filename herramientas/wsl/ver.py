import glob, sys
carpeta, nombres = sys.argv[1], sys.argv[2:]
for p in glob.glob(carpeta + "/marvel_ultimate_alliance_recomp.*.cpp"):
    t = open(p, encoding="utf-8", errors="replace").read()
    for n in nombres:
        i = t.find("DEFINE_REX_FUNC(" + n + ")")
        if i >= 0:
            j = t.find("\n}\n", i)
            print(t[i:j+2])
