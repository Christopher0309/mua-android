"""Resuelve bloques de conflicto de git merge-file.
Uso: resolve.py <archivo> <modo> [<modo> ...]   un modo por bloque, en orden: mua | android | ambos
"""
import sys

path, modes = sys.argv[1], sys.argv[2:]
out, state, mua, android, i = [], None, [], [], 0
for line in open(path, encoding="utf-8").read().split("\n"):
    if line.startswith("<<<<<<< "):
        state, mua, android = "mua", [], []
    elif line.startswith("=======") and state == "mua":
        state = "android"
    elif line.startswith(">>>>>>> ") and state == "android":
        mode = modes[i] if i < len(modes) else modes[-1]
        i += 1
        out += mua if mode == "mua" else android if mode == "android" else mua + android
        state = None
    elif state == "mua":
        mua.append(line)
    elif state == "android":
        android.append(line)
    else:
        out.append(line)
open(path, "w", encoding="utf-8").write("\n".join(out))
print(f"{path}: {i} bloques resueltos")
