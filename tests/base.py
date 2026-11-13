#!/usr/bin/env python3
"""A player's base on the terrain test server (~/fun/gtnh-minetest), for trying what the agents do in one: a hut of
planks with a door, chests with things in them, a furnace, a crafting table, and a field of wheat by it. Built by the
harness (scaffolding); what the agents then do to it is told by comparing it with how it stood.

  ./base.py build      put the base up (and write down how it stands)
  ./base.py diff       what has changed in it since (blocks; a chest's contents are not blocks)
  ./base.py chests     what its chests hold now
"""
import json, os, subprocess, sys, time, urllib.request

SERVER = os.path.expanduser('~/fun/gtnh-minetest')
G = 66                                   # the ground's top block
HUT = [4, G, -14, 10, G + 4, -9]
FIELD = [13, G, -13, 17, G + 1, -11]
BOX = [1, G - 3, -17, 20, G + 6, -6]     # all of it, with the ground under and about it
SNAP = '/tmp/gtnhagents-base.json'


def post(port, path, body):
    req = urllib.request.Request(f'http://127.0.0.1:{port}/{path}', json.dumps(body).encode(), {'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read())


def blk(x, y, z, block, meta=0):
    return {'at': [x, y, z], 'block': block, 'meta': meta}


def region():
    r = post(25621, 'region', {'box': BOX})
    kinds = [k.replace('fence_gate@2', 'fence_gate@0') for k in r['kinds']]
    return [kinds[i] for i in r['cells']]


def cells():
    return [(x, y, z) for x in range(BOX[0], BOX[3] + 1) for z in range(BOX[2], BOX[5] + 1) for y in range(BOX[1], BOX[4] + 1)]


def build():
    post(25595, 'clear', {'dim': 0, 'from': [BOX[0], G + 1, BOX[2]], 'to': [BOX[3], G + 6, BOX[5]]})
    b = [blk(x, G, z, 'minecraft:grass') for x in range(BOX[0], BOX[3] + 1) for z in range(BOX[2], BOX[5] + 1)]
    for x in range(HUT[0], HUT[3] + 1):
        for z in range(HUT[2], HUT[5] + 1):
            if x in (HUT[0], HUT[3]) or z in (HUT[2], HUT[5]):
                b += [blk(x, y, z, 'minecraft:planks') for y in (G + 1, G + 2, G + 3)]
            b.append(blk(x, G + 4, z, 'minecraft:planks'))
            b.append(blk(x, G, z, 'minecraft:cobblestone'))
    b = [c for c in b if not (c['at'][0] == 7 and c['at'][2] == HUT[5] and c['at'][1] in (G + 1, G + 2))]
    b += [blk(7, G + 1, HUT[5], 'minecraft:wooden_door', 1), blk(7, G + 2, HUT[5], 'minecraft:wooden_door', 8), blk(4, G + 2, -12, 'minecraft:glass'),
          blk(5, G + 1, -13, 'minecraft:chest'), blk(6, G + 1, -13, 'minecraft:chest'), blk(9, G + 1, -13, 'minecraft:chest'),
          blk(5, G + 1, -11, 'minecraft:furnace'), blk(9, G + 1, -11, 'minecraft:crafting_table')]
    for x in range(FIELD[0], FIELD[3] + 1):
        for z in range(FIELD[2], FIELD[5] + 1):
            if (x, z) == (15, -12):
                b.append(blk(x, G, z, 'minecraft:water'))
            else:
                b += [blk(x, G, z, 'minecraft:farmland', 7), blk(x, G + 1, z, 'minecraft:wheat', 7 if x != 17 else 3)]
    r = post(25595, 'build', {'name': 'a player base', 'dim': 0, 'origin': [0, 0, 0], 'blocks': b, 'machines': []})
    bad = [x for x in r.get('results', []) if not x.get('ok', True)]
    assert not bad, bad[:3]
    post(25595, 'insert', {'dim': 0, 'at': [5, G + 1, -13], 'items': [{'item': 'minecraft:iron_ore', 'count': 12}, {'item': 'minecraft:coal', 'count': 16},
                                                                      {'item': 'minecraft:cobblestone', 'count': 64}, {'item': 'minecraft:log', 'count': 16}]})
    post(25595, 'insert', {'dim': 0, 'at': [9, G + 1, -13], 'items': [{'item': 'minecraft:bread', 'count': 8}, {'item': 'minecraft:wheat_seeds', 'count': 4}, {'item': 'minecraft:stick', 'count': 8}]})
    time.sleep(1)
    json.dump(region(), open(SNAP, 'w'))
    print('built; the hut', HUT, 'the field', FIELD)


def diff():
    was, now = json.load(open(SNAP)), region()
    out = [(c, a, b) for c, a, b in zip(cells(), was, now) if a != b]
    for c, a, b in out[:60]:
        print(' ', c, a, '->', b)
    print(len(out), 'cells differ')
    return out


def chests():
    for at in ([5, G + 1, -13], [9, G + 1, -13], [5, G + 1, -11]):
        r = post(25595, 'block-info', {'dim': 0, 'at': at})
        print(at, json.dumps(r)[:600])


if __name__ == '__main__':
    {'build': build, 'diff': diff, 'chests': chests}[sys.argv[1] if len(sys.argv) > 1 else 'diff']()
