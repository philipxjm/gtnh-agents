#!/usr/bin/env python3
"""The spike: one agent on the test server, doing in turn what a player's body does.

Needs the test server (~/fun/gtnh-testserver29) up with this mod and the factory harness (which builds the props:
a chest, a table, a bed, a powered GT macerator). Items are handed over by /give and the agent is moved by /tp
between checks: scaffolding. What is checked is done by the agent through the control API alone.

  ./spike.py            all checks
  ./spike.py dig chest  the named ones (setup always runs)
"""
import json, os, subprocess, sys, time, urllib.request

SERVER = os.path.expanduser('~/fun/gtnh-testserver29')
NAME = 'Ada'
X0, Z0 = 200, -1180          # the cleared square, 17 a side; ground at y 3
HOME = (208.5, 4, -1172.5)
results = []


def post(port, path, body, timeout=700):
    req = urllib.request.Request(f'http://127.0.0.1:{port}{path}', json.dumps(body).encode(), {'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read())


def agent(path, **body):
    body.setdefault('name', NAME)
    return post(25620, '/' + path, body)


def harness(path, body):
    return post(25594, path, body)


def rcon(cmd):
    out = subprocess.run([f'{SERVER}/rcon.py', cmd], capture_output=True, text=True).stdout.strip()
    time.sleep(0.3)  # RCON runs off the server thread: one thing at a time
    return out


def state():
    return agent('state')


def wait(ticks):
    return agent('hold', ticks=ticks)


def home(at=HOME):
    agent('stop')
    rcon(f'tp {NAME} {at[0]} {at[1]} {at[2]}')
    wait(5)


def give(item, n=1, meta=0):
    rcon(f'give {NAME} {item} {n} {meta}')
    wait(8)


def count(s, item):
    return sum(i['count'] for i in s['inventory'] if i['id'] == item)


def slot_of(s, item):
    """The hotbar slot holding an item, moved there if it is elsewhere."""
    for i in s['inventory']:
        if i['id'] == item and i['slot'] < 9:
            return i['slot']
    raise AssertionError(f'{item} is not on the hotbar: {[(i["id"], i["slot"]) for i in s["inventory"]]}')


def hold_item(item):
    agent('select', slot=slot_of(state(), item))


def window_slot(w, item, mine):
    for s in w['slots']:
        if s['id'] == item and ('mine' in s) == mine:
            return s['slot']
    return None


def build(blocks=(), machines=()):
    r = harness('/build', {'name': 'agent spike', 'dim': 0, 'origin': [0, 0, 0], 'blocks': list(blocks), 'machines': list(machines)})
    bad = [x for x in r.get('results', []) if not x.get('ok', True)]
    assert not bad, bad
    return r


def blk(x, y, z, block, meta=0):
    return {'at': [x, y, z], 'block': block, 'meta': meta}


def check(name):
    def wrap(fn):
        fn.check = name
        CHECKS.append(fn)
        return fn
    return wrap


CHECKS = []


def setup():
    names = [a['name'] for a in agent('agents')['agents']]
    if NAME not in names:
        r = agent('spawn')
        assert r['ok'], r
    rcon('difficulty 0')   # (a monster left by a run cut short goes with this)
    wait(10)
    rcon('difficulty 1')
    rcon(f'gamemode 0 {NAME}')
    s = state()
    if not s['alive']:
        agent('respawn')
    agent('stop')
    agent('close')
    rcon(f'clear {NAME}')
    rcon(f'effect {NAME} 23 2 20')   # (fed and whole, however the run before left it: a starved agent fails the falls)
    rcon(f'effect {NAME} 6 1 10')
    wait(45)
    rcon(f'effect {NAME} clear')
    rcon('time set 1000')
    harness('/clear', {'dim': 0, 'from': [X0, 4, Z0], 'to': [X0 + 16, 12, Z0 + 16]})
    build([blk(x, 3, z, 'minecraft:stone') for x in range(X0, X0 + 17) for z in range(Z0, Z0 + 17)])
    home()
    rcon(f'gamemode 0 {NAME}')
    wait(5)


@check('join')
def t_join():
    s = state()
    listed = rcon('list')
    assert NAME in listed, listed
    assert s['gameMode'] == 'survival', s['gameMode']
    return f"in the player list ({listed.splitlines()[-1].strip()}), survival, at {s['pos']}"


@check('walk')
def t_walk():
    # Speed is the difference of a long walk and a short one (each has the same start and the same slide to rest).
    def timed(to, **kw):
        home((202.5, 4, -1172.5))
        r = agent('walk', to=[to, -1172.5], range=0.1, **kw)
        assert r['arrived'] and abs(r['pos'][0] - to) <= 0.1, r
        return r['ticks']
    w6, w12 = timed(208.5), timed(214.5)
    r6, r12 = timed(208.5, sprint=True), timed(214.5, sprint=True)
    walk, run = 6.0 / (w12 - w6) * 20, 6.0 / (r12 - r6) * 20
    assert 4.1 < walk < 4.5, walk          # a player walks 4.32 m/s
    assert 5.3 < run < 5.9, run            # and sprints 5.61
    return f'walking {walk:.2f} m/s, sprinting {run:.2f} m/s (a player: 4.32, 5.61); stopped within 0.1 of the mark, at rest'


@check('step')
def t_step():
    build([blk(211, 4, z, 'minecraft:stone') for z in range(-1175, -1169)])
    home()
    r = agent('walk', to=[213.5, -1172.5])
    s = state()
    harness('/clear', {'dim': 0, 'from': [211, 4, -1175], 'to': [211, 4, -1170]})
    assert r['arrived'] and s['pos'][1] == 4.0, (r, s['pos'])
    return f"over a one-high wall in {r['ticks']} ticks"


@check('reach')
def t_reach():
    build([blk(208, 4, -1170, 'minecraft:dirt')])
    home()
    far = agent('dig', at=[208, 3, -1160])
    hidden = agent('dig', at=[208, 3, -1170])   # under the dirt, ground all round it
    nothing = agent('dig', at=[208, 6, -1172])
    use_far = agent('use', at=[208, 3, -1160])
    assert not far['ok'] and 'reach' in far['error'], far
    assert not hidden['ok'] and 'sight' in hidden['error'], hidden
    assert not nothing['ok'], nothing
    assert not use_far['ok'], use_far
    return f"refused: \"{far['error']}\"; \"{hidden['error']}\""


@check('dig')
def t_dig():
    build([blk(208, 4, -1170, 'minecraft:dirt'), blk(207, 4, -1170, 'minecraft:stone')])
    home()
    t0 = time.time()
    d = agent('dig', at=[208, 4, -1170])
    assert d['broken'] and 14 <= d['ticks'] <= 16, d   # dirt by hand: 0.75 s
    wait(10)   # the drop comes to rest (it can roll a block or more), and may be picked up after ten ticks
    drops = [e for e in agent('entities', range=6)['entities'] if e.get('item', {}).get('id') == 'minecraft:dirt']
    assert drops, agent('entities', range=6)
    for e in drops:
        agent('walk', to=e['pos'][::2], range=0.5, ticks=60)
    s = wait(5)
    assert count(s, 'minecraft:dirt') >= 1, s['inventory']   # (and any left lying by an earlier run)
    home()
    bare = agent('dig', at=[207, 4, -1170], ticks=100)   # stone by hand is 150 ticks: over the limit given
    assert not bare['ok'] and '150' in bare['error'], bare
    # The pack makes vanilla picks useless (a break speed of nothing): the agent is told so, as a player finds out.
    give('minecraft:iron_pickaxe')
    hold_item('minecraft:iron_pickaxe')
    useless = agent('dig', at=[207, 4, -1170])
    assert not useless['ok'] and 'cannot be broken' in useless['error'], useless
    # A tool that works: wool by hand, then with shears.
    build([blk(208, 4, -1170, 'minecraft:wool'), blk(209, 4, -1170, 'minecraft:wool')])
    rcon(f'clear {NAME}')
    wait(3)
    hand = agent('dig', at=[208, 4, -1170])
    give('minecraft:shears')
    hold_item('minecraft:shears')
    tool = agent('dig', at=[209, 4, -1170])
    worn = [i['meta'] for i in state()['inventory'] if i['id'] == 'minecraft:shears']
    assert hand['broken'] and 23 <= hand['ticks'] <= 25 and tool['broken'] and 4 <= tool['ticks'] <= 6 and worn == [1], (hand, tool, worn)
    return (f"dirt by hand {d['ticks']} ticks and picked up; stone by hand refused at a 100-tick limit (150 needed); a vanilla iron pickaxe "
            f"refused (the pack makes it useless); wool by hand {hand['ticks']} ticks, with shears {tool['ticks']} (and the shears worn by one)")


@check('place')
def t_place():
    home()
    s = state()
    if count(s, 'minecraft:dirt') == 0:
        give('minecraft:dirt')
    hold_item('minecraft:dirt')
    r = agent('use', at=[209, 3, -1171], side=1)
    b = agent('block', at=[209, 4, -1171])
    assert r['ok'] and b['id'] == 'minecraft:dirt', (r, b)
    assert count(state(), 'minecraft:dirt') == count(s, 'minecraft:dirt') - 1 or count(s, 'minecraft:dirt') == 0
    return 'dirt from the hand onto the ground'


@check('chest')
def t_chest():
    build([blk(205, 4, -1172, 'minecraft:chest', 5)])
    home((207.5, 4, -1172.5))
    give('minecraft:cobblestone', 20)
    r = agent('use', at=[205, 4, -1172])
    assert r['opened'], r
    kind = r['window']['type']
    mine = window_slot(r['window'], 'minecraft:cobblestone', True)
    c = agent('click', slot=mine, mode=1)       # shift-click: into the chest
    inside = window_slot(c['window'], 'minecraft:cobblestone', False)
    assert inside is not None, c
    agent('close')
    assert count(state(), 'minecraft:cobblestone') == 0
    r = agent('use', at=[205, 4, -1172])
    inside = window_slot(r['window'], 'minecraft:cobblestone', False)
    assert inside is not None, r
    # Take half by hand: right click picks up ten, a left click on an own empty slot puts them down.
    c = agent('click', slot=inside, button=1)
    assert c['cursor'] and c['cursor']['count'] == 10, c
    empty = next(i for i in range(r['window']['size'] - 9, r['window']['size']) if i not in [s['slot'] for s in c['window']['slots']])
    agent('click', slot=empty)
    agent('close')
    assert count(state(), 'minecraft:cobblestone') == 10
    return f'{kind.split(".")[-1]}: 20 cobblestone in by shift-click, shut, opened again, 10 out by hand'


@check('craft')
def t_craft():
    home((207.5, 4, -1173.5))
    give('minecraft:log', 2)
    s = state()
    w = s['window']
    assert w['own'], w
    log = window_slot(w, 'minecraft:log', True)
    agent('click', slot=log)                 # pick the logs up
    agent('click', slot=1, button=1)         # one into the 2x2 grid
    c = agent('click', slot=log)             # the rest back
    out = [x for x in c['window']['slots'] if x['slot'] == 0]
    assert out, c
    plank = out[0]['id']
    agent('click', slot=0, mode=1)           # shift-click the result
    s = state()
    n = count(s, plank)
    assert n >= 2, s['inventory']
    # At a table: two planks, one over the other, are sticks.
    build([blk(205, 4, -1174, 'minecraft:crafting_table')])
    r = agent('use', at=[205, 4, -1174])
    assert r['opened'], r
    kind = r['window']['type']
    p = window_slot(r['window'], plank, True)
    agent('click', slot=p)
    agent('click', slot=1, button=1)
    agent('click', slot=4, button=1)
    c = agent('click', slot=p)
    out = [x for x in c['window']['slots'] if x['slot'] == 0]
    assert out, c
    made = out[0]
    agent('click', slot=0, mode=1)
    agent('close')
    s = state()
    assert count(s, made['id']) >= made['count'], s['inventory']
    return f"in the inventory's own grid 1 log -> {n} {plank}; at the table ({kind.split('.')[-1]}) 2 planks -> {made['count']} {made['id']}"


@check('machine')
def t_machine():
    # An LV macerator (GT #301) with TecTech's debug generator (#15498) behind it.
    build(machines=[{'at': [204, 4, -1168], 'id': 301, 'facing': 'east'},
                    {'at': [203, 4, -1168], 'id': 15498, 'facing': 'west', 'voltage': 32, 'amperage': 2}])
    home((206.5, 4, -1167.5))
    give('minecraft:coal', 4)
    b = agent('block', at=[204, 4, -1168])
    r = agent('use', at=[204, 4, -1168])
    assert r['opened'], (r, b)
    kind = r['window']['type']
    mine = window_slot(r['window'], 'minecraft:coal', True)
    c = agent('click', slot=mine, mode=1)
    assert window_slot(c['window'], 'minecraft:coal', True) is None, c
    made = None
    for _ in range(40):
        w = wait(20)['window']
        outs = [x for x in w['slots'] if 'mine' not in x and x['id'] != 'minecraft:coal']
        if outs and outs[0]['count'] >= 4:
            made = outs[0]
            break
    assert made, w
    agent('click', slot=made['slot'], mode=1)
    agent('close')
    s = state()
    got = [i for i in s['inventory'] if i['id'] == made['id'] and i['meta'] == made['meta']]
    assert got, s['inventory']
    return f"{b.get('tile', '?').split('.')[-1]} window {kind.split('.')[-1]}: 4 coal in, {got[0]['count']} {got[0]['label']} out"


@check('fall')
def t_fall():
    home((209.5, 14, -1176.5))
    s = wait(40)
    lost = 20 - s['health']
    assert s['onGround'] and 6 <= lost <= 7.5, s['health']      # ten blocks: seven points
    return f'ten blocks down: {lost:g} points of damage (health {s["health"]:g})'


@check('eat')
def t_eat():
    home()
    rcon(f'effect {NAME} 17 20 120')
    for _ in range(40):
        s = wait(10)
        if s['food'] <= 12:
            break
    rcon(f'effect {NAME} clear')
    s0 = wait(5)
    assert s0['food'] <= 14, s0['food']
    give('minecraft:bread', 2)
    hold_item('minecraft:bread')
    r = agent('use')
    assert r['ok'] and r['food'] > s0['food'] and count(r, 'minecraft:bread') == 1, (r['food'], s0['food'], r['inventory'])
    return f"hunger {s0['food']} -> {r['food']} on one bread, eaten in {r['ticks']} ticks"


@check('fight')
def t_fight():
    # A silverfish: a monster that bites back. (Animals are off on the test server, and the sun burns a zombie.)
    home()
    rcon(f'effect {NAME} 6 1 10')        # (whole again after the fall: the pack's silverfish come in sorts, some of them sore)
    wait(5)
    before = {e['id'] for e in agent('entities', range=16)['entities']}
    rcon('summon Silverfish 211.5 4 -1170.5')
    wait(5)
    foes = [e for e in agent('entities', range=16)['entities'] if e['id'] not in before and 'health' in e]
    assert foes, agent('entities', range=16)
    foe = foes[0]
    h0 = state()['health']
    hits, lowest = 0, h0
    for _ in range(80):
        e = [x for x in agent('entities', range=16)['entities'] if x['id'] == foe['id']]
        if not e:
            break
        r = agent('attack', entity=foe['id'])
        if r['ok']:
            hits += 1
        elif 'reach' in r['error']:
            agent('walk', to=e[0]['pos'][::2], range=1.5, ticks=40)
        s = wait(10 if r['ok'] else 2)
        if not s.get('ok'):
            break
        lowest = min(lowest, s['health'])
    s = state()
    assert s['alive'], 'the agent died'
    assert not [x for x in agent('entities', range=16)['entities'] if x['id'] == foe['id']], f'the {foe["type"]} lives after {hits} hits'
    return f"a {foe['type']} ({foe['health']:g} health) killed by hand in {hits} hits; the agent was bitten down to {lowest:g} from {h0:g}"


@check('sleep')
def t_sleep():
    build([blk(212, 4, -1176, 'minecraft:bed', 0), blk(212, 4, -1175, 'minecraft:bed', 8)])
    home((210.5, 4, -1175.5))
    day = agent('use', at=[212, 4, -1175])
    assert not day.get('sleeping'), day
    cycle = rcon('gamerule doDaylightCycle').split('=')[-1].strip()   # (off on the test server: the sun stands still)
    rcon('gamerule doDaylightCycle true')
    rcon('time set 13000')
    wait(5)
    r = agent('use', at=[212, 4, -1175])
    assert r['sleeping'], (r, state()['heard'][-2:])
    s = wait(130)
    rcon(f'gamerule doDaylightCycle {cycle}')
    assert not s['sleeping'] and s.get('time', 99999) < 2000, (s['sleeping'], s.get('time'))
    return f"refused by day; at night in bed, and woke at time {s.get('time')} (the night skipped: the agent's sleep counts)"


@check('death')
def t_death():
    home()
    give('minecraft:cobblestone', 3)
    home((208.5, 60, -1172.5))
    cut = wait(80)
    s = state()
    assert not cut['ok'] and cut['error'] == 'died' and not s['alive'], (cut, s['health'])
    refused = agent('walk', to=[210.5, -1172.5])
    assert not refused['ok'], refused
    r = agent('respawn')
    assert r['alive'] and r['health'] == 20, r
    kept = count(r, 'minecraft:cobblestone')
    return f"fell 56 blocks and died (\"{s['heard'][-1]}\"); orders refused while dead; respawned at {r['pos']} with health 20, {'its things kept' if kept else 'its things dropped where it died'}"


@check('persist')
def t_persist():
    home((206.5, 4, -1178.5))
    give('minecraft:stick', 7)
    before = state()
    agent('despawn')
    time.sleep(1)
    assert NAME not in rcon('list')
    r = agent('spawn')
    rcon(f'gamemode 0 {NAME}')
    assert r['pos'] == before['pos'] and count(r, 'minecraft:stick') == count(before, 'minecraft:stick') >= 7, (r['pos'], before['pos'])
    return f"left and came back at {r['pos']} with its inventory (playerdata under its own id)"


def main():
    want = set(sys.argv[1:])
    setup()
    for fn in CHECKS:
        if want and fn.check not in want:
            continue
        try:
            results.append((fn.check, True, fn()))
        except AssertionError as e:
            results.append((fn.check, False, str(e)[:600]))
        except Exception as e:
            results.append((fn.check, False, f'{type(e).__name__}: {e}'[:600]))
        ok = results[-1][1]
        print(f"{'PASS' if ok else 'FAIL'}  {results[-1][0]:8} {results[-1][2]}", flush=True)
    rcon('difficulty 0')
    rcon('time set 1000')
    bad = [r for r in results if not r[1]]
    print(f'\n{len(results) - len(bad)} of {len(results)} passed')
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
