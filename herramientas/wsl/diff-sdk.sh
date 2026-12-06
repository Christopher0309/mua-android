#!/usr/bin/env bash
# Compara la base Android de ReXGlue con upstream v0.10.0 (sin thirdparty).
set -uo pipefail
cd /root/mua
A=rexglue-upstream-0.10.0
B=rexglue-sdk-android
diff -rq --exclude=thirdparty --exclude=.git --exclude=docs --exclude=tests --exclude=.github "$A" "$B" > sdk-diff.txt
echo "Solo en Android:"; grep -c "^Only in $B" sdk-diff.txt
echo "Solo en upstream:"; grep -c "^Only in $A" sdk-diff.txt
echo "Modificados:"; grep -c '^Files' sdk-diff.txt
grep '^Files' sdk-diff.txt | awk '{print $2}' | sed "s|^$A/||" > changed.txt
echo "== Líneas cambiadas por archivo"
while read -r f; do echo "$(diff "$A/$f" "$B/$f" | grep -c '^[<>]') $f"; done < changed.txt | sort -rn > changed-lines.txt
awk '{s+=$1} END {print "total", s}' changed-lines.txt
head -60 changed-lines.txt
echo "== Solo en Android"
grep "^Only in $B" sdk-diff.txt | head -40
echo "== Solo en upstream"
grep "^Only in $A" sdk-diff.txt | head -20
