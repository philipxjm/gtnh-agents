#!/usr/bin/env python3
"""Finding the way: one agent in a walled yard on the test server, sent across what a path has to cope with.

The yard is the spike's square with a wall three high round it, so a search has an end and the only ways are the ones
built. Props are put up by the factory harness and the agent is put at each start by /tp: scaffolding. The going is the
agent's, by /goto alone.

  ./path.py             all checks
  ./path.py water door  the named ones
"""
import sys
import threading
import time

import spike
from spike import agent, blk, build, harness, home, rcon, state, wait

X0, Z0 = 200, -1180
W, E = 201, 215               # the yard inside the wall: x and z
N, S = -1179, -1165
ZM = -1172                    # the middle row
WEST, EAST = (202.5, 4, ZM + 0.5), (214.5, 4, ZM + 0.5)
CHECKS = []


def check(name):
    def wrap(fn):
        fn.check = name
        CHECKS.append(fn)
        return fn
    return wrap


def yard(blocks=()):
    """The yard emptied, its floor made whole, and the props for a check put up."""
    agent('stop')
    harness('/clear', {'dim': 0, 'from': [W, 4, N], 'to': [E, 12, S]})
    build([blk(x, y, z, 'minecraft:stone') for x in range(X0, X0 + 17) for z in range(Z0, Z0 + 17) for y in (2, 3)])
    if blocks:
        build(blocks)


def ring():
    edge = [(x, z) for x in range(X0, X0 + 17) for z in (Z0, Z0 + 16)] + [(x, z) for z in range(Z0 + 1, Z0 + 16) for x in (X0, X0 + 16)]
    build([blk(x, y, z, 'minecraft:stonebrick') for x, z in edge for y in (4, 5, 6)])


def col(x, z, h, block='minecraft:stone', y0=4):
    return [blk(x, y0 + i, z, block) for i in range(h)]


def wall_x(x, h=3, gaps=(), block='minecraft:stone'):
    """A wall across the yard at an x, but for the z rows left open."""
    return [b for z in range(N, S + 1) if z not in gaps for b in col(x, z, h, block)]


def go(start, **kw):
    home(start)
    h0 = state()['health']
    kw.setdefault('walk', True)      # (the way on foot is what is tried here: nothing broken to make one)
    r = agent('goto', **kw)
    r['hurt'] = round(h0 - state()['health'], 2)
    return r


def at(r, x, y, z, tol=0.6):
    p = r['pos']
    return abs(p[0] - x) <= tol and abs(p[1] - y) <= 0.3 and abs(p[2] - z) <= tol


def brief(r):
    return f"{r['ticks']} ticks, {r['moves']} moves, {r['searched']} places searched in {r['searches']}"


@check('open')
def t_open():
    yard()
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    assert r['ticks'] < 12 * 4.63 + 25, r           # a walk's pace, and the slide to rest
    d = go((202.5, 4, N + 0.5), to=[214.5, 4, N + 12.5])
    assert d['ok'] and at(d, 214.5, 4, N + 12.5), d
    assert d['ticks'] < 12 * 6.55 + 25, d           # straight across the diagonal, not round two sides
    here = agent('goto', walk=True, to=[214.5, 4, N + 12.5])
    assert here['ok'] and here['ticks'] <= 2, here
    return f"12 east: {brief(r)}; 12 diagonal: {d['ticks']} ticks; there already: {here['ticks']}"


@check('wall')
def t_wall():
    yard(wall_x(208, gaps=(S,)) + wall_x(211, gaps=(N,)))
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    assert r['hurt'] == 0, r
    return f"round two walls: {brief(r)}"


@check('corridor')
def t_corridor():
    # One wide, with turns: no cutting of corners, no catching on them.
    rows = []
    for x in range(204, 213):
        for z in range(N, S + 1):
            lane = (z == ZM and x <= 206) or (x == 206 and ZM <= z <= ZM + 4) or (z == ZM + 4 and 206 <= x <= 210) or (x == 210 and ZM - 4 <= z <= ZM + 4) or (z == ZM - 4 and x >= 210)
            if not lane:
                rows += col(x, z, 2)
    yard(rows)
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    assert r['ticks'] < 34 * 4.63 * 1.5, r
    return f"a one-wide lane of four turns: {brief(r)}"


@check('climb')
def t_climb():
    # Up three by jumps, along the top, down three in one drop: a fall that does not hurt.
    rows = []
    for z in range(N, S + 1):
        rows += col(206, z, 1) + col(207, z, 2) + col(208, z, 3) + col(209, z, 3) + col(210, z, 3)
    yard(rows)
    up = go(WEST, to=[209.5, 7, ZM + 0.5])
    assert up['ok'] and at(up, 209.5, 7, ZM + 0.5), up
    down = agent('goto', walk=True, to=list(EAST))
    assert down['ok'] and at(down, *EAST), down
    assert state()['health'] == 20, state()['health']
    return f"up three: {brief(up)}; a drop of three and on: {down['ticks']} ticks, unhurt"


@check('slabs')
def t_slabs():
    # Half steps are walked, not jumped; a fence is a block and a half and is gone round.
    rows = []
    for z in range(N, S + 1):
        rows += [blk(205, 4, z, 'minecraft:stone_slab'), blk(206, 4, z, 'minecraft:stone'), blk(207, 4, z, 'minecraft:stone'), blk(207, 5, z, 'minecraft:stone_slab')]
        rows += col(208, z, 2) + col(209, z, 2)
        if z != S:
            rows.append(blk(212, 4, z, 'minecraft:fence'))
    yard(rows)
    up = go(WEST, to=[209.5, 6, ZM + 0.5])
    assert up['ok'] and at(up, 209.5, 6, ZM + 0.5), up
    assert up['ticks'] < 7 * 4.63 + 30, up          # no jump in it
    on = agent('goto', walk=True, to=list(EAST))
    assert on['ok'] and at(on, *EAST), on
    assert on['ticks'] > 60, on                     # round by the gap
    return f"up four half steps: {up['ticks']} ticks; round a fence: {on['ticks']} ticks"


@check('tower')
def t_tower():
    # Five up with nothing to step down by: no way at a fall of three; with leave to fall six, down and hurt for it.
    yard([b for x in (207, 208) for z in (ZM, ZM + 1) for b in col(x, z, 5)])
    top = (207.5, 9, ZM + 0.5)
    no = go(top, to=list(EAST))
    assert not no['ok'] and 'no way' in no['error'], no
    assert at(no, *top, tol=1.5), no
    yes = agent('goto', walk=True, to=list(EAST), maxFall=6)
    assert yes['ok'] and at(yes, *EAST), yes
    s = state()
    assert 17.5 <= s['health'] <= 19, s['health']
    rcon(f'effect {spike.NAME} 6 1 4')
    wait(10)
    # Steps of two down the side: a way down that does not hurt.
    yard([b for x in (207, 208) for z in (ZM, ZM + 1) for b in col(x, z, 5)] + col(209, ZM, 3) + col(210, ZM, 1))
    stairs = go(top, to=list(EAST))
    assert stairs['ok'] and at(stairs, *EAST) and stairs['hurt'] == 0, stairs
    return f"no way down five ({no['error'][:60]}...); with maxFall 6 down and hurt 2; by steps of two: {stairs['ticks']} ticks, unhurt"


@check('water')
def t_water():
    # A channel three wide and two deep the whole width of the yard: swum.
    yard([blk(x, y, z, 'minecraft:water') for x in (207, 208, 209) for z in range(N, S + 1) for y in (2, 3)])
    wait(10)
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    s = state()
    assert not s['inWater'] and s['air'] == 300, s
    back = agent('goto', walk=True, to=list(WEST))
    assert back['ok'] and at(back, *WEST), back
    return f"across three of water and out: {brief(r)}; and back: {back['ticks']} ticks"


@check('ladder')
def t_ladder():
    # A block four high with a ladder up its west face: up it, and down it again (the drop being too far).
    rows = [b for x in range(210, 215) for z in range(ZM - 2, ZM + 3) for b in col(x, z, 4)]
    rows += [blk(209, y, ZM, 'minecraft:ladder', 4) for y in range(4, 8)]
    yard(rows)
    top = (212.5, 8, ZM + 0.5)
    up = go(WEST, to=list(top))
    assert up['ok'] and at(up, *top), up
    down = agent('goto', walk=True, to=list(WEST))
    assert down['ok'] and at(down, *WEST), down
    assert state()['health'] == 20, state()['health']
    return f"up a ladder of four: {brief(up)}; down it: {down['ticks']} ticks, unhurt"


@check('door')
def t_door():
    rows = wall_x(208, gaps=(ZM, S - 1))
    rows += [blk(208, 6, ZM, 'minecraft:stone'), blk(208, 4, ZM, 'minecraft:wooden_door', 0), blk(208, 5, ZM, 'minecraft:wooden_door', 8)]
    rows += [blk(208, 5, S - 1, 'minecraft:stone'), blk(208, 6, S - 1, 'minecraft:stone'), blk(208, 4, S - 1, 'minecraft:iron_door', 0)]
    rows += wall_x(211, gaps=(ZM + 3,)) + [blk(211, 6, ZM + 3, 'minecraft:stone'), blk(211, 4, ZM + 3, 'minecraft:fence_gate', 1)]
    yard(rows)
    shut = agent('block', at=[208, 4, ZM])['meta']
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    door, gate = agent('block', at=[208, 4, ZM])['meta'], agent('block', at=[211, 4, ZM + 3])['meta']
    wait(15)
    door, gate = agent('block', at=[208, 4, ZM])['meta'], agent('block', at=[211, 4, ZM + 3])['meta']
    assert shut & 4 == 0 and door & 4 == 0 and gate & 4 == 0 and r['ticks'] > 70, (shut, door, gate, r)
    return f"through a door and a gate, both opened by hand and shut again behind: {brief(r)}"


@check('hazard')
def t_hazard():
    # Two gaps in a wall: the near one floored with lava, the far one sound. And a cactus beside the way.
    rows = wall_x(208, gaps=(ZM, S)) + [blk(208, 3, ZM, 'minecraft:lava')]
    rows += [blk(211, 3, S - 1, 'minecraft:sand'), blk(211, 4, S - 1, 'minecraft:cactus')]
    yard(rows)
    r = go(WEST, to=list(EAST))
    assert r['ok'] and at(r, *EAST), r
    assert r['hurt'] == 0, r
    assert r['ticks'] > 80, r                       # (58 straight through)
    yard(wall_x(208, gaps=(ZM,)) + [blk(208, 3, ZM, 'minecraft:lava')])
    no = go(WEST, to=list(EAST))
    assert not no['ok'] and 'no way' in no['error'] and no['ticks'] < 40, no
    return f"round by the sound gap: {brief(r)}, unhurt; lava the only way: \"{no['error'][:70]}\""


@check('changed')
def t_changed():
    # The gap it was making for is walled up while it walks, and another opened: it finds the other.
    yard(wall_x(211, gaps=(ZM,)))
    home(WEST)
    out = {}
    t = threading.Thread(target=lambda: out.update(agent('goto', walk=True, to=list(EAST))))
    t.start()
    time.sleep(1.2)
    build(col(211, ZM, 3) + [blk(211, y, N, 'minecraft:air') for y in (4, 5, 6)])
    t.join()
    assert out['ok'] and at(out, *EAST), out
    assert out['searches'] >= 2, out
    return f"its gap shut and another opened on the way: {brief(out)}"


@check('touch')
def t_touch():
    # To where a block can be touched: a chest behind a wall with one way round, then opened.
    rows = wall_x(208, gaps=(N,)) + [blk(213, 4, ZM, 'minecraft:chest')]
    yard(rows)
    r = go(WEST, block=[213, 4, ZM])
    assert r['ok'], r
    use = agent('use', at=[213, 4, ZM])
    assert use['ok'] and use['opened'], use
    agent('close')
    yard(wall_x(208) + [blk(213, 4, ZM, 'minecraft:chest')])
    no = go(WEST, block=[213, 4, ZM])
    assert not no['ok'] and 'no way' in no['error'], no
    return f"to a chest's side and opened it: {brief(r)}; walled off: no way"


@check('far')
def t_far():
    # Out of the yard: 80 blocks of open ground, at a walk and at a run.
    yard()
    walk = go((230.5, 4, ZM + 0.5), to=[310.5, 4, ZM + 0.5])
    assert walk['ok'] and at(walk, 310.5, 4, ZM + 0.5), walk
    assert walk['ticks'] < 80 * 4.63 + 60, walk
    run = agent('goto', walk=True, to=[230.5, 4, ZM + 0.5], sprint=True)
    assert run['ok'] and at(run, 230.5, 4, ZM + 0.5), run
    assert run['ticks'] < 80 * 3.7 + 60, run
    return f"80 blocks: {brief(walk)}; back at a run: {run['ticks']} ticks"


def main():
    want = set(sys.argv[1:])
    spike.setup()
    ring()
    results = []
    for fn in CHECKS:
        if want and fn.check not in want:
            continue
        try:
            results.append((fn.check, True, fn()))
        except AssertionError as e:
            results.append((fn.check, False, str(e)[:700]))
        except Exception as e:
            results.append((fn.check, False, f'{type(e).__name__}: {e}'[:700]))
        ok = results[-1][1]
        print(f"{'PASS' if ok else 'FAIL'}  {results[-1][0]:8} {results[-1][2]}", flush=True)
    yard()
    home(spike.HOME)
    rcon('difficulty 0')
    bad = [r for r in results if not r[1]]
    print(f'\n{len(results) - len(bad)} of {len(results)} passed')
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
