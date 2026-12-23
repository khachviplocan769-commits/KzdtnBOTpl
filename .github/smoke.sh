#!/bin/bash
set -eu
mkdir -p server/plugins && cp build/libs/KzdtnBOTpl.jar server/plugins/ && cd server
URL=$(curl -fsSL -A "KzdtnBOTpl-ci (github.com/khachviplocan769-commits/KzdtnBOTpl)" \
  https://fill.papermc.io/v3/projects/paper/versions/1.21.11/builds/latest | jq -r '.downloads."server:default".url')
curl -fsSL -o paper.jar "$URL"
echo eula=true > eula.txt
printf 'online-mode=false\nlevel-type=minecraft\\:flat\nspawn-protection=0\ngenerate-structures=false\n' > server.properties
mkfifo in
java -Xmx2G -jar paper.jar --nogui < in > log.txt 2>&1 &
PID=$!
exec 3> in
for i in $(seq 1 180); do grep -q 'Done (' log.txt && break; sleep 2; done
say() { echo "$1" >&3; sleep "$2"; }
say "difficulty normal" 1
say "forceload add -16 -16 16 16" 3
say "kz mass_spawn 2" 2
say "kz mass_spawn 2 randomgear" 2
say "kz list" 8
say "kz list" 20
say "kz list" 2
say "kz kill all" 3
say "stop" 1
wait $PID || true
cat log.txt
! grep -E 'Exception|Error occurred|Could not pass event' log.txt
grep -q 'Bot đang hoạt động:' log.txt
