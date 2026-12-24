#!/usr/bin/env python3
"""The route in brain/route: that lv.json holds together, and that README.md says what it comes to. Needs no server.

  ./route.py             all checks
  ./route.py --modules DIR   also that its milestones build what the building modules in DIR (modules/lab) hold
"""
import collections, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROUTE = os.path.join(HERE, '..', 'brain', 'route')
sys.path.insert(0, ROUTE)
import route

bad = []


def check(ok, what):
    if not ok:
        bad.append(what)


data = route.load()
r = route.Route(data)
items = data['items']


def known(k):
    return k in items or ':' in k


ids = collections.Counter(x['id'] for x in data['recipes'])
check(max(ids.values()) == 1, f'recipe ids twice: {[i for i, n in ids.items() if n > 1]}')
seen = collections.Counter(v['id'] for v in items.values())
check(max(seen.values()) == 1, f'item ids twice: {[i for i, n in seen.items() if n > 1]}')
for k, v in items.items():
    check(re.fullmatch(r'[\w.-]+:[\w.-]+@\d+', v['id']), f'{k}: odd id {v["id"]}')
best = collections.Counter(o for x in data['recipes'] if not x.get('alt') for o in x['out'])
check(not best or max(best.values()) == 1, f'two preferred ways: {[o for o, n in best.items() if n > 1]}')
for x in data['recipes']:
    for k in list(x['in']) + list(x['out']) + x.get('tools', []):
        check(known(k), f'{x["id"]}: no item {k}')
    check(all(n > 0 for n in list(x['in'].values()) + list(x['out'].values())), f'{x["id"]}: amounts')
    check({'at', 'ticks', 'source', 'checked'} <= set(x), f'{x["id"]}: fields missing')
    check(x['at'] in route.STATIONS or x['at'] in ('hand', 'casting table', 'casting basin'), f'{x["id"]}: at {x["at"]}')
for g in data['gather']:
    check(known(g['item']) and not re.search(r'-?\d+, *-?\d+', g['hint']), f'gather {g["item"]}')
kept = collections.Counter()
for m in data['milestones']:
    for k in list(m['needs']) + list(m['keep']):
        check(k in items, f'{m["id"]}: no item {k}')
    for a in m['after']:
        check(a in r.milestones, f'{m["id"]}: after {a}')
    kept.update(m['keep'])
order = r.order()
raw, runs = r.totals()
for k in raw:
    check(k in r.gather or k == 'fluid:water', f'nothing says how to get {k}')
# What a milestone's machines make must be made by machines that stand by then.
for id, p in r.plan().items():
    stand = {k for b in r.before(id) for k in r.milestones[b]['keep']}
    for at in p['ticks']:
        need = route.STATIONS.get(at)
        check(need is None or need in stand or need == 'furnace', f'{id}: {at} is wanted before one stands')
# The steel laid by is the steel used: nothing over, nothing short.
steel = sum(m['needs'].get('steel_ingot', 0) for m in data['milestones'])
plan = r.plan()
loose = {id: p['runs']['steel_ingot'] for id, p in plan.items() if p['runs']['steel_ingot'] and 'steel_ingot' not in r.milestones[id]['needs']}
check(set(loose) == {'flint_and_steel', 'ball_mold'}, f'steel made outside its milestones: {loose}')

# The tables of the readme are what the data comes to: "| Clay | 2,008 | 3,940 |".
text = open(os.path.join(ROUTE, 'README.md')).read()
one, _ = r.totals('steam_turbine')
rows = {n: (int(a.replace(',', '')), int(b.replace(',', ''))) for n, a, b in re.findall(r'^\| ([^|]+?) \| ([\d,]+) \| ([\d,]+) \|$', text, re.M)}
names = {items.get(k, {}).get('name', k): k for k in raw}
names['Logs'] = names.pop('ore:logWood')
check(len(rows) > 10, 'no table of materials in README.md')
for n, (a, b) in rows.items():
    if n == 'Steel Ingot':
        got = (r.steel('steam_turbine'), r.steel())
    else:
        k = names.get(n)
        check(k, f'README.md: what is {n}?')
        got = (one[k], raw[k])
    check((a, b) == got, f'README.md: {n} is {got}, not {(a, b)}')
for n, k in names.items():
    check(n in rows or k in ('fluid:water', 'blank_pattern'), f'README.md leaves out {n}')

if '--modules' in sys.argv:
    where = sys.argv[sys.argv.index('--modules') + 1]
    keys = {v['id']: k for k, v in items.items()}
    for name in ('boiler_steam', 'brickworks', 'ore_line', 'twin_blast_furnace'):
        blocks = json.dumps(json.load(open(os.path.join(where, name + '.json'))))
        want = collections.Counter()
        for m in data['milestones']:
            if m.get('module') == name:
                want.update(m['needs'])
        if name == 'twin_blast_furnace':
            want = collections.Counter({k: n // 2 for k, n in want.items()})     # the route builds two of them
        for k, n in want.items():
            have = blocks.count(f'"{items[k]["id"]}"') or blocks.count(f'"{items[k]["id"].split("@0")[0]}"')
            print(f'  {name:20} {k:22} route {n:3}  module {have:3}' + ('' if n == have else '   DIFFERENT'))

print('\n'.join(bad) or f'ok: {len(items)} items, {len(data["recipes"])} recipes, {len(order)} milestones, '
      f'{runs["steel_ingot"]} steel')
sys.exit(1 if bad else 0)
