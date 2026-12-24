#!/bin/sh
# Runs every end-to-end suite against one server. The server must read its console from
# <server>/cmd.txt and write its output to <server>/out.log (see restart() below).
# usage: tools/e2e/run-all.sh <server-dir> <port> <java> [client-version]
set -u
D=$(cd "$1" && pwd); P=$2; J=$3; V=${4:-1.21.4}
cd "$(dirname "$0")"

stop() {
  echo stop >> "$D/cmd.txt"
  for i in $(seq 1 60); do pgrep -f "$D/paper.jar" >/dev/null || break; sleep 1; done
  pkill -f "tail -f $D/cmd.txt" 2>/dev/null; sleep 1
}
restart() {
  stop
  : > "$D/cmd.txt"; : > "$D/out.log"
  (cd "$D" && nohup sh -c "tail -f $D/cmd.txt | $J -Xmx1500M -jar $D/paper.jar nogui > $D/out.log 2>&1" >/dev/null 2>&1 &)
  for i in $(seq 1 180); do grep -q "Done (" "$D/out.log" 2>/dev/null && break; sleep 1; done
}
run() { echo "=== $*"; timeout 300 node "$@" 2>&1 | grep -E "FAIL|ALL PASSED|FAILED"; }
M=$D/plugins/KingdomOpnameUtilities

# Data is wiped while the server is stopped, so it cannot write it back.
stop
rm -rf "$D"/world/playerdata/* "$D"/world/players/data/* "$M/disguises/data"
restart; run disguises_e2e.js "$D" "$P" "$V" main
restart; run disguises_e2e.js "$D" "$P" "$V" restart
restart; run mob_e2e.js "$D" "$P" "$V" main
stop; node mob_e2e.js "$D" "$P" "$V" prepare >/dev/null
restart; run mob_e2e.js "$D" "$P" "$V" restart
stop
rm -rf "$M"/npcs/npcs.json* "$M/npcs/recordings" "$M"/npcs/scenes.yml* "$M/npcs/pending-blocks.json"
restart; run npc_e2e.js "$D" "$P" "$V" main
restart; run npc_e2e.js "$D" "$P" "$V" restart
restart; run scene_e2e.js "$D" "$P" "$V"
run items_e2e.js "$D" "$P" "$V"
restart; run kitems_e2e.js "$D" "$P" "$V" "$([ -d "$D/plugins/MythicMobs" ] && echo yes || echo no)"
