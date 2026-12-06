#!/usr/bin/env bash
# Muestra los bloques en conflicto (<<<<<<< ... >>>>>>>) de los archivos dados, con números de línea.
cd /root/mua/rexglue-mua
for f in "$@"; do
  echo "################ $f"
  awk '/^<<<<<<< /{p=1} p{printf "%5d: %s\n", NR, $0} /^>>>>>>> /{p=0; print "----"}' "$f"
done
