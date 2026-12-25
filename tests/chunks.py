#!/usr/bin/env python3
"""What is put into chests stays there while agents come to their chunks and leave them.

    tests/chunks.py [server directory] [port] [rounds]

Eight agents, each with a chest of its own far from the spawn and from the others. Each round every agent is set down
by its chest, with an order running that asks after blocks there from the first tick, puts two planks in, and is carried
off again, so that the chunk is let go of. What a chest holds is told each time it is opened, and must be what was put
in till then. Orders are cut short in between: stopped, or failed. Use a view-distance of 3, and a world that does not
matter.
"""
import json, re, sys, threading, time, urllib.error, urllib.request

server = sys.argv[1] if len(sys.argv) > 1 else "C:/GTNH/test-server"
port = int(sys.argv[2]) if len(sys.argv) > 2 else 25620
ROUNDS = int(sys.argv[3]) if len(sys.argv) > 3 else 5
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
        print(("ok    " if ok else "FAIL  ") + what + ("" if ok else "   got: " + json.dumps(got)[:300]), flush=True)
        if not ok:
            failed.append(what)


def one(i):
    name, x, y, z = "Chunk%d" % i, 400 + 150 * (i % 4), 200, 400 + 150 * (i // 4)
    ask("spawn", name=name)
    ask("stop", name=name)
    if not ask("state", name=name).get("alive", True):
        ask("respawn", name=name)
        time.sleep(2)
    console("gamemode 1 " + name)
    here, off = "tp %s %d %d %d" % (name, x, y + 1, z), "tp %s %d %d %d" % (name, x + 70, y + 1, z + 70)
    # (Two floors in the air, seventy blocks apart. A first visit loads the land; blocks can be set only then.)
    for cx, cz, to in ((x + 70, z + 70, off), (x, z, here)):
        for _ in range(2):
            console(to)
            time.sleep(2)
            console(*("setblock %d %d %d minecraft:stone" % (cx + dx, y, cz + dz) for dx in range(-2, 4) for dz in range(-2, 3)))
            time.sleep(1)
    chest = [x + 2, y + 1, z]
    console("setblock %d %d %d minecraft:chest" % tuple(chest), here, "clear " + name, "gamemode 0 " + name, "give %s minecraft:planks %d" % (name, 2 * ROUNDS + 2))
    time.sleep(2)
    put, bad = 0, []
    for r in range(ROUNDS):
        for _ in range(3):  # (Set down anew in the middle of it, a window may close again: once more.)
            a = ask("tend", name=name, at=chest, put=[{"what": "minecraft:planks", "count": 2}], wait=30)
            if a.get("ok"):
                put += 2
                break
            time.sleep(0.5)
        held = sum(int(v) for v in re.findall(r'"count": (\d+)', json.dumps(a.get("holds"))))
        if not a.get("ok") or held != put:
            bad.append({"round": r, "put": put, "held": held, "answer": a})
        console(off)
        time.sleep(3 + i % 3)
        # An order that ends badly (a block nobody can reach) and one cut short, at the chest, as it is come back to.
        console(here)
        ask("goto", name=name, to=[x + 40.5, y + 60, z + 0.5], ticks=5, wait=5)
        ask("gather", name=name, what="minecraft:stone", count=1, radius=8, wait=0)
        ask("stop", name=name)
        console(here)
        time.sleep(0.6)
    check("%s: %d planks put in, and there" % (name, put), not bad and put == 2 * ROUNDS, bad[:2])
    ask("despawn", name=name)


t = time.time()
crew = [threading.Thread(target=one, args=(i,)) for i in range(8)]
[c.start() for c in crew]
[c.join() for c in crew]
print("%d failed, %.0f s" % (len(failed), time.time() - t))
sys.exit(bool(failed))
