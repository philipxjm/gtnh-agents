#!/usr/bin/env python3
"""The control API as an MCP server: what a planner's client says to /mcp, and what it gets back.

Raw JSON-RPC over HTTP, so the test is of the protocol and not of a client library. (Claude Code itself is the other
test: `claude mcp add --transport http gtnh-agents http://127.0.0.1:25620/mcp`.)
"""
import json
import sys
import urllib.error
import urllib.request

import spike
from spike import home, rcon

URL = 'http://127.0.0.1:25620/mcp'
CHECKS = []
N = [0]


def http(body=None, method='POST', headers=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(URL, data, {'Content-Type': 'application/json', 'Accept': 'application/json, text/event-stream', **(headers or {})}, method=method)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


def rpc(method, params=None):
    N[0] += 1
    msg = {'jsonrpc': '2.0', 'id': N[0], 'method': method}
    if params is not None:
        msg['params'] = params
    code, text = http(msg)
    assert code == 200, (code, text)
    r = json.loads(text)
    assert r['jsonrpc'] == '2.0' and r['id'] == N[0], r
    return r


def call(tool, **args):
    r = rpc('tools/call', {'name': tool, 'arguments': args})['result']
    assert r['content'][0]['type'] == 'text', r
    return r['isError'], json.loads(r['content'][0]['text'])


def check(name):
    def wrap(fn):
        fn.check = name
        CHECKS.append(fn)
        return fn
    return wrap


@check('hello')
def t_hello():
    r = rpc('initialize', {'protocolVersion': '2025-03-26', 'capabilities': {}, 'clientInfo': {'name': 'test', 'version': '0'}})['result']
    assert r['protocolVersion'] == '2025-03-26' and 'tools' in r['capabilities'] and r['serverInfo']['name'] == 'gtnh-agents', r
    assert 'goto' in r['instructions'], r
    new = rpc('initialize', {'protocolVersion': '2099-01-01', 'capabilities': {}, 'clientInfo': {'name': 'test', 'version': '0'}})['result']
    assert new['protocolVersion'] == '2025-06-18', new          # a version not known: the newest that is
    code, text = http({'jsonrpc': '2.0', 'method': 'notifications/initialized'})
    assert code == 202 and text == '', (code, text)
    assert rpc('ping')['result'] == {}
    assert http(method='GET')[0] == 405
    gone = rpc('resources/list')
    assert gone['error']['code'] == -32601, gone
    code, text = http({'jsonrpc': '2.0', 'id': 1, 'method': 'ping'}, headers={'Origin': 'https://evil.example'})
    assert code == 403, (code, text)
    assert http({'jsonrpc': '2.0', 'id': 1, 'method': 'ping'}, headers={'Origin': 'http://localhost:3000'})[0] == 200
    code, text = http([{'jsonrpc': '2.0', 'id': 'a', 'method': 'ping'}, {'jsonrpc': '2.0', 'method': 'notifications/initialized'}, {'jsonrpc': '2.0', 'id': 'b', 'method': 'nope'}])
    both = json.loads(text)
    assert code == 200 and [m['id'] for m in both] == ['a', 'b'] and 'error' in both[1], both
    return f"initialize ({r['serverInfo']['version']}), a notification (202), ping, GET refused, a foreign origin refused, a batch"


@check('tools')
def t_tools():
    tools = rpc('tools/list')['result']['tools']
    names = [t['name'] for t in tools]
    want = 'agents spawn despawn state block ground entities goto walk hold dig find equip break collect place gather eat queue next fetch stow store recipes craft tend smelt mend inbox players base follow items give explore quests use look select click close attack interact drop wake chat respawn stop wait cast portal through'.split()
    assert sorted(names) == sorted(want), sorted(set(names) ^ set(want))
    for t in tools:
        s = t['inputSchema']
        assert s['type'] == 'object' and len(t['description']) > 8, t
        assert t['name'] in ('agents', 'next', 'recipes', 'inbox', 'players', 'items') or s['required'][0] == 'name', t
        for k, p in s['properties'].items():
            assert p['type'] in ('string', 'number', 'integer', 'boolean', 'array') and 'description' in p, (t['name'], k, p)
    return f'{len(tools)} tools, each with a schema'


@check('inbox')
def t_inbox():
    bad, first = call('inbox', wait=0)
    told = spike.post(25620, '/tell', {'to': spike.NAME.lower(), 'text': 'bring me a stick', 'from': 'Tester', 'at': [208, 4, -1172]})
    team = spike.post(25620, '/tell', {'to': '*', 'text': 'who is free?', 'from': 'Tester'})
    bad2, got = call('inbox', after=first['seq'], wait=5)
    none = spike.post(25620, '/tell', {'to': 'Nobody', 'text': 'x'})
    asks = got['asks']
    assert not bad and not bad2 and told['ok'] and len(asks) == 2, (first, got)
    assert asks[0]['to'] == spike.NAME and asks[0]['from'] == 'Tester' and asks[0]['text'] == 'bring me a stick' and asks[0]['at'] == [208.0, 4.0, -1172.0] and asks[1]['to'] == '*', asks
    assert not none['ok'] and 'agent' in none['error'], none
    bad3, after = call('inbox', after=got['seq'], wait=0)
    assert not after['asks'], after
    return f"two asks told from outside, read by the planner in order (to {asks[0]['to']}, to the agents at large), not read twice; an ask of nobody refused"


@check('calls')
def t_calls():
    bad, s = call('state', name=spike.NAME)
    assert not bad and s['ok'] and s['alive'] and len(s['pos']) == 3, s
    bad, b = call('block', name=spike.NAME, at=[208, 3, -1172])
    assert not bad and b['id'] == 'minecraft:stone', b
    bad, no = call('block', name=spike.NAME)
    assert bad and not no['ok'] and 'at must be 3 numbers' in no['error'], no
    bad, who = call('state', name='Nobody')
    assert bad and 'Nobody' in who['error'], who
    r = rpc('tools/call', {'name': 'fly', 'arguments': {}})
    assert r['error']['code'] == -32602, r
    bad, far = call('dig', name=spike.NAME, at=[230, 3, -1172])
    assert bad and 'reach' in far['error'], far
    return f"state, block, and four refusals in words (\"{no['error']}\", \"{who['error']}\", \"{far['error'][:40]}...\")"


@check('long')
def t_long():
    # An order that outlasts the wait answers that it is running; 'wait' takes it up; 'stop' ends it.
    home()
    bad, idle = call('wait', name=spike.NAME, wait=1)
    assert not bad and idle['ok'], idle
    bad, r = call('goto', name=spike.NAME, to=[258.5, 4, -1172.5], wait=1)
    assert not bad and r['running'] == 'goto' and 15 <= r['ticks'] <= 40, r
    bad, busy = call('dig', name=spike.NAME, at=[208, 3, -1172])
    assert bad and 'busy' in busy['error'], busy
    bad, again = call('wait', name=spike.NAME, wait=2)
    assert not bad and again['running'] == 'goto' and again['pos'][0] > r['pos'][0], again
    bad, done = call('wait', name=spike.NAME, wait=60)
    assert not bad and done['arrived'] and abs(done['pos'][0] - 258.5) < 0.6, done
    bad, same = call('wait', name=spike.NAME, wait=1)
    assert same == done, same                                  # the answer of what was last done, asked for again
    bad, r = call('goto', name=spike.NAME, to=[208.5, 4, -1172.5], wait=1)
    assert r['running'] == 'goto', r
    bad, stopped = call('stop', name=spike.NAME)
    assert not bad, stopped
    bad, cut = call('wait', name=spike.NAME, wait=5)
    assert bad and cut['error'] == 'stopped', cut
    assert abs(spike.state()['pos'][0] - 208.5) > 20
    return f"a walk of 50 blocks: running after 1 s ({r['ticks']} ticks), waited on to its end ({done['ticks']} ticks); another stopped part way"


def main():
    want = set(sys.argv[1:])
    spike.setup()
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
        print(f"{'PASS' if results[-1][1] else 'FAIL'}  {results[-1][0]:6} {results[-1][2]}", flush=True)
    spike.agent('stop')
    home()
    rcon('difficulty 0')
    bad = [r for r in results if not r[1]]
    print(f'\n{len(results) - len(bad)} of {len(results)} passed')
    sys.exit(1 if bad else 0)


if __name__ == '__main__':
    main()
