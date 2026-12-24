#!/usr/bin/env python3
"""What the route in lv.json comes to: raw materials, machine time, steel, and the longest chain of milestones.

  ./route.py                     the whole route
  ./route.py lv_steam_turbine    what one item takes, from nothing
  ./route.py --until steam_turbine   the route up to one milestone

The times of machines are read from the recipes. The times of gathering ("seconds") and
of finding, walking and building ("overhead", minutes) are guesses, and two milestones at the same machine are not
seen to share it, so the chain compares plans and is no promise.
"""
import argparse, json, math, os
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
# Which standing thing runs the recipes of a machine, as recipes' "at" names it.
STATIONS = {'furnace': 'furnace', 'cauldron': 'cauldron', 'cokeoven': 'coke_oven_controller',
            'compressor': 'steam_compressor', 'macerator': 'steam_macerator', 'extractor': 'steam_extractor',
            'hammer': 'steam_forge_hammer', 'alloysmelter': 'steam_alloy_smelter',
            'primitiveblastfurnace': 'bbf_controller', 'smeltery': 'smeltery_controller',
            'casting table': 'casting_table', 'casting basin': 'casting_basin'}
BUCKET_BACK = {'concrete_bucket', 'brick_block', 'grout', 'firebrick_casing', 'paper'}   # crafts that give their buckets back


def load(path=None):
    with open(path or os.path.join(HERE, 'lv.json')) as f:
        return json.load(f)


class Route:
    def __init__(self, data):
        self.items = data['items']
        self.kinds = data.get('kinds', {})      # a kind any member of which will do: the member counted here
        self.recipes = data['recipes']
        self.milestones = {m['id']: m for m in data['milestones']}
        self.gather = {g['item']: g for g in data['gather']}
        self.make = {o: r for r in self.recipes if not r.get('alt') for o in r['out']}

    def expand(self, needs, stock=None):
        """What making `needs` takes: (raw things, runs by recipe id). `stock` is drawn on first and keeps what is
        left over, so give the same one again for the next lot."""
        stock = Counter() if stock is None else stock
        raw, runs = Counter(), Counter()

        def want(item, n, path):
            item = self.kinds.get(item, item)
            have = min(stock[item], n)
            stock[item] -= have
            n -= have
            if n <= 0:
                return
            if item in path:
                raise ValueError('goes round in a circle: ' + ' > '.join(path + (item,)))
            r = self.make.get(item)
            if not r:
                raw[item] += n
                return
            times = math.ceil(n / r['out'][item])
            runs[r['id']] += times
            for i, k in r['in'].items():
                if 'bucket' in i and r['id'] in BUCKET_BACK:
                    # The same few buckets go round: one filling a run, no new bucket.
                    if i == 'water_bucket':
                        raw['fluid:water'] += 1000 * times
                    elif i == 'concrete_bucket':
                        want(i, k * times, path + (item,))
                    continue
                want(i, k * times, path + (item,))
            for o, k in r['out'].items():
                stock[o] += k * times
            stock[item] -= n

        for i, n in needs.items():
            want(i, n, ())
        return raw, runs

    def order(self, until=None):
        """The milestones, each after what it waits for."""
        done, going = [], set()

        def visit(m):
            if m in done:
                return
            if m in going:
                raise ValueError(f'milestone {m} waits for itself')
            going.add(m)
            for a in self.milestones[m]['after']:
                visit(a)
            done.append(m)

        for m in [until] if until else self.milestones:
            visit(m)
        return done

    def plan(self, until=None):
        """Walk the milestones: by id, what each takes beyond the stock the ones before it laid by, and its time."""
        stock, standing, out, made = Counter(), Counter(), {}, {r['id']: r for r in self.recipes}
        for id in self.order(until):
            m = self.milestones[id]
            raw, runs = self.expand(m['needs'], stock)
            if m.get('stock'):
                stock.update(m['needs'])
            ticks = defaultdict(float)
            for r, n in runs.items():
                if made[r]['ticks']:
                    ticks[made[r]['at']] += made[r]['ticks'] * n
            before = self.before(id)
            machines = Counter()
            for b in before:
                machines.update(self.milestones[b].get('keep', {}))
            hands = sum(self.gather[i]['seconds'] * n for i, n in raw.items() if i in self.gather) / 60 / m['agents']
            waits = {at: t / 1200 / max(1, machines[STATIONS.get(at, at)]) for at, t in ticks.items()}
            slow = max(waits, key=waits.get) if waits else None
            out[id] = {'raw': raw, 'runs': runs, 'ticks': dict(ticks), 'gather_minutes': hands,
                       'wait_minutes': waits.get(slow, 0), 'wait_at': slow, 'minutes': m.get('overhead', 0) + max(hands, waits.get(slow, 0))}
        return out

    def before(self, id):
        seen, todo = set(), list(self.milestones[id]['after'])
        while todo:
            m = todo.pop()
            if m not in seen:
                seen.add(m)
                todo += self.milestones[m]['after']
        return seen

    def chain(self, until=None):
        """The longest chain: [(milestone, minutes, minutes since the start when it ends)]."""
        plan, end, via = self.plan(until), {}, {}
        for id in plan:
            last = max(self.milestones[id]['after'], key=lambda a: end[a], default=None)
            via[id] = last
            end[id] = plan[id]['minutes'] + (end[last] if last else 0)
        id, path = max(end, key=end.get), []
        while id:
            path.append((id, plan[id]['minutes'], end[id]))
            id = via[id]
        return path[::-1]

    def totals(self, until=None):
        raw, runs = Counter(), Counter()
        for p in self.plan(until).values():
            raw.update(p['raw'])
            runs.update(p['runs'])
        return raw, runs

    def steel(self, until=None):
        return self.totals(until)[1]['steel_ingot']


def main():
    a = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    a.add_argument('item', nargs='?')
    a.add_argument('--until', help='a milestone id')
    a = a.parse_args()
    r = Route(load())
    raw, runs = r.expand({a.item: 1}) if a.item else r.totals(a.until)
    print('Raw materials')
    for i, n in raw.most_common():
        print(f'  {n:7.0f}  {r.items.get(i, {}).get("name", i)}')
    print(f'Steel ingots: {runs["steel_ingot"]}')
    if a.item:
        return
    print('Milestones (minutes: the longer of gathering, a guess, and the slowest machine, with a guess for finding and building)')
    for id, p in r.plan(a.until).items():
        print(f'  {id:18} {p["minutes"]:6.0f}   gather {p["gather_minutes"]:.0f}, wait {p["wait_minutes"]:.0f} {p["wait_at"] or ""}')
    print('Longest chain')
    for id, m, end in r.chain(a.until):
        print(f'  {id:18} {m:6.0f}   ends at {end:.0f}')


if __name__ == '__main__':
    main()
