#!/usr/bin/env python3
"""Finding the way over real ground: one agent on the test server with a generated world (~/fun/gtnh-minetest),
sent to points round the compass and home again. No props: hills, trees, water and holes as the world has them.

  ./terrain.py [distance] [legs]     (120 blocks and 8 legs unless said)
"""
import json, math, os, subprocess, sys, time, urllib.request

SERVER = os.path.expanduser('~/fun/gtnh-minetest')
PORT, NAME = 25621, 'Ada'


def agent(path, **body):
    body.setdefault('name', NAME)
    req = urllib.request.Request(f'http://127.0.0.1:{PORT}/{path}', json.dumps(body).encode(), {'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, timeout=2000) as r:
        return json.loads(r.read())


def rcon(cmd):
    out = subprocess.run([f'{SERVER}/rcon.py', cmd], capture_output=True, text=True).stdout.strip()
    time.sleep(0.3)
    return out


def main():
    dist = float(sys.argv[1]) if len(sys.argv) > 1 else 120
    legs = int(sys.argv[2]) if len(sys.argv) > 2 else 8
    if NAME not in [a['name'] for a in agent('agents')['agents']]:
        assert agent('spawn')['ok']
    rcon(f'gamemode 0 {NAME}')
    rcon(f'effect {NAME} clear')
    agent('stop')
    s = agent('state')
    if not s['alive']:
        agent('respawn')
        s = agent('state')
    hx, hy, hz = s['pos']
    print(f'home {hx:.1f} {hy:.1f} {hz:.1f}', flush=True)
    bad = 0
    targets = [(hx + dist * math.sin(i * 2 * math.pi / legs), hz - dist * math.cos(i * 2 * math.pi / legs)) for i in range(legs)] + [(hx, hz)]
    for tx, tz in targets:
        s0 = agent('state')
        t0 = time.time()
        r = agent('goto', to=[round(tx, 1), round(tz, 1)], range=2, ticks=8000)
        s1 = agent('state')
        far = math.hypot(s0['pos'][0] - tx, s0['pos'][2] - tz)
        left = math.hypot(s1['pos'][0] - tx, s1['pos'][2] - tz)
        hurt = round(s0['health'] - s1['health'], 1)
        ok = r['ok'] and hurt <= 0
        bad += not ok
        print(f"{'PASS' if ok else 'FAIL'}  to {tx:.0f} {tz:.0f} ({far:.0f} off): {r['ticks']} ticks ({r['ticks'] / max(1, far - left):.1f} a block), {r['moves']} moves, "
              f"{r['searched']} places in {r['searches']} searches ({r['thought']} ticks of thought), {time.time() - t0:.0f} s, ends {s1['pos']}, hurt {hurt}" + ('' if r['ok'] else f"\n      {r['error']}"), flush=True)
        if not s1['alive']:
            agent('respawn')
    print(f'\n{len(targets) - bad} of {len(targets)} legs')
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
