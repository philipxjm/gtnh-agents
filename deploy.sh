#!/bin/bash
# Build the mod and put it on the test server (~/fun/gtnh-testserver29), restarting it. Never another server.
set -e
cd "$(dirname "$0")"
SERVER=~/fun/gtnh-testserver29
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew --no-daemon -q build -x test -x spotlessCheck 2>&1 | grep -v "^$\|^Note:\|Jabel\|AccessMap" || true
JAR=$(ls -t build/libs/gtnhagents-*.jar | grep -v -- "-dev.jar\|-sources.jar" | head -1)
[ -n "$JAR" ] || { echo "no jar built"; exit 1; }
rm -f $SERVER/mods/gtnhagents-*.jar
cp "$JAR" $SERVER/mods/
(cd $SERVER && ./stop.sh >/dev/null 2>&1 || true; sleep 3; ./start.sh >/dev/null)
timeout 580 bash -c "until grep -q 'control API on' <(tail -n 3 $SERVER/logs/gtnhagents.log 2>/dev/null) && grep -q 'Done (' $SERVER/logs/console.log 2>/dev/null && curl -s -m 2 localhost:25620/agents >/dev/null; do sleep 3; done"
echo "deployed $(basename "$JAR"); $(curl -s -m 5 localhost:25620/agents | cut -c1-80)"
