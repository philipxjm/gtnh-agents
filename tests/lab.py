#!/usr/bin/env python3
"""The lab against a live server with the pack (GregTech's ids are 2.9.0's).

    tests/lab.py [port]        the server's control port (25630 unless given)

Needs no agent, no harness mod and no client. Works on plots of its own, named t_*, and removes them.
"""
import json
import sys
import time
import urllib.request

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 25630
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
    r = ask("lab_test", plot="t_b", ticks=100, steps=[{"eu": 512, "at": [5, 0, 5], "tick": 5}], expect=[{"block": MACERATOR, "at": [5, 0, 5]}], **{"from": "t_macerator"})
    check("fed 512 volts it blows up: red, and told", r.get("passed") is False and r.get("explosions", 0) > 0, r)
    b = ask("lab", )
    check("the other plot was not touched", len(ask("lab_see", plot="t_a")["blocks"]) == 4, b)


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


t = time.time()
if not ask("lab").get("ok"):
    sys.exit("no lab on port %d" % PORT)
for part in (plots, smelting, blueprint, power, figures, rain):
    print("-- " + part.__name__)
    part()
for p in ("t_a", "t_b"):
    ask("lab_remove", plot=p)
check("the plots are given up", not [p for p in ask("lab")["plots"] if p["plot"].startswith("t_")])
print("%s in %.0f s" % ("all good" if not failed else "%d FAILED" % len(failed), time.time() - t))
sys.exit(1 if failed else 0)
