#!/usr/bin/env python3
"""The skills: whole errands done by one order (find, gather, break through to, build up to, place).

Needs the test server (~/fun/gtnh-testserver29) up with this mod and the factory harness, as spike.py does; the
props are built by the harness and items handed over by /give: scaffolding. What is checked is done by the agent.

  ./skills.py            all checks
  ./skills.py gather     the named ones (setup always runs)
"""
import sys, time

import spike
from spike import agent, blk, build, check, count, give, harness, home, rcon, state, wait, NAME, X0, Z0

spike.CHECKS.clear()


def clear():
    harness('/clear', {'dim': 0, 'from': [X0, 4, Z0], 'to': [X0 + 16, 14, Z0 + 16]})
    rcon(f'clear {NAME}')
    rcon('kill @e[type=Item]')
    home()


def at(x, y, z):
    return agent('block', at=[x, y, z])['id']


@check('find')
def t_find():
    clear()
    build([blk(210, 4, -1172, 'minecraft:wool', 3), blk(204, 4, -1176, 'minecraft:wool'), blk(214, 6, -1166, 'minecraft:wool', 3)])
    f = agent('find', what='minecraft:wool', radius=12)
    assert f['count'] == 3 and f['nearest'][0]['at'] == [210, 4, -1172] and f['nearest'][0]['meta'] == 3, f
    one = agent('find', what='minecraft:wool@3', radius=12)
    label = agent('find', what='~light blue wool', radius=12)
    ore = agent('find', what='ore:blockWool*|ore:wool*', radius=12)
    bad = agent('find', what='minecraft:woool')
    assert one['count'] == 2 and label['count'] == 2 and not bad['ok'] and 'nothing is called' in bad['error'], (one, label, bad)
    return f"3 wool found, the nearest first; 2 by kind (@3), 2 by what they are called; {ore['count']} by the ore dictionary; a wrong name refused"


@check('gather')
def t_gather():
    clear()
    spots = [(203, 4, -1178), (213, 4, -1177), (214, 4, -1166), (202, 4, -1167), (208, 4, -1168)]
    build([blk(x, y, z, 'minecraft:dirt') for x, y, z in spots])
    t0 = time.time()
    g = agent('gather', what='minecraft:dirt', count=4, radius=12, y=[4, 20])
    s = state()
    assert g['ok'] and g['broken'] == 4 and count(s, 'minecraft:dirt') == 4, (g, s['inventory'])
    more = agent('gather', what='minecraft:dirt', count=3, radius=12, y=[4, 20])
    assert not more['ok'] and more['broken'] == 1 and 'no more' in more['error'] and count(state(), 'minecraft:dirt') == 5, more
    return f"4 of 5 dirt blocks about the square gathered in {time.time() - t0:.0f} s; then 3 asked for: the 1 left got, and said so"


@check('tool')
def t_tool():
    clear()
    build([blk(210, 4, -1170, 'minecraft:wool'), blk(206, 4, -1170, 'minecraft:wool'), blk(206, 4, -1175, 'minecraft:stone')])
    give('minecraft:shears')
    give('minecraft:stick', 3)
    # The shears out of the hotbar, a stick in hand.
    s = state()
    sh = [i['slot'] for i in s['inventory'] if i['id'] == 'minecraft:shears'][0]
    agent('click', slot=36 + sh)
    agent('click', slot=20)
    agent('select', slot=[i['slot'] for i in state()['inventory'] if i['id'] == 'minecraft:stick'][0])
    g = agent('gather', what='minecraft:wool', count=2, radius=12)
    s = state()
    shears = [i for i in s['inventory'] if i['id'] == 'minecraft:shears']
    assert g['ok'] and count(s, 'minecraft:wool') == 2 and shears[0]['slot'] < 9 and shears[0]['meta'] == 2, (g, s['inventory'])
    stone = agent('gather', what='minecraft:stone', count=1, radius=12, y=[4, 8])
    assert not stone['ok'] and stone['broken'] == 0 and 'pickaxe' in stone['error'], stone
    return f"shears taken from the inventory into the hand for wool (worn by 2); stone refused with no pickaxe: {stone['error'][:90]}"


@check('buried')
def t_buried():
    clear()
    # A mound of dirt, five by five and four high, with wool at the heart of it.
    build([blk(x, y, z, 'minecraft:dirt') for x in range(210, 215) for y in range(4, 8) for z in range(-1178, -1173)] + [blk(212, 5, -1176, 'minecraft:wool')])
    t0 = time.time()
    b = agent('break', at=[212, 5, -1176])
    s = state()
    assert b['ok'] and count(s, 'minecraft:wool') == 1, (b, s['inventory'])
    return f"wool in the heart of a mound of dirt: dug through to and brought out in {time.time() - t0:.0f} s, with {count(s, 'minecraft:dirt')} dirt"


@check('high')
def t_high():
    clear()
    # Wool out of reach overhead, on a glass post: up to it on a pillar of its own dirt.
    build([blk(204, y, -1170, 'minecraft:glass') for y in range(4, 11)] + [blk(204, 11, -1170, 'minecraft:wool')])
    none = agent('break', at=[204, 11, -1170], ticks=600)
    give('minecraft:dirt', 12)
    t0 = time.time()
    b = agent('break', at=[204, 11, -1170])
    s = state()
    assert not none['ok'] and b['ok'] and count(s, 'minecraft:wool') == 1, (none, b, s['inventory'])
    return f"wool seven up a glass post: no way with nothing to build with ({none['error'][:60]}); with dirt, a pillar built and the wool got in {time.time() - t0:.0f} s"


@check('place')
def t_place():
    clear()
    give('minecraft:dirt', 4)
    a = agent('place', at=[210, 4, -1170], what='minecraft:dirt')
    b = agent('place', at=[210, 5, -1170], what='minecraft:dirt')
    c = agent('place', at=[210, 8, -1170], what='minecraft:dirt')
    d = agent('place', at=[210, 4, -1170], what='minecraft:dirt')
    assert a['ok'] and b['ok'] and at(210, 4, -1170) == at(210, 5, -1170) == 'minecraft:dirt', (a, b)
    assert not c['ok'] and not d['ok'] and 'already' in d['error'], (c, d)
    return f"dirt put down on the floor and on itself from across the square; in mid air refused ({c['error'][:50]}), and where a block is"


@check('recipes')
def t_recipes():
    r = agent('recipes', what='minecraft:crafting_table')
    st = agent('recipes', what='minecraft:stone', limit=2)
    one = r['crafting'][0]
    assert r['ok'] and one['makes']['id'] == 'minecraft:crafting_table' and any(c and 'flint' in c for c in one['takes']), r
    assert st['furnace'] and 'cobblestone' in st['furnace'][0]['of'].lower(), st
    return f"the crafting table as this pack makes it: {[c for c in one['takes'] if c]}; stone, of a furnace: {st['furnace'][0]['of']}"


@check('craft')
def t_craft():
    clear()
    give('minecraft:log', 5)
    give('minecraft:flint', 2)
    t0 = time.time()
    c = agent('craft', what='minecraft:wooden_pickaxe')
    s = state()
    assert c['ok'] and count(s, 'minecraft:wooden_pickaxe') == 1 and count(s, 'minecraft:crafting_table') == 1 and count(s, 'minecraft:log') == 0, (c, s['inventory'])
    assert s['window']['own'] and not agent('find', what='minecraft:crafting_table', radius=12)['count'], s['window']
    many = agent('craft', what='minecraft:stick', count=6)
    none = agent('craft', what='minecraft:furnace')
    odd = agent('craft', what='minecraft:stone')
    assert not many['ok'] and not none['ok'] and 'missing' in none['error'] and 'obble' in none['error'] and not odd['ok'] and 'no crafting recipe' in odd['error'], (many, none, odd)
    return f"a wooden pickaxe of 5 logs and 2 flint by one order in {time.time() - t0:.0f} s ({c['steps']}), the table put down and taken up; a furnace refused: {none['error'][:110]}"


@check('tend')
def t_tend():
    clear()
    build([blk(210, 4, -1170, 'minecraft:chest')])
    give('minecraft:dirt', 40)
    give('minecraft:stick', 5)
    a = agent('tend', at=[210, 4, -1170], put=['minecraft:dirt', {'what': 'minecraft:stick', 'count': 2}])
    s = state()
    assert a['ok'] and count(s, 'minecraft:dirt') == 0 and count(s, 'minecraft:stick') == 3 and sum(i['count'] for i in a['holds']) == 42, (a, s['inventory'])
    b = agent('tend', at=[210, 4, -1170], take=[{'what': 'minecraft:dirt', 'count': 7}])
    s = state()
    assert b['ok'] and count(s, 'minecraft:dirt') == 7 and s['window']['own'], (b, s['inventory'])
    c = agent('tend', at=[210, 4, -1170], take='all')
    s = state()
    assert c['ok'] and count(s, 'minecraft:dirt') == 40 and count(s, 'minecraft:stick') == 5 and not c['holds'], (c, s['inventory'])
    return "a chest across the square: 40 dirt and 2 of 5 sticks put in by one order, 7 dirt taken by the next, all by a third"


@check('smelt')
def t_smelt():
    clear()
    build([blk(210, 4, -1170, 'minecraft:furnace'), blk(205, 4, -1176, 'minecraft:furnace')])
    give('minecraft:cobblestone', 8)
    none = agent('smelt', what='minecraft:cobblestone', stay=True)
    give('minecraft:coal', 2)
    t0 = time.time()
    m = agent('smelt', what='minecraft:cobblestone', stay=True)
    s = state()
    assert not none['ok'] and 'fuel' in none['error'], none
    assert m['ok'] and count(s, 'minecraft:stone') == 8 and count(s, 'minecraft:cobblestone') == 0, (m, s['inventory'])
    return f"8 cobblestone shared between 2 furnaces with the coal for it and brought out as stone in {time.time() - t0:.0f} s; with no fuel refused"


if __name__ == '__main__':
    spike.main()
