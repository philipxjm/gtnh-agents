#!/bin/bash
# Build the mod and put it on a test server, restarting it: the flat one (~/fun/gtnh-testserver29, control port 25620)
# or, with "terrain", the one with a real world (~/fun/gtnh-minetest, control port 25621). Never another server.
# (The author's own lay-out: each server directory has start.sh, stop.sh, server.pid and logs/console.log. To put the
# mod on a server of yours, see the README's "Quick start".)
set -e
cd "$(dirname "$0")"
SERVER=~/fun/gtnh-testserver29 PORT=25620
if [ "$1" = terrain ]; then
  SERVER=~/fun/gtnh-minetest PORT=25621
  [ -f $SERVER/config/gtnhagents.cfg ] || sed "s/I:port=25620/I:port=$PORT/" ~/fun/gtnh-testserver29/config/gtnhagents.cfg > $SERVER/config/gtnhagents.cfg
fi
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew --no-daemon -q build -x test 2>&1 | grep -v "^$\|^Note:\|Jabel\|AccessMap" || true
JAR=$(ls -t build/libs/gtnhagents-*.jar | grep -v -- "-dev.jar\|-sources.jar" | head -1)
[ -n "$JAR" ] || { echo "no jar built"; exit 1; }
rm -f $SERVER/mods/gtnhagents-*.jar
cp "$JAR" $SERVER/mods/
# (The old server gone before the new is started: a big world takes its time to save, and start.sh will not start
# beside a server still running.)
(cd $SERVER && OLD=$(cat server.pid 2>/dev/null || true); ./stop.sh >/dev/null 2>&1 || true
  for i in $(seq 1 120); do [ -n "$OLD" ] && kill -0 "$OLD" 2>/dev/null || break; sleep 1; done
  rm -f server.pid; ./start.sh >/dev/null)
timeout 580 bash -c "until grep -q 'control API on' <(tail -n 3 $SERVER/logs/gtnhagents.log 2>/dev/null) && grep -q 'Done (' $SERVER/logs/console.log 2>/dev/null && curl -s -m 2 localhost:$PORT/agents >/dev/null; do sleep 3; done"
echo "deployed $(basename "$JAR"); $(curl -s -m 5 localhost:$PORT/agents | cut -c1-80)"
