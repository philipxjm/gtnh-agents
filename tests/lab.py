#!/usr/bin/env python3
"""The lab against a live server with the pack (GregTech's ids are 2.9.0's).

    tests/lab.py [port] [server directory] [part ...]        port 25630 unless given; all parts unless some are named

Needs no harness mod and no client. Works on plots of its own, named t_*, and removes them. The part "links"
(nothing of the real world is reached from a plot) also puts an ender chest high over the overworld's spawn and takes it
away again, by the file the server's console reads (console.in, answers in logs/console.log); it needs the server's
directory, and is told as left out without it. "links" alone runs with no more mods than EnderStorage.
"""
import gzip
import json
import struct
import sys
import time
import urllib.request

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 25630
SERVER = sys.argv[2] if len(sys.argv) > 2 else None
GT = "gregtech:gt.blockmachines@"
SMELTER, PIPE, MACERATOR, CABLE = GT + "118", GT + "5122", GT + "301", GT + "1246"
COPPER, TIN = "gregtech:gt.metaitem.01@11035", "gregtech:gt.metaitem.01@11057"
failed = []


def ask(order, **q):
    r = urllib.request.Request("http://127.0.0.1:%d/%s" % (PORT, order), json.dumps(q).encode())
    try:
        return json.load(urllib.request.urlopen(r, timeout=300))
    except urllib.error.HTTPError as e:
        return json.load(e)


def check(what, good, told=None):
    print(("ok    " if good else "FAIL  ") + what)
    if not good:
        failed.append(what)
        print("      " + json.dumps(told)[:1500])


def do(plot, *acts):
    return ask("lab_do", plot=plot, do=list(acts))


def light(plot):
    return next((p["light"] for p in ask("lab")["plots"] if p["plot"] == plot), None)


# Steam comes by three pipes to a steam alloy smelter with 48 copper and 16 tin in it.
SMELT = [{"place": PIPE, "at": [2 + i, 0, 5], "connect": ["west", "east"] if i else ["east"]} for i in range(3)]
SMELT += [{"place": SMELTER, "at": [5, 0, 5], "facing": "north", "output": "east"},
          {"put": COPPER, "count": 48, "at": [5, 0, 5]}, {"put": TIN, "count": 16, "at": [5, 0, 5]}]
STEAM = {"fluid": "steam", "count": 100, "at": [2, 0, 5], "every": 1}
# (4 ingots a time, 400 ticks each: two times in 900.)
BRONZE = {"item": "ore:ingotBronze", "min": 8, "at": [5, 0, 5]}


def plots():
    r = ask("lab_reset", plot="t_a")
    check("a plot is made, idle", r["ok"] and r["light"] == "idle", r)
    r = ask("lab_reset", plot="t_b")
    check("a second one stands apart", r["ok"] and r["corner"] != ask("lab_reset", plot="t_a")["corner"], r)
    r = do("t_a", {"place": "minecraft:stone", "at": [0, 0, 0], "to": [9, 4, 9]}, {"place": "minecraft:chest", "at": [12, 0, 12]},
           {"put": "minecraft:cobblestone", "count": 100, "at": [12, 0, 12]}, {"place": "minecraft:torch", "at": [15, 0, 15]})
    check("blocks, a chest and what is in it, for nothing", r["ok"], r)
    b = ask("lab_see", plot="t_a")
    check("the blueprint has them", len(b["blocks"]) == 502 and b["materials"].get("minecraft:stone@0 Stone") == 500, b.get("materials"))
    r = do("t_a", {"place": "minecraft:stone", "at": [32, 0, 0]})
    check("nothing is placed off the plot", not r["ok"] and "outside" in r["failed"][0]["error"], r)
    r = ask("lab_reset", plot="t_a")
    b = ask("lab_see", plot="t_a")
    check("a reset leaves nothing", b["blocks"] == [], b)
    r = ask("lab_reset", plot="no spaces")
    check("a bad name is refused", not r["ok"], r)
    r = ask("spawn", name="LabRat", dimension=ask("lab")["dimension"])
    check("no agent is let in", not r["ok"], r)


def smelting():
    ask("lab_reset", plot="t_a")
    r = do("t_a", *SMELT)
    check("the steam alloy smelter is built and filled", r["ok"] and [d["wentIn"] for d in r["did"]] == [48, 16], r)
    s = ask("lab_see", plot="t_a", at=[3, 0, 5])
    check("a pipe holds to what it was told to", sorted(s["gregtech"]["connected"]) == ["east", "west"], s)
    s = ask("lab_see", plot="t_a", at=[5, 0, 5])
    check("the smelter faces north and gives out east", (s["gregtech"]["facing"], s["gregtech"]["output"]) == ("north", "east"), s)
    r = ask("lab_save", plot="t_a", **{"as": "t_smelter"})
    check("the build is saved", r["ok"], r)
    r = ask("lab_test", plot="t_a", ticks=900, steps=[STEAM], expect=[BRONZE], wait=0)
    check("a test begun is told as running", "running" in r and light("t_a") == "running", r)
    r2 = do("t_a", {"place": "air", "at": [5, 0, 5]})
    check("nothing is done on the plot meanwhile", not r2.get("ok"), r2)
    r = ask("lab_test", plot="t_a")
    check("fed with steam it makes bronze: green", r.get("passed") is True and light("t_a") == "passed", r)
    print("      " + json.dumps(r["expect"]) + " steam in " + str(r["steps"][0].get("wentIn")))
    s = ask("lab_see", plot="t_a", at=[5, 0, 5])
    check("nothing a machine keeps is hidden", "mMainFacing" in s.get("keeps", ""), s)
    s = ask("lab_see", plot="t_a", all=True)
    check("and the whole plot is told at once", len(s["holds"]) == 4 and any("Bronze Ingot" in str(h.get("slots")) for h in s["holds"]), s)
    r = ask("lab_test", plot="t_a", ticks=200, steps=[], expect=[BRONZE], **{"from": "t_smelter"})
    check("from the saved build with no steam: red", r.get("passed") is False and light("t_a") == "failed" and r["expect"][0]["got"] == 0, r)
    a = ask("lab_test", plot="t_a", ticks=900, steps=[STEAM], expect=[BRONZE], **{"from": "t_smelter"})
    b = ask("lab_test", plot="t_a", ticks=900, steps=[STEAM], expect=[BRONZE], **{"from": "t_smelter"})
    check("the same test run twice finds the same", a["passed"] and a["expect"] == b["expect"], [a, b])
    r = ask("lab_test", plot="t_a", ticks=600, steps=[dict(STEAM, until=50), {"place": "air", "at": [3, 0, 5], "tick": 50}],
            expect=[{"item": "ore:ingotBronze", "max": 7, "at": [5, 0, 5]}, {"block": "air", "at": [3, 0, 5]}], **{"from": "t_smelter"})
    check("steam cut and a pipe broken on purpose is no loss", r.get("passed") is True, r)


def blueprint():
    ask("lab_reset", plot="t_a", to="t_smelter")
    b = ask("lab_see", plot="t_a")
    r = ask("lab_reset", plot="t_b")
    r = do("t_b", *b["blocks"])
    c = ask("lab_see", plot="t_b")
    check("a blueprint built on another plot gives the same blueprint", r["ok"] and b["blocks"] == c["blocks"], [r, b["blocks"], c["blocks"]])


def power():
    ask("lab_reset", plot="t_b")
    r = do("t_b", {"place": CABLE, "at": [4, 0, 5], "connect": ["east"]}, {"place": MACERATOR, "at": [5, 0, 5], "facing": "north"},
           {"put": "minecraft:cobblestone", "count": 4, "at": [5, 0, 5]})
    check("a basic macerator on a tin cable", r["ok"] and r["did"][0]["wentIn"] == 4, r)
    ask("lab_save", plot="t_b", **{"as": "t_macerator"})
    r = ask("lab_test", plot="t_b", ticks=600, steps=[{"eu": 32, "at": [5, 0, 5], "every": 1}],
            expect=[{"item": "minecraft:cobblestone", "max": 3, "at": [5, 0, 5]}, {"field": "getStoredEU", "at": [5, 0, 5]}])
    check("fed 32 EU a tick it works", r.get("passed") is True, r)
    # The same by a bare cable, with no generator on it; and past a cable that is taken away meanwhile nothing comes.
    # (A new macerator each time: one that is full takes nothing by any cable.)
    end, hungry = [2, 0, 5], [{"place": "air", "at": [5, 0, 5]}, {"place": MACERATOR, "at": [5, 0, 5], "facing": "north"}, {"put": "minecraft:cobblestone", "count": 4, "at": [5, 0, 5]}]
    do("t_b", *hungry, {"place": CABLE, "at": [3, 0, 5], "connect": ["east", "west"]}, {"place": CABLE, "at": [2, 0, 5], "connect": ["east"]}, {"place": CABLE, "at": [4, 0, 5], "connect": ["east", "west"]})
    r = ask("lab_test", plot="t_b", ticks=600, steps=[{"eu": 32, "at": end, "every": 1}], expect=[{"item": "minecraft:cobblestone", "max": 2, "at": [5, 0, 5]}])
    check("fed at the far end of a cable it works too", r.get("passed") is True and r["steps"][0]["wentIn"] > 30, r)
    do("t_b", *hungry)
    r = ask("lab_test", plot="t_b", ticks=100, steps=[{"eu": 32, "at": end, "every": 1, "tick": 20}, {"place": "air", "at": [3, 0, 5], "tick": 10}], expect=[{"block": MACERATOR, "at": [5, 0, 5]}], loss=True)
    check("and with a cable out nothing goes in", [s["wentIn"] for s in r.get("steps", []) if "eu" in s] == [0], r)
    r = ask("lab_test", plot="t_b", ticks=100, steps=[{"eu": 512, "at": [5, 0, 5], "tick": 5}], expect=[{"block": MACERATOR, "at": [5, 0, 5]}], **{"from": "t_macerator"})
    check("fed 512 volts it blows up: red, and told", r.get("passed") is False and r.get("explosions", 0) > 0, r)
    b = ask("lab", )
    check("the other plot was not touched", len(ask("lab_see", plot="t_a")["blocks"]) == 4, b)


def multiblock():
    """A Bricked Blast Furnace: 3 by 3 and 4 high of firebricks, hollow, its front one up on the north side."""
    ask("lab_reset", plot="t_a")
    brick, front = "gregtech:gt.blockcasings4@15", [5, 1, 4]
    r = do("t_a", {"place": brick, "at": [4, 0, 4], "to": [6, 3, 6]}, {"place": "air", "at": [5, 1, 5], "to": [5, 3, 5]}, {"place": GT + "140", "at": front, "facing": "north"})
    check("a Bricked Blast Furnace is built", r["ok"], r)
    r = ask("lab_test", plot="t_a", ticks=40, steps=[], expect=[{"field": "mMachine", "at": front}])
    check("it forms", r.get("passed") is True, r)
    r = do("t_a", {"put": "minecraft:iron_ingot", "at": front})
    check("it takes nothing by a side, and that is said", not r["ok"] and "slot" in r["failed"][0]["error"], r)
    r = do("t_a", {"put": "minecraft:iron_ingot", "at": front, "slot": 0}, {"put": "minecraft:coal", "count": 8, "at": front, "slot": 1})
    check("by its slots it does", r["ok"] and [d["wentIn"] for d in r["did"]] == [1, 8], r)
    ask("lab_save", plot="t_a", **{"as": "t_bbf"})
    r = ask("lab_test", plot="t_a", ticks=60, steps=[], expect=[{"field": "mProgresstime", "at": front, "min": 5}], **{"from": "t_bbf"})
    check("a saved one forms again and burns", r.get("passed") is True, r)
    r = ask("lab_test", plot="t_a", ticks=60, steps=[{"place": "air", "at": [4, 0, 4], "tick": 5}], expect=[{"field": "mMachine", "at": front, "max": 0}], **{"from": "t_bbf"})
    check("with a brick out it does not stand", r.get("passed") is True, r)


def electric():
    """An Electric Blast Furnace with its hatches: repaired by duct tape, and an ingot of annealed copper made in it."""
    ask("lab_reset", plot="t_e")
    front, heatproof, coil = [5, 0, 4], "gregtech:gt.blockcasings@11", "gregtech:gt.blockcasings5@0"
    r = do("t_e", {"place": heatproof, "at": [4, 0, 4], "to": [6, 0, 6]}, {"place": coil, "at": [4, 1, 4], "to": [6, 2, 6]}, {"place": "air", "at": [5, 1, 5], "to": [5, 2, 5]},
           {"place": heatproof, "at": [4, 3, 4], "to": [6, 3, 6]}, {"place": GT + "91", "at": [5, 3, 5], "facing": "up"},
           *({"place": GT + n, "at": at, "facing": to} for n, at, to in (("90", [4, 0, 5], "west"), ("71", [6, 0, 5], "east"), ("81", [5, 0, 6], "south"), ("51", [6, 0, 4], "north"),
                                                                        ("41", [4, 0, 6], "west"), ("41", [6, 0, 6], "east"), ("1000", front, "north"))))
    check("an Electric Blast Furnace is built", r["ok"], r)
    feed = [{"put": "gregtech:gt.metaitem.01@2035", "at": [6, 0, 5]}, {"put": "gregtech:gt.integrated_circuit@11", "at": [6, 0, 5]}, {"fluid": "oxygen", "count": 1000, "at": [6, 0, 4]}]
    power = [{"eu": 32, "at": at, "every": 1} for at in ([4, 0, 6], [6, 0, 6]) for _ in range(2)]
    ingot = {"item": "gregtech:gt.metaitem.01@11345", "at": [5, 0, 6]}
    r = ask("lab_test", plot="t_e", ticks=300, steps=feed + power, expect=[{"field": "mMachine", "at": front}, {"field": "mMaxProgresstime", "at": front, "max": 0}])
    check("it forms, and out of repair it does not work", r.get("passed") is True, r)
    r = do("t_e", {"use": "gregtech:gt.metaitem.01@32764", "at": [4, 0, 5], "side": "west"})
    check("duct tape is taken by its maintenance hatch", r["ok"] and r["did"][0].get("answered"), r)
    # (Turned on again only once the power runs: it would use up what the hatches hold and go off for want of more.)
    mallet = {"use": "gregtech:gt.metatool.01@14", "at": front, "side": "north", "tick": 5}
    r = ask("lab_test", plot="t_e", ticks=700, steps=power + [mallet], expect=[ingot])
    check("then, turned on by a soft mallet, it makes annealed copper", r.get("passed") is True, r)


def layout():
    """GregTech's own plan of a Bricked Blast Furnace, and of an electric one with its hatches."""
    ask("lab_reset", plot="t_a")
    front = [5, 1, 4]
    r = do("t_a", {"place": GT + "140", "at": front, "facing": "north"}, {"layout": 1, "at": front})
    check("a Bricked Blast Furnace is laid out from its controller", r["ok"], r)
    r = ask("lab_test", plot="t_a", ticks=40, steps=[], expect=[{"field": "mMachine", "at": front}])
    check("and forms", r.get("passed") is True, r)
    r = do("t_a", {"place": GT + "140", "at": [20, 1, 0], "facing": "south"}, {"layout": 1, "at": [20, 1, 0]})
    check("one that would reach off the plot is refused, and told where to", not r["ok"] and "reach off the plot" in r["failed"][0]["error"], r)
    b = [x["at"] for x in ask("lab_see", plot="t_a")["blocks"] if x["at"][0] > 10]
    check("and nothing of it is set", b == [[20, 1, 0]], b)
    check("nor of what stood there lost", len(ask("lab_see", plot="t_a")["blocks"]) == 34, b)
    r = do("t_a", {"layout": 1, "at": [4, 0, 4]})
    check("what is no controller has no plan", not r["ok"] and "controller" in r["failed"][0]["error"], r)


def figures():
    def at():
        return {p["plot"]: p.get("by", []) for p in ask("lab")["plots"]}
    ask("lab_reset", plot="t_a", by="Ada")
    ask("lab_reset", plot="t_b", by="Bob")
    check("each is seen at their plot", at()["t_a"][-1:] == ["Ada"] and at()["t_b"][-1:] == ["Bob"], at())
    ask("lab_do", plot="t_b", by="Ada", do=[{"place": "minecraft:stone", "at": [1, 0, 1]}])
    check("and goes along to another", "Ada" not in at()["t_a"] and "Ada" in at()["t_b"], at())
    check("no player and no agent comes of it", ask("players")["players"] == [] and ask("agents")["agents"] == [], ask("players"))
    r = ask("lab_do", plot="t_b", by="a name much too long to show", do=[{"place": "minecraft:stone", "at": [1, 0, 1]}])
    check("a name the game cannot show is refused", not r["ok"], r)


def rain():
    ask("lab_reset", plot="t_b")
    do("t_b", {"place": "minecraft:stone", "at": [1, 0, 1]})
    r = ask("lab_test", plot="t_b", ticks=40, steps=[{"rain": True, "tick": 5}], expect=[{"block": "minecraft:stone", "at": [1, 0, 1]}])
    check("rain on demand", r.get("passed") is True and r.get("rained") is True, r)
    r = ask("lab_test", plot="t_b", ticks=40, steps=[], expect=[{"block": "minecraft:stone", "at": [1, 0, 1]}])
    check("and none after", "rained" not in r, r)


def nbt(v):
    """A value as the game writes it: (tag type, bytes). A dict, a list of dicts, a str, an int, or ("ints", ...)."""
    if isinstance(v, dict):
        out = b""
        for k, x in v.items():
            t, b = nbt(x)
            out += struct.pack(">BH", t, len(k)) + k.encode() + b
        return 10, out + b"\0"
    if isinstance(v, list):
        return 9, struct.pack(">Bi", 10, len(v)) + b"".join(nbt(x)[1] for x in v)
    if isinstance(v, tuple):
        return 11, struct.pack(">i%di" % len(v), len(v), *v)
    if isinstance(v, str):
        return 8, struct.pack(">H", len(v)) + v.encode()
    return 3, struct.pack(">i", v)


def cover(meta):
    return {"use": "gregtech:gt.metaitem.01@" + meta, "at": [12, 0, 12], "sneak": True}


def links():
    if not SERVER:
        return print("LEFT OUT: give the server's directory")
    world = next(l.split("=", 1)[1].strip() for l in open(SERVER + "/server.properties") if l.startswith("level-name="))
    log = SERVER + "/logs/console.log"

    def console(*lines):
        n = len(open(log, encoding="utf8", errors="replace").read())
        with open(SERVER + "/console.in", "a", newline="\n") as f:
            f.write("".join(l + "\n" for l in lines))
        time.sleep(2)
        return open(log, encoding="utf8", errors="replace").read()[n:]

    def stands(*blocks):
        """Whether all of these come to stand so: a hopper takes its time, longer in one run than in another."""
        for i in range(12):
            told = console(*("testforblock " + b for b in blocks))
            if told.count("Successfully found") == len(blocks):
                return True, "after %d looks" % (i + 1)
        return False, told

    console("save-all")
    level = gzip.open("%s/%s/level.dat" % (SERVER, world)).read()
    x, z = (struct.unpack(">i", level[level.index(k) + 6:][:4])[0] for k in (b"SpawnX", b"SpawnZ"))

    # (An agent stands about meanwhile: with nobody in it, the overworld's hoppers stop after a minute.)
    r = ask("spawn", name="LabRat")
    check("somebody is in the overworld", r["ok"], r)

    # At somebody's home: an ender chest, with 3 diamonds let into it by a hopper.
    # (All white, colours 0: /setblock tells a chest its colours too late for it to change over. So what an earlier run
    # may have left is let out first.)
    freq = 0
    away = ["setblock %d %d %d minecraft:air" % (x, y, z) for y in (201, 200, 199)]
    console(*away)  # (What a run cut short left standing: a hopper is not set again where there is one.)
    console("setblock %d 200 %d EnderStorage:enderChest" % (x, z), "setblock %d 199 %d minecraft:hopper" % (x, z))
    time.sleep(8)
    console("setblock %d 199 %d minecraft:air" % (x, z),
            "setblock %d 201 %d minecraft:hopper 0 replace {Items:[{Slot:0b,id:264s,Count:3b,Damage:0s}]}" % (x, z))
    good, told = stands("%d 200 %d EnderStorage:enderChest" % (x, z), "%d 201 %d minecraft:hopper 0 {Items:[]}" % (x, z))
    check("an ender chest in the overworld has taken 3 diamonds", good, told)

    ask("lab_reset", plot="t_a")
    no = "reaches out of its plot"
    do("t_a", {"place": "minecraft:stone", "at": [5, 0, 5]}, {"place": "minecraft:chest", "at": [8, 0, 5]})
    chest = {"nbt": "{freq:%d,owner:\"global\"}" % freq}
    r = do("t_a", dict(chest, place="EnderStorage:enderChest", at=[1, 0, 1]), dict(chest, use="EnderStorage:enderChest", at=[5, 0, 5]),
           dict(chest, put="EnderStorage:enderChest", at=[8, 0, 5]), {"place": "EnderStorage:enderChest@4096", "at": [2, 0, 1]},
           {"place": "minecraft:ender_chest", "at": [3, 0, 1]}, {"place": "minecraft:portal", "at": [4, 0, 1]}, {"place": "minecraft:command_block", "at": [5, 0, 1]})
    check("ender chests and tanks, portals and command blocks are refused: placed, used and put", len(r.get("failed", [])) == 7 and all(no in f["error"] for f in r["failed"]), r)
    b = ask("lab_see", plot="t_a")
    check("and nothing of them stands", len(b["blocks"]) == 2, b)
    # (Called so and linked to nothing: EnderIO's plain tanks, a ring to craft with.)
    fine = {"EnderIO:blockTank@0", "EnderIO:blockTank@1", "miscutils:itemRingQuantum@0"}
    for words in ("wireless", "ender tank", "transceiver", "teleporter", "telepad", "quantum link", "quantum ring", "spatial io", "linked input bus", "ender fluid link", "matter manipulator"):
        found = ask("items", like=words, limit=100)
        ids = sorted({i for i in json.dumps(found).split('"') if ":" in i and " " not in i and "@" in i} - fine)
        if not ids:
            print("      nothing here is called " + words)
            continue
        let = [i for i in ids if not any(no in f["error"] for f in do("t_a", {"put": i, "at": [8, 0, 5]}).get("failed", []))]
        check("refused, all %d called %s" % (len(ids), words), not let, let)

    # GregTech's covers, and machines called much like what is refused.
    if ask("items", like="supercapacitor")["items"]:
        r = do("t_a", {"place": MACERATOR, "at": [12, 0, 12], "facing": "north"}, dict(cover("32741"), side="up"), dict(cover("32630"), side="west"))
        check("a redstone transmitter does not stay on a machine", len(r.get("failed", [])) == 1 and no in r["failed"][0]["error"], r)
        b = ask("lab_see", plot="t_a")
        check("the machine does, and a conveyor on it", [n for n in b.get("notes", []) if "cover" in n] == ["a cover on the west of 12 0 12 is not written here"], b)
        r = do("t_a", {"place": GT + "13106", "at": [14, 0, 1]}, {"place": GT + "120", "at": [16, 0, 1]}, {"place": GT + "15465", "at": [18, 0, 1]})
        check("a supercapacitor, a quantum tank and a laser pipe are let in", r["ok"], r)

    # A build saved with one in it, as from before it was refused.
    hopper = {"block": "minecraft:hopper", "meta": 0}
    cells = [{"at": (4, 1, 4), "block": "EnderStorage:enderChest", "meta": 0, "tile": {"id": "Ender Chest", "x": 0, "y": 0, "z": 0, "freq": freq, "owner": "global"}},
             dict(hopper, at=(4, 0, 4), tile={"id": "Hopper", "x": 0, "y": 0, "z": 0}), dict(hopper, at=(4, 2, 4), tile={"id": "Hopper", "x": 0, "y": 0, "z": 0})]
    path = "%s/%s/gtnhagents-lab/t_links.dat" % (SERVER, world)
    with gzip.open(path, "wb") as f:
        f.write(b"\x0a\0\0" + nbt({"cells": cells})[1])
    try:
        r = ask("lab_reset", plot="t_a", to="t_links")
        check("a saved build comes back without it, and says so", len(r.get("refused", [])) == 1 and "enderChest" in r["refused"][0], r)
        b = ask("lab_see", plot="t_a")
        check("the rest of it stands", len(b["blocks"]) == 2, b)
        r = do("t_a", {"put": "minecraft:cobblestone", "count": 5, "at": [4, 1, 4]}, {"put": "minecraft:cobblestone", "count": 5, "at": [4, 2, 4]})
        check("nothing goes in where it would be", len(r.get("failed", [])) == 1 and r["did"][0]["wentIn"] == 5, r)
        r = ask("lab_test", plot="t_a", ticks=100, steps=[], expect=[{"item": "minecraft:diamond", "max": 0}, {"item": "minecraft:cobblestone", "min": 5, "max": 5}])
        check("no diamond is seen on the plot", r.get("passed") is True and "diamond" not in json.dumps(ask("lab_see", plot="t_a", all=True)), r)
    finally:
        import os
        os.remove(path)

    console("setblock %d 199 %d minecraft:hopper 0 replace" % (x, z))
    good, told = stands("%d 199 %d minecraft:hopper 0 {Items:[{Slot:0b,id:264s,Count:3b,Damage:0s}]}" % (x, z))
    if good:  # (And still so a while later: nothing comes after them.)
        time.sleep(5)
        good, told2 = stands("%d 199 %d minecraft:hopper 0 {Items:[{Slot:0b,id:264s,Count:3b,Damage:0s}]}" % (x, z))
        told += ", " + told2
    print("      out of the chest " + told.strip())
    check("the overworld's chest still had its 3 diamonds and nothing more", good, told)
    console(*away)
    ask("despawn", name="LabRat")


t = time.time()
if not ask("lab").get("ok"):
    sys.exit("no lab on port %d" % PORT)
for part in (plots, smelting, blueprint, power, multiblock, electric, layout, figures, rain, links):
    if sys.argv[3:] and part.__name__ not in sys.argv[3:]:
        continue
    print("-- " + part.__name__)
    part()
for p in ("t_a", "t_b", "t_e"):
    ask("lab_remove", plot=p)
check("the plots are given up", not [p for p in ask("lab")["plots"] if p["plot"].startswith("t_")])
print("%s in %.0f s" % ("all good" if not failed else "%d FAILED" % len(failed), time.time() - t))
sys.exit(1 if failed else 0)
