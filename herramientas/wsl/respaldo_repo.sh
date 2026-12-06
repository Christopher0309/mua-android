# Copia las herramientas y los cambios a mua-recomp (rama android) dentro del proyecto antes de subirlo (publicar.sh).
set -e
P="/mnt/e/Port Aliance/proyecto"
rm -rf "$P/herramientas" && mkdir -p "$P/herramientas"
cd "/mnt/e/Port Aliance/herramientas" && tar --exclude=__pycache__ --exclude=busca.sh -cf - . | tar -xf - -C "$P/herramientas"
rm -f "$P"/parches-mua/*.patch
cd /root/mua/mua-recomp && git format-patch -q origin/main..android -o "$P/parches-mua"
echo "parches de mua-recomp: $(ls "$P/parches-mua" | wc -l)"
