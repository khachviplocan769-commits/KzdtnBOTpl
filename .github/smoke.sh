#!/bin/bash
set -eu

PAPER_VERSION="${PAPER_VERSION:-1.21.11}"
mkdir -p server/plugins
cp build/libs/KzdtnBOTpl.jar server/plugins/
cd server

URL=$(curl -fsSL -A "KzdtnBOTpl-ci (github.com/khachviplocan769-commits/KzdtnBOTpl)" \
  "https://fill.papermc.io/v3/projects/paper/versions/${PAPER_VERSION}/builds/latest" | jq -r '.downloads."server:default".url')
test -n "$URL" && test "$URL" != "null"
curl -fsSL -o paper.jar "$URL"

echo eula=true > eula.txt
printf 'online-mode=false\nlevel-type=minecraft\\:flat\nspawn-protection=0\ngenerate-structures=false\n' > server.properties
mkfifo in
java -Xmx2G -jar paper.jar --nogui < in > log.txt 2>&1 &
PID=$!
exec 3> in

for i in $(seq 1 180); do
  grep -q 'Done (' log.txt && break
  if ! kill -0 "$PID" 2>/dev/null; then
    cat log.txt
    exit 1
  fi
  sleep 2
done

if ! grep -q 'Done (' log.txt; then
  cat log.txt
  echo "Paper ${PAPER_VERSION} did not finish starting in time."
  kill "$PID" 2>/dev/null || true
  exit 1
fi

say() { echo "$1" >&3; sleep "$2"; }
say "difficulty normal" 1
say "forceload add -16 -16 16 16" 3
say "kz mass_spawn 2" 2
say "kz mass_spawn 2 randomgear" 2
say "kz list" 8
say "kz list" 20
say "kz list" 2
say "panel selftest" 3
say "kz kill all" 3
say "kz selftest" 10
say "kz team create thunghiem gold" 2
say "kz reloadkits" 2
say "kz extratest" 12
say "kz kill all" 3
say "orbital set double on" 1
say "orbital set power 8" 1
say "forceload add -64 -64 64 64" 5
say "orbital selftest" 75
say "stop" 1
wait "$PID" || true

cat log.txt
! grep -E 'Exception|Error occurred|Could not pass event|UnsupportedClassVersionError|NoSuchMethodError|NoClassDefFoundError' log.txt
grep -q 'Bot đang hoạt động:' log.txt
grep -q 'Menu selftest OK' log.txt
grep -q 'Structure selftest OK' log.txt
grep -q 'Bot selftest OK' log.txt
grep -q 'Orbital selftest OK' log.txt
grep -q 'Extra selftest OK' log.txt
