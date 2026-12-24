#!/usr/bin/env python3
"""The building modules: read, checked, and written out as orders the lab takes.

    modules/modules.py                 check every module and the base, and tell their rates
    modules/modules.py show NAME       a module's orders and materials
    modules/modules.py write           write lab/NAME.json for each: what tests/modules.py sends to the lab

Needs PyYAML (pip install pyyaml) and nothing of the game. What it can say is that a build fits the rules read from
source (facts.yaml). Whether the game agrees, only the lab says.
"""
import json
import math
import sys
from collections import Counter, deque
from pathlib import Path

try:
    import yaml
except ImportError:
    sys.exit("modules.py needs PyYAML: pip install pyyaml")

HERE = Path(__file__).resolve().parent
SIDES = {"down": (0, -1, 0), "up": (0, 1, 0), "north": (0, 0, -1), "south": (0, 0, 1), "west": (-1, 0, 0), "east": (1, 0, 0)}
OTHER = {"down": "up", "up": "down", "north": "south", "south": "north", "west": "east", "east": "west"}
# The way a hopper or a chest is turned, as the game keeps it.
META = {"down": 0, "north": 2, "south": 3, "west": 4, "east": 5}

# A chunk is four lots about a corridor two wide. Every type of line has its height there, and a port its line's height.
LOT = (8, 7)
HIGH = 8
CORRIDOR = (7, 8)
LINE = {"steam": 0, "item": 1, "power": 2, "fluid": 3}
LOTS = {"NW": (0, "north"), "NE": (8, "north"), "SW": (0, "south"), "SE": (8, "south")}
PLOT = 32
WORDS = ("place", "put", "fluid", "take", "use", "eu", "rain")


def read(name):
    with open(HERE / (name + ".yaml"), encoding="utf8") as f:
        return yaml.safe_load(f)


FACTS = read("facts")
KINDS, MACHINE, RECIPES = FACTS["kinds"], FACTS["steam_machine"], FACTS["recipes"]


def step(at, side):
    return tuple(a + b for a, b in zip(at, SIDES[side]))


def box(o):
    a, b = o["at"], o.get("to", o["at"])
    return [(x, y, z) for y in range(min(a[1], b[1]), max(a[1], b[1]) + 1) for z in range(min(a[2], b[2]), max(a[2], b[2]) + 1) for x in range(min(a[0], b[0]), max(a[0], b[0]) + 1)]


def flat(steps):
    """Steps with the lists that a YAML alias brings in laid out among them."""
    out = []
    for s in steps:
        out += flat(s) if isinstance(s, list) else [s]
    return out


def turned(side):
    return side if side in ("up", "down") else OTHER[side]


class Module:
    def __init__(self, name, raw=None):
        self.raw = raw or read(name)
        self.name, self.size, self.wrong = self.raw["name"], tuple(self.raw["size"]), []
        self.legend = self.raw["legend"]
        self.cells = {}
        self.draw()

    def bad(self, words):
        self.wrong.append(words)

    def draw(self):
        w, h, d = self.size
        layers = self.raw["layers"]
        if len(layers) != h:
            self.bad("size says %d high, the map has %d layers" % (h, len(layers)))
        for y, layer in enumerate(layers):
            if len(layer) != d or any(len(row) != w for row in layer):
                self.bad("layer %d is not %d by %d" % (y, w, d))
                continue
            for z, row in enumerate(layer):
                for x, c in enumerate(row):
                    if c == ".":
                        continue
                    if c not in self.legend:
                        self.bad("no %r in the legend (at %s)" % (c, [x, y, z]))
                        continue
                    self.cells[x, y, z] = c

    def kind(self, at):
        c = self.cells.get(tuple(at))
        return KINDS[self.legend[c]["is"]] if c else None

    def role(self, at):
        k = self.kind(at)
        return k["role"] if k else None

    def holds(self, at):
        """The sides a pipe holds to: its own kind of line, and what its legend entry says it joins."""
        me, out = self.legend[self.cells[at]], []
        for side in SIDES:
            c = self.cells.get(step(at, side))
            if c and (c in me["joins"] or (self.role(step(at, side)) == "pipe" and self.kind(step(at, side))["net"] == self.kind(at)["net"])):
                out.append(side)
        return out

    # ------------------------------------------------------------------------------------------------ the rules

    def check(self):
        for c, e in self.legend.items():
            if e["is"] not in KINDS:
                self.bad("%s: facts.yaml has no %r" % (c, e["is"]))
            elif c not in self.cells.values():
                self.bad("%s is in the legend and not in the map" % c)
        if self.wrong:
            return self.wrong
        if self.size[0] > LOT[0] or self.size[2] > LOT[1] or self.size[1] > HIGH:
            self.bad("%s does not fit a lot of %d by %d, %d high" % (list(self.size), LOT[0], LOT[1], HIGH))
        for at in self.cells:
            getattr(self, "check_" + self.role(at), lambda at: None)(at)
        self.check_clear()
        self.check_ports()
        self.check_steam()
        self.check_overflow()
        self.check_setup()
        for t in self.raw.get("tests", []):
            self.check_test(t)
        if not self.raw.get("tests"):
            self.bad("a module has at least one test")
        return self.wrong

    def check_boiler(self, at):
        if self.legend[self.cells[at]]["facing"] in ("up", "down"):
            self.bad("a boiler's front is a wall side")
        if not any(self.role(step(at, s)) == "pipe" and OTHER[s] in self.holds(step(at, s)) for s in SIDES):
            self.bad("the boiler at %s gives its steam to no pipe" % list(at))

    def check_steam_machine(self, at):
        e = self.legend[self.cells[at]]
        if e["vent"] == e["facing"]:
            self.bad("the machine at %s cannot vent by its front" % list(at))
        v = step(at, e["vent"])
        if v in self.cells:
            self.bad("the vent of the machine at %s is shut by what stands at %s" % (list(at), list(v)))
        elif not self.inside(v):
            self.bad("the vent of the machine at %s is outside the module, where anything may be put" % list(at))
        elif v not in self.clear():
            self.bad("keep_clear leaves out %s, where the machine at %s vents" % (list(v), list(at)))
        if not any(self.role(step(at, s)) == "pipe" and self.kind(step(at, s))["net"] == "steam" for s in SIDES if s != e["facing"]):
            self.bad("no steam comes to the machine at %s" % list(at))

    def check_pipe(self, at):
        for side in self.holds(at):
            to = step(at, side)
            if self.role(to) in ("steam_machine", "boiler") and self.legend[self.cells[to]]["facing"] == OTHER[side]:
                self.bad("the pipe at %s holds to the front of the machine at %s, which neither gives nor takes steam" % (list(at), list(to)))
            if self.role(to) == "boiler" and side == "up":
                self.bad("the pipe at %s is under a boiler, which gives no steam downward" % list(at))
            if self.kind(to).get("hand_only") and self.kind(at)["net"] == "item":
                self.bad("the item pipe at %s holds to what takes things only by hand" % list(at))

    def check_hopper(self, at):
        way = self.legend[self.cells[at]]["to"]
        if way == "up":
            self.bad("a hopper does not point up")
            return
        for what, side in (("into", way), ("out of", "up")):
            to = step(at, side)
            if to not in self.cells:
                if what == "into":
                    self.bad("the hopper at %s points at nothing" % list(at))
                continue
            k, e = self.kind(to), self.legend[self.cells[to]]
            if k.get("hand_only"):
                self.bad("the hopper at %s would move things %s what is served only by hand, at %s" % (list(at), what, list(to)))
            elif k["role"] == "steam_machine" and OTHER[side] in (e["facing"], e["vent"]):
                self.bad("the hopper at %s meets the front or the vent of the machine at %s" % (list(at), list(to)))
            elif k["role"] == "pipe" and k["net"] == "item" and OTHER[side] not in self.holds(to):
                self.bad("the pipe at %s does not hold to the hopper at %s, and takes nothing from it" % (list(to), list(at)))
            elif k["role"] in ("casing", "boiler") or k["role"] == "pipe" and k["net"] != "item":
                self.bad("the hopper at %s has no use for what stands at %s" % (list(at), list(to)))

    def check_store(self, at):
        if self.kind(at)["id"] == "minecraft:chest":
            if self.role(step(at, "up")):
                self.bad("the chest at %s does not open under a block" % list(at))
            if any(self.kind(step(at, s)) is self.kind(at) for s in ("east", "south")):
                self.bad("the chest at %s would join its neighbour into a double one" % list(at))

    def check_controller(self, at):
        """The pattern set about the controller, its front the way the controller faces."""
        k, front = self.kind(at), self.legend[self.cells[at]]["facing"]
        pattern = k["structure"]
        cy, cz, cx = next((y, z, x) for y, l in enumerate(pattern) for z, r in enumerate(l) for x, c in enumerate(r) if c == "C")
        # (Rows go from the front back, columns either way: the pattern is the same from both sides.)
        back = SIDES[OTHER[front]]
        side = (-back[2], 0, back[0])
        for y, layer in enumerate(pattern):
            for z, row in enumerate(layer):
                for x, c in enumerate(row):
                    p = tuple(at[i] + back[i] * (z - cz) + side[i] * (x - cx) + (y - cy if i == 1 else 0) for i in range(3))
                    is_ = self.legend[self.cells[p]]["is"] if p in self.cells else None
                    want = {"F": "firebricks", "C": self.legend[self.cells[at]]["is"], ".": None, "o": None}[c]
                    if is_ != want:
                        self.bad("the furnace at %s wants %s at %s and finds %s" % (list(at), want or "nothing", list(p), is_ or "nothing"))

    def inside(self, at):
        return all(0 <= a < s for a, s in zip(at, self.size))

    def clear(self):
        return {c for o in self.raw.get("keep_clear", []) for c in box(o)}

    def check_clear(self):
        for c in sorted(self.clear()):
            if c in self.cells:
                self.bad("keep_clear has %s, where a block stands" % list(c))
            if not self.inside(c):
                self.bad("keep_clear has %s, outside the module" % list(c))

    def check_ports(self):
        names = [p["name"] for p in self.raw["ports"]]
        for n in {n for n in names if names.count(n) > 1}:
            self.bad("two ports are called " + n)
        handy = {c for p in self.raw["ports"] if p["by"] == "hand" for c in box(p)}
        for at in self.cells:
            if self.kind(at).get("hand_only") and at not in handy:
                self.bad("%s is served only by hand and no port by hand has it" % list(at))
        for p in self.raw["ports"]:
            if p["type"] not in LINE:
                self.bad("port %s: no line carries %s" % (p["name"], p["type"]))
                continue
            for at in box(p):
                r = self.role(at)
                if r is None:
                    if p["by"] != "hand":
                        self.bad("port %s: nothing stands at %s" % (p["name"], list(at)))
                    continue
                if p["by"] == "hand":
                    continue
                if self.kind(at).get("hand_only"):
                    self.bad("port %s: %s is served only by hand" % (p["name"], list(at)))
                if self.inside(step(at, p["face"])):
                    self.bad("port %s is not on the module's %s side" % (p["name"], p["face"]))
                if p["face"] != "south" or at[1] != LINE[p["type"]]:
                    self.bad("port %s: a line for %s is met on the south side at height %d" % (p["name"], p["type"], LINE[p["type"]]))

    def nets(self, net):
        """Pipes that hold together, each net a set of cells."""
        left, out = {a for a in self.cells if self.role(a) == "pipe" and self.kind(a)["net"] == net}, []
        while left:
            one, todo = set(), [left.pop()]
            while todo:
                a = todo.pop()
                one.add(a)
                for s in self.holds(a):
                    b = step(a, s)
                    if b in left:
                        left.discard(b)
                        todo.append(b)
            out.append(one)
        return out

    def steam(self):
        """Steam made and used, in L a tick, with what runs now and then left out."""
        made = sum(KINDS[self.legend[c]["is"]]["steam"] for a, c in self.cells.items() if self.role(a) == "boiler")
        return made, sum(use(RECIPES[r["recipe"]])[0] * r["duty"] for r in self.raw["runs"]) if "runs" in self.raw else 0

    def check_steam(self):
        for r in self.raw.get("runs", []):
            at = tuple(r["at"])
            if at not in self.cells or self.legend[self.cells[at]]["is"] != RECIPES[r["recipe"]]["at"]:
                self.bad("%s does not run at %s" % (r["recipe"], r["at"]))
                return
        users = {a for a in self.cells if self.role(a) == "steam_machine"}
        made, used = self.steam()
        ports = [p for p in self.raw["ports"] if p["type"] == "steam"]
        for net in self.nets("steam"):
            fed = any(self.role(step(a, s)) == "boiler" for a in net for s in self.holds(a)) or any(tuple(p["at"]) in net and p["way"] == "in" for p in ports)
            reached = {step(a, s) for a in net for s in self.holds(a)} & users
            if reached and not fed:
                self.bad("the machines at %s are on a pipe that nothing feeds" % sorted(map(list, reached)))
            users -= reached
        if users:
            self.bad("no steam pipe holds to %s" % sorted(map(list, users)))
        for p in ports:
            want = made - used if p["way"] == "out" else used - made
            if abs(p["rate"] - want) > 0.01:
                self.bad("port %s says %g L a tick, and the blocks come to %g" % (p["name"], p["rate"], want))

    def check_overflow(self):
        if "overflow" not in self.raw:
            return
        starts = [step(a, self.legend[c]["to"]) for a, c in self.cells.items() if self.role(a) == "hopper"]
        far = {}
        todo = deque((s, 1) for s in starts if self.role(s) == "pipe")
        while todo:
            at, n = todo.popleft()
            if at in far and far[at] <= n:
                continue
            far[at] = n
            todo.extend((step(at, s), n + 1) for s in self.holds(at) if self.role(step(at, s)) == "pipe")
        near = {}
        for at, n in far.items():
            for s in self.holds(at):
                to = step(at, s)
                if self.role(to) in ("store", "drawers"):
                    near[to] = min(n, near.get(to, 99))
        last = [near.get(a, 0) for a, c in self.cells.items() if c == self.raw["overflow"]]
        others = [near.get(a) for a in self.cells if self.role(a) == "drawers"]
        if None in others:
            self.bad("a drawer is reached by no pipe")
        elif not last or min(last) <= max(others):
            self.bad("the overflow is %s pipes away and a drawer %s: it would take what the drawer should" % (last, max(others)))

    def check_setup(self):
        for s in self.raw.get("setup", []):
            if "use" in s:
                at = tuple(s["at"])
                if self.role(at) != "steam_machine" or self.legend[self.cells[at]]["facing"] != s["side"]:
                    self.bad("setup: %s is to be used on the front of a machine, and %s of %s is none" % (s["use"], s["side"], s["at"]))
            elif self.role(s["at"]) not in ("drawers", "store"):
                self.bad("setup: nothing at %s holds things" % s["at"])
        if "overflow" in self.raw:
            seeds = {tuple(s["at"]): s["put"] for s in self.raw.get("setup", []) if "put" in s}
            for a in self.cells:
                if self.role(a) == "drawers" and len(set(seeds.get(a, []))) != self.kind(a)["kinds"]:
                    self.bad("the drawers at %s have a place with nothing in it, which would take the first thing that comes" % list(a))
            twice = [i for i, n in Counter(i for v in seeds.values() for i in v).items() if n > 1]
            if twice:
                self.bad("in two drawers: " + ", ".join(twice))

    def check_test(self, t):
        say = lambda w: self.bad("test %s: %s" % (t["name"], w))
        if not 1 <= t["ticks"] <= 72000:
            say("ticks are 1 to 72000")
        for s in flat(t["steps"]):
            word = [w for w in WORDS if w in s]
            if len(word) != 1:
                say("a step does one thing: %s" % s)
                continue
            if s.get("tick", 0) >= t["ticks"]:
                say("a step at tick %d comes after the end" % s["tick"])
            if word[0] == "rain":
                continue
            at = tuple(s["at"])
            if not self.inside(at):
                say("%s is outside the module" % s["at"])
            elif word[0] == "put" and self.kind(at) is None:
                say("nothing at %s holds things" % s["at"])
            elif word[0] == "put" and self.kind(at).get("hand_only") and "slot" not in s:
                say("%s takes things only by hand: name the slot" % s["at"])
        for e in t["expect"]:
            if "at" in e and e.get("block") is None and tuple(e["at"]) not in self.cells:
                say("nothing stands at %s" % e["at"])
        if not t["expect"]:
            say("it expects nothing")

    # ------------------------------------------------------------------------------------------------ the orders

    def blocks(self, about=False):
        """Each block as the lab places it, and where; turned half about for a lot south of the corridor."""
        way = turned if about else lambda s: s
        out = []
        for at, c in self.cells.items():
            e, k = self.legend[c], self.kind(at)
            b = {"place": k["id"]}
            if k["role"] == "pipe":
                b["connect"] = [way(s) for s in self.holds(at)]
            elif k["role"] == "hopper":
                b["meta"] = META[way(e["to"])]
            elif k["id"] in ("minecraft:chest", "minecraft:furnace"):
                b["meta"] = META[way(e["facing"])]
            elif "facing" in e:
                b["facing"] = way(e["facing"])
                if "vent" in e:
                    b["output"] = way(e["vent"])
            out.append((self.spot(at, about), b))
        # A controller looks at its walls when it is placed, so it comes after them.
        return sorted(out, key=lambda o: (o[1]["place"] == KINDS["bricked_blast_furnace"]["id"], o[0][1], o[0][2], o[0][0]))

    def spot(self, at, about=False):
        x, y, z = at
        return (self.size[0] - 1 - x, y, self.size[2] - 1 - z) if about else (x, y, z)

    def orders(self, off, about=False):
        """What to build and what to put in, in the plot's cells."""
        put = lambda at: [a + b for a, b in zip(self.spot(at, about), off)]
        do = [dict(b, at=[a + o for a, o in zip(at, off)]) for at, b in self.blocks(about)]
        way = turned if about else lambda s: s
        for s in self.raw.get("setup", []):
            do += [{"put": i, "count": 1, "at": put(s["at"])} for i in s.get("put", [])]
            if "use" in s:
                do.append({"use": s["use"], "side": way(s["side"]), "sneak": s.get("sneak", False), "at": put(s["at"])})
        return do

    def materials(self):
        return Counter(b["place"] for _, b in self.blocks())


def use(r):
    """A recipe at a bronze machine: L a tick, ticks, L in all."""
    ticks = r["ticks"] * (1 if r.get("fixed") else MACHINE["slow"])
    return r["eu"] * 2, ticks, r["eu"] * 2 * ticks


def ready(recipe, comes):
    """How much steam a machine must hold for a recipe to run through, when so much comes to it each tick."""
    a_tick, ticks, _ = use(recipe)
    return max(MACHINE["start"], math.ceil((a_tick - comes) * ticks))


def boiler(coal, ticks):
    """A small coal boiler from cold, tick by tick as MTEBoiler.onPostTick has it: (first steam, steam made)."""
    k, heat, fire, loss, first, made = KINDS["small_coal_boiler"], 20, 0, 0, None, 0
    for t in range(21, ticks):
        if heat <= 20:
            heat, loss = 20, 0
        else:
            loss += 1
            if loss >= k["cool_every"]:
                heat, loss = heat - 1, 0
        if t % 10 == 0 and heat > 100:
            first = first or t
            made += k["steam"] * 10
        if fire <= 0 and coal:
            coal, fire = coal - 1, FACTS["fuel"]["coal"]["heat"]
        if heat < k["max_heat"] and fire > 0 and t % k["heat_every"] == 0:
            fire, heat = fire - 1, heat + 1
    return first, made


class Base:
    """Modules on the lots of one chunk, and the lines between them."""

    def __init__(self, name="base", raw=None):
        self.raw = raw or read(name)
        self.name, self.wrong = self.raw["name"], []
        self.lots = {lot: Module(e["module"]) for lot, e in self.raw["lots"].items()}

    def about(self, lot):
        return LOTS[lot][1] == "south"

    def off(self, lot):
        m, (x, row) = self.lots[lot], LOTS[lot]
        return (x, 0, CORRIDOR[0] - m.size[2]) if row == "north" else (x, 0, CORRIDOR[1] + 1)

    def port(self, words):
        lot, name = words.split(".")
        p = next(p for p in self.lots[lot].raw["ports"] if p["name"] == name)
        at = tuple(a + o for a, o in zip(self.lots[lot].spot(p["at"], self.about(lot)), self.off(lot)))
        return lot, p, at

    def lines(self):
        """The corridor's pipes: straight out of each port to the first row, and along it."""
        out = {}
        for j in self.raw.get("joins", []):
            y, cells, ends = LINE[j["type"]], set(), {}
            ports = [self.port(w) for w in j["ports"]]
            for lot, p, at in ports:
                if p["type"] != j["type"] or p["by"] != "pipe" or at[1] != y:
                    self.wrong.append("%s.%s does not go on a line for %s" % (lot, p["name"], j["type"]))
                rows = [CORRIDOR[0]] if at[2] < CORRIDOR[0] else [CORRIDOR[1], CORRIDOR[0]]
                cells |= {(at[0], y, z) for z in rows}
                ends[at] = "south" if at[2] < CORRIDOR[0] else "north"
            xs = [at[0] for _, _, at in ports]
            cells |= {(x, y, CORRIDOR[0]) for x in range(min(xs), max(xs) + 1)}
            if cells & set(out):
                self.wrong.append("two lines cross at %s" % sorted(cells & set(out)))
            for c in cells:
                hold = [s for s in SIDES if step(c, s) in cells or step(c, s) in ends]
                out[c] = {"place": KINDS[j["pipe"]]["id"], "connect": hold}
            made = sum(p["rate"] for _, p, _ in ports if p["way"] == "out")
            used = sum(p["rate"] for _, p, _ in ports if p["way"] == "in")
            # (A few hundredths short is made up by what the machines hold: hours of it.)
            if used > made * 1.02:
                self.wrong.append("a line for %s gives %g and is asked for %g" % (j["type"], made, used))
            self.ends = getattr(self, "ends", {})
            self.ends.update(ends)
        return out

    def check(self):
        taken = set()
        for lot, m in self.lots.items():
            self.wrong += ["%s: %s" % (lot, w) for w in m.check()]
            if self.about(lot) and m.raw.get("turns") is False:
                self.wrong.append("%s stands only on a north lot" % m.name)
            cells = {tuple(a + o for a, o in zip(at, self.off(lot))) for at, _ in m.blocks(self.about(lot))}
            for at in cells:
                x0 = LOTS[lot][0]
                if not x0 <= at[0] < x0 + LOT[0] or at[2] in CORRIDOR or not 0 <= at[2] < 16:
                    self.wrong.append("%s is off its lot at %s" % (m.name, list(at)))
            if taken & cells:
                self.wrong.append("two modules stand on %s" % sorted(taken & cells))
            taken |= cells
        self.lines()
        return self.wrong

    def spot(self, at):
        lot, *cell = at
        return [a + o for a, o in zip(self.lots[lot].spot(cell, self.about(lot)), self.off(lot))]

    def orders(self, off):
        do = []
        for lot, m in self.lots.items():
            do += m.orders([a + b for a, b in zip(self.off(lot), off)], self.about(lot))
        lines = self.lines()
        for at, side in getattr(self, "ends", {}).items():
            spot = [a + o for a, o in zip(at, off)]
            for b in do:
                if b["at"] == spot and "place" in b:
                    b["connect"] = b["connect"] + [side]
        # (All blocks first: a pipe takes hold only of what already stands.)
        do = [b for b in do if "place" in b] + [dict(b, at=[a + o for a, o in zip(at, off)]) for at, b in sorted(lines.items())] + [b for b in do if "place" not in b]
        return do


def compiled(m):
    """All that the lab is sent for a module or a base, with exact ids and the plot's own cells."""
    size = (16, HIGH, 16) if isinstance(m, Base) else m.size
    off = [(PLOT - size[0]) // 2, 0, (PLOT - size[2]) // 2]
    spot = m.spot if isinstance(m, Base) else (lambda at: list(at))

    def cells(o):
        o = dict(o)
        for k in ("at", "to"):
            if k in o:
                o[k] = [a + b for a, b in zip(spot(o[k]), off)]
        return o
    tests = [dict({"name": t["name"], "about": t["about"], "ticks": t["ticks"], "steps": [cells(s) for s in flat(t["steps"])], "expect": [cells(e) for e in t["expect"]]}, **({"loss": True} if t.get("loss") else {})) for t in m.raw["tests"]]
    return {"name": m.name, "about": m.raw["about"], "status": m.raw["status"], "corner": off, "do": m.orders(off), "tests": tests}


def everything():
    names = sorted(p.stem for p in HERE.glob("*.yaml") if p.stem not in ("facts", "base"))
    return [Module(n) for n in names] + [Base()]


def text(c):
    """JSON with an order to a line, so that a change shows as the line it is."""
    row = lambda o: json.dumps(o)
    tests = ",\n".join('  {"name": %s, "about": %s, "ticks": %d,%s\n   "steps": [\n    %s],\n   "expect": [\n    %s]}' % (row(t["name"]), row(t["about"]), t["ticks"], ' "loss": true,' if t.get("loss") else "", ",\n    ".join(map(row, t["steps"])), ",\n    ".join(map(row, t["expect"]))) for t in c["tests"])
    return '{"name": %s, "status": %s, "corner": %s,\n "about": %s,\n "do": [\n  %s],\n "tests": [\n%s]}\n' % (row(c["name"]), row(c["status"]), row(c["corner"]), row(c["about"]), ",\n  ".join(map(row, c["do"])), tests)


def main(args):
    if args[:1] == ["show"]:
        m = Base() if args[1] == "base" else Module(args[1])
        print(text(compiled(m)))
        print("\n".join("%4d %s" % (n, i) for i, n in Counter(b["place"] for b in compiled(m)["do"] if "place" in b).most_common()))
        return 0
    bad = 0
    for m in everything():
        wrong = m.check()
        bad += len(wrong)
        print("%s %s" % ("FAIL " if wrong else "ok   ", m.name))
        for w in wrong:
            print("        " + w)
        if isinstance(m, Module) and not wrong:
            made, used = m.steam()
            print("        %s, %d blocks, steam made %g and used %g L a tick" % (" by ".join(map(str, m.size)), len(m.cells), made, used))
    if args[:1] == ["write"] and not bad:
        (HERE / "lab").mkdir(exist_ok=True)
        for m in everything():
            (HERE / "lab" / (m.name + ".json")).write_text(text(compiled(m)), encoding="utf8", newline="\n")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
