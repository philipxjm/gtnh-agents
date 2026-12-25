#!/usr/bin/env python3
"""A wrench and a wire cutter in an agent's hand ('use' with "toward"): the side asked for is the side joined, parted or
turned, whichever face the click lands on; what is out of sight stays out of reach.

    tests/toward.py [server directory] [port]

Needs GregTech. A stone platform is put up in the air by the world's spawn, and taken away after. The server is commanded through the file its console reads (console.in, see run-headless.sh).
Do not run it on a world that matters.
"""
import json, sys, time, urllib.error, urllib.request

server = sys.argv[1] if len(sys.argv) > 1 else "C:/GTNH/lab-server"
port = int(sys.argv[2]) if len(sys.argv) > 2 else 25630
NAME, failed = "Plumber", []
SIDES = ["down", "up", "north", "south", "west", "east"]
GT = "gregtech:gt.blockmachines@"
PIPE, CABLE, MACHINE = GT + "5122", GT + "1246", GT + "301"
WRENCH, CUTTER = "gregtech:gt.metatool.01@16", "gregtech:gt.metatool.01@26"


def ask(order, **q):
    r = urllib.request.Request("http://127.0.0.1:%d/%s" % (port, order), json.dumps(q).encode())
    try:
        return json.load(urllib.request.urlopen(r, timeout=90))
    except urllib.error.HTTPError as e:
        return json.load(e)


def me(order, **q):
    return ask(order, name=NAME, **q)


def console(*lines, wait=1.5):
    with open(server + "/console.in", "a", newline="\n") as f:
        f.write("".join(l + "\n" for l in lines))
    time.sleep(wait)


def check(what, ok, got=""):
    print(("ok    " if ok else "FAIL  ") + what + ("" if ok else "   got: " + json.dumps(got)[:700]), flush=True)
    if not ok:
        failed.append(what)


def keeps(at):
    return me("block", at=at, machine=True).get("keeps") or {}


def joints(at):
    """The sides a pipe or cable is joined at, as the thing itself keeps them; None if it cannot be read."""
    m = keeps(at).get("mConnections")
    return None if m is None else [SIDES[i] for i in range(6) if int(m) >> i & 1]


me("spawn")
time.sleep(3)
if not me("state")["alive"]:
    me("respawn")
    time.sleep(3)
X, _, Z = (int(v // 1) for v in me("state")["pos"])
Y = 200
BOX = [(x, z) for x in range(-5, 15) for z in range(-5, 12)]


def fill(y0, y1, block):
    return ["setblock %d %d %d %s" % (X + x, y, Z + z, block) for y in range(y0, y1 + 1) for x, z in BOX]


def put(what, at):
    """Set by the agent on a post, and the post taken away: so it stands free, a block above the floor."""
    if at[1] > Y + 1:
        console("setblock %d %d %d minecraft:stone" % (at[0], at[1] - 1, at[2]), wait=.5)
    me("goto", to=[at[0] - 1.5, Y + 1, at[2] + .5], wait=30)
    r = me("place", what=what, at=at, wait=30)
    if not r.get("ok"):
        raise SystemExit("placing %s: %s" % (what, r))
    if at[1] > Y + 1:
        console("setblock %d %d %d minecraft:air" % (at[0], at[1] - 1, at[2]), wait=.5)


ask("time", rate=1)
try:
    stats = '{GT.ToolStats:{PrimaryMaterial:"Steel",SecondaryMaterial:"Wood",MaxDamage:51200L,Damage:0L}}'
    console(*fill(Y, Y, "minecraft:stone"), *fill(Y + 1, Y + 4, "minecraft:air"), "tp %s %d %d %d" % (NAME, X, Y + 1, Z), "clear " + NAME,
            *("give %s gregtech:gt.blockmachines %d %s" % (NAME, n, m) for n, m in ((8, PIPE.split("@")[1]), (2, CABLE.split("@")[1]), (1, MACHINE.split("@")[1]))),
            *("give %s gregtech:gt.metatool.01 1 %d %s" % (NAME, m, stats) for m in (16, 26)), wait=4)
    print("carries", [i["label"] for i in me("state")["inventory"]], "at", me("state")["pos"])

    # Six sides each of a pipe and a cable that stand free at the height of the agent's chest: joined, then parted.
    for what, tool, at in (("pipe", WRENCH, [X + 3, Y + 2, Z]), ("cable", CUTTER, [X + 3, Y + 2, Z + 5])):
        put(PIPE if what == "pipe" else CABLE, at)
        for s, n in enumerate(SIDES):  # (what it was set against it may have joined)
            if n in (joints(at) or []):
                me("use", at=at, toward=s, wait=60, **{"with": tool})
        check("a %s stands alone, joined to nothing" % what, joints(at) == [], keeps(at))
        for how in ("joined", "parted"):
            for s in range(6):
                was = joints(at) or []
                r = me("use", at=at, toward=s, wait=60, **{"with": tool})
                now = joints(at) or []
                want = sorted(was + [SIDES[s]]) if how == "joined" else sorted(x for x in was if x != SIDES[s])
                check("a %s is %s %s (clicked on side %s)" % (what, how, SIDES[s], r.get("side")), r["ok"] and r.get("toward") == s and sorted(now) == want, [was, now, r])

    # One face only: the whole grid of it.
    at = [X + 3, Y + 2, Z]
    for s in range(6):
        r = me("use", at=at, side=4, toward=s, wait=60, **{"with": WRENCH})
        check("by the west face alone: %s" % SIDES[s], r["ok"] and r.get("side") == 4 and SIDES[s] in (joints(at) or []), [joints(at), r])

    # A machine is turned by the same grid.
    at = [X + 9, Y + 1, Z]
    put(MACHINE, at)
    for s in (5, 3, 4):
        r = me("use", at=at, toward=s, wait=60, **{"with": WRENCH})
        g = {k: v for k, v in keeps(at).items() if "Facing" in k}
        check("a wrench turns a machine %s (%s)" % (SIDES[s], g), r["ok"] and s in g.values(), [g, r])

    # The instant click, no walking: what the agent stands before it can click, a face turned away it cannot.
    at = [X + 3, Y + 2, Z]
    me("goto", to=[X + 1.5, Y + 1, Z + .5], wait=30)
    me("equip", what=WRENCH, wait=10)
    was = joints(at)
    r = me("use", at=at, side=5, toward=5)
    check("the far face is not clicked from here", not r["ok"] and "in sight" in r.get("error", "") and joints(at) == was, r)
    r = me("use", at=at, toward=5)
    check("but the far side is reached by a corner of a near face", r["ok"] and r.get("side") != 5 and joints(at) != was, [was, joints(at), r])

    # Walled in but for the west: a face that nobody can come to is not touched, through a neighbour pipe neither.
    at, by = [X + 9, Y + 2, Z + 6], [X + 10, Y + 2, Z + 6]
    put(PIPE, by)
    put(PIPE, at)
    console(*("setblock %d %d %d minecraft:stone" % (X + 9 + x, Y + 2 + y, Z + 6 + z) for x in (0, 1) for y, z in ((1, 0), (-1, 0), (0, -1), (0, 1))), "setblock %d %d %d minecraft:stone" % (X + 11, Y + 2, Z + 6))
    me("goto", to=[X + 7.5, Y + 1, Z + 6.5], wait=30)
    was = joints(at)
    r = me("use", at=at, side=5, toward=5, wait=90, **{"with": WRENCH})
    check("a face behind another pipe is refused, and nothing broken on the way", not r["ok"] and joints(at) == was, r)
    r = me("use", at=at, toward=5, wait=60, **{"with": WRENCH})
    check("the open face does for the side behind", r["ok"] and r.get("side") == 4 and ("east" in (joints(at) or [])) != ("east" in was), [was, joints(at), r])

    # A thing's own shape: beside it there is nothing to click, with a wrench or without. And a pipe is thin to a bare hand.
    slab, pipe = [X + 3, Y + 1, Z - 3], [X + 3, Y + 2, Z]
    console("setblock %d %d %d minecraft:stone_slab" % tuple(slab), wait=2)
    for tool in (WRENCH, "hand"):
        r = me("use", at=slab, side=4, toward=1, wait=30, **{"with": tool})
        check("the upper edge of a slab's side is not there to click (%s)" % tool.split(":")[-1], not r["ok"], r)
        r = me("use", at=slab, side=4, toward=0, wait=30, **{"with": tool})
        check("its lower edge is", r["ok"] and r.get("side") == 4, r)
    was = joints(pipe)
    for s in was or []:
        me("use", at=pipe, toward=SIDES.index(s), wait=60, **{"with": WRENCH})
    r = me("use", at=pipe, toward=2, wait=30, **{"with": "hand"})
    check("with an empty hand a pipe is as thin as it looks", not r["ok"], r)
    r = me("use", at=pipe, toward=2, wait=30, **{"with": WRENCH})
    check("with a wrench it is a whole cube", r["ok"] and joints(pipe) == ["north"], [joints(pipe), r])

    # Before a thing that stops no one, a body in the line is in the way, an agent's too; without it the click lands.
    web, other = [X + 9, Y + 1, Z - 3], "Bystander"
    console("setblock %d %d %d minecraft:web" % tuple(web))
    me("goto", to=[X + 6.5, Y + 1, Z - 2.5], wait=30)
    ask("spawn", name=other, at=[X + 7.7, Y + 1, Z - 2.5])
    time.sleep(3)
    r = me("use", at=web, side=4, toward=4)
    check("whoever stands before a cobweb is not clicked past", not r["ok"] and other in r.get("error", ""), [r, ask("state", name=other).get("pos")])
    ask("despawn", name=other)
    time.sleep(1)
    r = me("use", at=web, side=4, toward=4)
    check("and with nobody there it is clicked", r["ok"], r)

    for q in ({"toward": 6}, {"toward": -1}):
        r = me("use", at=at, **q)
        check("toward %s is refused" % q["toward"], not r["ok"] and "0 to 5" in r.get("error", ""), r)
    r = me("use", toward=1)
    check("toward with no block is refused", not r["ok"] and "'at'" in r.get("error", ""), r)
finally:
    console("tp %s %d 90 %d" % (NAME, X, Z), "clear " + NAME)
    me("despawn")
    ask("despawn", name="Bystander")
    console(*fill(Y, Y + 4, "minecraft:air"))

print("\n%s" % ("%d FAILED" % len(failed) if failed else "all good"))
sys.exit(1 if failed else 0)
