#!/usr/bin/env python3
"""Walking where not all is seen: out of mud and shallow water, and over ground nobody has looked at yet.

    tests/walk.py [server directory] [port]

Forge and the mod are enough, no pack is needed. The server is commanded through the file its console reads
(console.in, see run-headless.sh). Pools are put up in the air over the spawn and trips are walked over the land about:
do not run it on a world that matters, and take a fresh one for the trips (what an earlier run saw is remembered).
"""
import json, math, sys, threading, time, urllib.request

server = sys.argv[1] if len(sys.argv) > 1 else "C:/GTNH/test-server"
port = int(sys.argv[2]) if len(sys.argv) > 2 else 25620
failed, lock = [], threading.Lock()


def ask(order, **q):
    req = urllib.request.Request("http://127.0.0.1:%d/%s" % (port, order), json.dumps(q).encode())
    try:
        return json.load(urllib.request.urlopen(req, timeout=120))
    except urllib.error.HTTPError as e:
        return json.load(e)


def console(*lines):
    with lock, open(server + "/console.in", "a", newline="\n") as f:
        f.write("".join(l + "\n" for l in lines))


def check(what, ok, got=""):
    with lock:
        print(("ok    " if ok else "FAIL  ") + what + ("" if ok else "   got: " + json.dumps(got)[:400]), flush=True)
        if not ok:
            failed.append(what)


def pools():
    """Out of a pool by its bank. What is under the bed has been seen by nobody: that is what held bodies fast."""
    name = "Wader"
    ask("spawn", name=name)
    console("gamemode 1 " + name)
    time.sleep(1)
    x0, _, z0 = (int(v) for v in ask("state", name=name)["pos"])
    # (Soul sand is lower than a block, as mud is: feet are in its own cell, not in the one above.)
    kinds, y, z = (("soul_sand", 1), ("stone", 2), ("soul_sand", 2)), 200, z0
    # (All put up before the first is gone to: from there the places of the others are in sight.)
    lines = []
    for n, (bed, deep) in enumerate(kinds):
        x = x0 + 12 * n
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                pool = abs(dx) < 2 and abs(dz) < 2
                for dy in range(-2, deep + 1):
                    b = "stone" if not pool or dy < 0 else bed if dy == 0 else "water"
                    lines.append("setblock %d %d %d minecraft:%s" % (x + dx, y + dy, z + dz, b))
    console(*lines)
    time.sleep(3)
    for n, (bed, deep) in enumerate(kinds):
        x = x0 + 12 * n
        console("tp %s %.1f %d %.1f" % (name, x + 0.5, y + 1, z + 0.5), "gamemode 0 " + name)
        time.sleep(3)
        under = ask("region", box=[x, y - 1, z, x, y - 1, z])["kinds"]
        r = ask("goto", name=name, to=[x + 3, y + deep + 1, z], walk=True, wait=20)
        check("out of a pool %d deep over %s" % (deep, bed), r.get("arrived") is True and under == ["unseen"], [under, r])
        ask("stop", name=name)
        console("gamemode 1 " + name)
    ask("despawn", name=name)


def trips(name, ways):
    """Told, not judged: how long a trip takes and how far round it goes is the land's doing too."""
    ask("spawn", name=name)
    for (x, z), (dx, dz) in ways:
        console("gamemode 1 " + name, "spreadplayers %d %d 0 1 false %s" % (x, z, name))
        time.sleep(5)
        console("gamemode 0 " + name)
        time.sleep(1)
        s = ask("state", name=name)
        p = q = s["pos"]
        if s["inWater"]:  # (From a lake's bed the way is made up of what is seen down there: another matter.)
            with lock:
                print("trip  from %d %d: left out, it begins in water" % (x, z), flush=True)
            continue
        begun, far, r = time.time(), 0, {}
        ask("goto", name=name, to=[p[0] + dx, p[2] + dz], walk=True, wait=0)
        while time.time() - begun < 60:
            r = ask("wait", name=name, wait=0.5)
            n = ask("state", name=name)["pos"]
            far, q = far + math.dist(n, q), n
            if "running" not in r:
                break
        ask("stop", name=name)
        with lock:
            print("trip  from %d %d by %d %d (%.0f blocks): %s after %.0f s and %.0f blocks, %.0f short" % (
                x, z, dx, dz, math.hypot(dx, dz), "there" if r.get("arrived") else "not there", time.time() - begun, far,
                math.hypot(p[0] + dx - q[0], p[2] + dz - q[2])), flush=True)
    ask("despawn", name=name)


console("time set 1000", "gamerule doDaylightCycle false")
work = [threading.Thread(target=pools)] + [threading.Thread(target=trips, args=a) for a in (
    ("Ann", [((900, 900), (45, 0)), ((1500, -300), (-40, 25))]), ("Ben", [((-900, 700), (0, 45)), ((-400, -1200), (30, -40)), ((-300, -1700), (30, -40))]),
    ("Cat", [((-1600, -600), (-45, 0)), ((-1700, 1200), (35, 35))]), ("Dan", [((300, 1900), (0, -45)), ((2300, 1000), (-30, -40)), ((2600, 600), (-30, -40))]))]
[t.start() for t in work]
[t.join() for t in work]
print("%d failed" % len(failed) if failed else "all passed")
sys.exit(bool(failed))
