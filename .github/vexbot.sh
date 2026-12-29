#!/bin/bash
# Chạy sau smoke.sh: cài VexBot bản mới nhất từ Modrinth rồi gõ thử các lệnh menu gửi đi.
set -eu
cd server
UA="KzdtnBOTpl-ci (github.com/khachviplocan769-commits/KzdtnBOTpl)"
URL=$(curl -fsSL -A "$UA" -G https://api.modrinth.com/v2/project/vexbot/version \
  --data-urlencode "game_versions=[\"${PAPER_VERSION}\"]" --data-urlencode 'loaders=["paper"]' | jq -r '.[0].files[0].url')
curl -fsSL -A "$UA" -o plugins/VexBot.jar "$URL"
echo "VexBot: $URL"
rm -f in log.txt
mkfifo in
java -Xmx2G -jar paper.jar --nogui < in > log.txt 2>&1 &
PID=$!
exec 3> in
for i in $(seq 1 180); do grep -q 'Done (' log.txt && break; kill -0 "$PID" 2>/dev/null || break; sleep 2; done
say() { echo "$1" >&3; sleep "${2:-2}"; }
say "forceload add -16 -16 16 16" 3
for c in spawn "mass_spawn 2" "mass_spawn 2 randomgear" "movement freeze" "movement unfreeze" \
  "difficulty preset hard" "playstyle safe all" "settings autotarget off" "settings targetplayers on" \
  "settings targetbots off" "settings targetmobs off" "settings revengemode on" "settings retreat off" \
  "settings usepotions on" "settings equiparmor on" "settings carting on" "settings wander off" \
  "settings ignorecreative on" "settings bunnyhop smart" \
  "teamcreate red" "teamcreate blue" "spawn red_1234" "teamjoin red red_1234" "teammembers red list" \
  "teamfollow red red_1234" "teamfollow red stop" "teamgoto red 0 -60 0" "teamgoto red stop" \
  "teamtargets red mode all" "teamtargets red addteam blue" "teamtargets red clearteams" \
  "teamdifficulty red preset expert" "teamplaystyle red balanced" "teamrandomgear red" \
  "teamdelete red confirm" kill \
  "teamcreate null" "null config team null" "null nullportalrod 10" "null totemofnull" \
  "null portalspawn 0 -60 0 4" "spawn Null_Commander" "teamjoin null Null_Commander" "teamrandomgear null" kill; do
  echo "say >>> vexbot $c" >&3
  say "vexbot $c" 2
done
for c in "vexbot teamcreate green" "vexbot spawn Horn_1" "vexbot spawn Horn_2"; do say "$c" 3; done
say "vexbot teamjoin green Horn_1" 2
say "vexbot teamjoin green Horn_2" 2
say "kz vextest green" 4
say "kz vexarmy Tester_Chu" 20
say "vexbot kill" 5
say "kz simtest" 115
say "kz casttest" 30
say stop 1
wait "$PID" || true
sed -n '/>>> vexbot/,$p' log.txt
ls plugins plugins/VexBot vexbot_settings.json config/vexbot_settings.json 2>/dev/null || true
! grep -E 'Unknown or incomplete command|Incorrect argument for command' <(sed -n '/>>> vexbot spawn/,$p' log.txt )
grep -E 'VexBridge|Không đọc được' log.txt
grep -q 'VexBridge OK' log.txt
grep -E 'VexArmy' log.txt
grep -q 'VexArmy OK' log.txt
grep -E 'SimPlayer|SimFight|Trận mô phỏng|\[Trận\]' log.txt
grep -q 'SimPlayer OK' log.txt
grep -q 'SimFight OK' log.txt
grep -E 'SimCast|Kingdom (OK|FAIL)' log.txt
grep -q 'SimCast OK' log.txt
grep -q 'Kingdom OK' log.txt
