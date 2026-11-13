#!/usr/bin/env python3
"""agentd: the agents' ears and mind.

Players ask things of the agents in the game's chat ("Ada, get some iron"). The mod keeps what was asked; this
listens for it and hands each ask to a headless Claude Code session, which plans and gives the agents their orders
through the mod's MCP server, and answers in chat as the agent. One session per agent asked (and one for asks of
"agents" at large), so two agents can be at two tasks at once; a session is taken up again for the next ask, so
"no, the other chest" is understood.

    brain/agentd.py                      # the server on 127.0.0.1:25620
    brain/agentd.py --port 25621 --model sonnet

While a session works: a new line to the same agent interrupts it (the agent goes on with its order; the planner
reads the line and decides), and "Ada, stop" ends the task and the agent's order.

Needs only python3 and the `claude` command, logged in. Logs and the world's notes are kept under brain/worlds/.
"""
import argparse, json, os, re, signal, subprocess, sys, threading, time, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
STOP = re.compile(r"^\s*(stop|cancel|halt|abort|never ?mind|enough)\b[\s.!]*$", re.I)


def log(*a):
    print(time.strftime('%H:%M:%S'), *a, flush=True)


class Api:
    def __init__(self, host, port, token):
        self.base, self.token = f'http://{host}:{port}', token

    def call(self, path, timeout=30, **body):
        req = urllib.request.Request(f'{self.base}/{path}', data=json.dumps(body).encode(), headers={'Content-Type': 'application/json'})
        if self.token:
            req.add_header('Authorization', f'Bearer {self.token}')
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode())

    def quiet(self, path, **body):
        try:
            return self.call(path, **body)
        except Exception as e:
            return {'ok': False, 'error': str(e)}


class Worker(threading.Thread):
    """One planner: an agent's, or the one for asks of the agents at large. Takes asks one after another."""

    def __init__(self, daemon, key):
        super().__init__(daemon=True, name=f'worker-{key}')
        self.d, self.key = daemon, key
        self.asks, self.cv = [], threading.Condition()
        self.proc, self.current, self.interrupted, self.stopped = None, None, False, False
        self.agents = set() if key == '*' else {key}     # the agents this planner has given orders to
        self.logf = open(os.path.join(daemon.dir, 'logs', f"{'team' if key == '*' else key}.log"), 'a')

    # ---- from the listener's thread
    def give(self, ask):
        with self.cv:
            self.asks.append(ask)
            if self.proc is not None:
                # At work: the session is cut short and taken up again with the new line (the agent's order goes on).
                self.interrupted = True
                self.kill()
            self.cv.notify()

    def stop(self, ask):
        with self.cv:
            was = self.current
            self.asks.clear()
            self.stopped = True
            self.kill()
        if was is None:
            self.stopped = False
        for a in sorted(self.agents):
            self.d.api.quiet('stop', name=a)
        who = next(iter(self.agents), None) if self.key != '*' else None
        text = 'Stopped.' if was else 'Nothing to stop.'
        if who and self.d.api.quiet('chat', name=who, text=text).get('ok'):
            return
        self.d.api.quiet('say', text=text, player=ask.get('from'))

    def kill(self):
        p = self.proc
        if p is not None and p.poll() is None:
            try:
                p.send_signal(signal.SIGTERM)
            except Exception:
                pass

    def busy(self):
        return self.current is not None

    # ---- its own thread
    def run(self):
        while True:
            with self.cv:
                while not self.asks:
                    self.cv.wait()
                batch, self.asks = self.asks, []
                self.current = batch[-1]
                cut, self.interrupted = self.interrupted, False
            try:
                self.work(batch, cut)
            except Exception as e:
                log(f'[{self.key}] error: {e!r}')
                self.d.api.quiet('say', text=f"the planner failed: {str(e)[:120]}", player=batch[-1].get('from'))
            with self.cv:
                if not self.asks:
                    self.current = None

    def prompt(self, batch, cut, fresh):
        lines = []
        if cut:
            lines.append('(You were interrupted in the middle of the task above by a new line from the player. Your agents are still at the orders '
                         'you last gave them: look in with `state` or `wait`. Read the line, decide whether it changes the task, and carry on.)')
        for a in batch:
            whom = 'the agents (any of them: you choose who does it)' if a['to'] == '*' else a['to']
            where = f" {a['from']} stood at {a['at']}" + (f" in dimension {a['dimension']}" if a.get('dimension') else '') + ' when asking.' if a.get('at') else ''
            look = a.get('looking')
            # (What their eye rested on as they spoke: what "this chest", "that tree", "here" mean.)
            if look:
                where += f" They were looking at {look.get('label') or look.get('id')} ({look.get('id')}) at {look['at']}" + (f", {look['distance']} blocks from their eye." if look.get('distance') is not None else '.')
            lines.append(f"[game chat] {a['from']} said to {whom}: \"{a['text']}\".{where}")
        if self.key == '*':
            others = {k: w.current for k, w in self.d.workers.items() if k != '*' and w.busy()}
            if others:
                lines.append('Agents at tasks of their own, not to be given orders: ' + '; '.join(f"{k} ({v['from']}: \"{v['text'][:60]}\")" for k, v in others.items()) + '.')
        else:
            lines.append(f'Your agent is {self.key}: give orders to {self.key} only (spawn it if it is not in the world).')
        if fresh:
            notes = self.d.notes()
            lines.append('NOTES.md (what earlier tasks wrote down about this world):\n' + (notes.strip() or '(nothing yet)'))
        return '\n'.join(lines)

    def work(self, batch, cut):
        d = self.d
        s = d.state['sessions'].get(self.key, {})
        resume = s.get('id') if s and time.time() - s.get('last', 0) < d.args.forget and s.get('tasks', 0) < d.args.tasks else None
        prompt = self.prompt(batch, cut, fresh=resume is None)
        cmd = [d.args.claude, '-p', prompt, '--output-format', 'stream-json', '--verbose',
               '--mcp-config', d.mcp, '--strict-mcp-config', '--setting-sources', 'project',
               # (The agents' tools, and its notes: nothing else of this machine. What a player types reaches the planner.)
               '--tools', 'Read,Write,Edit', '--allowedTools', 'mcp__gtnh', 'Read(./NOTES.md)', 'Edit(./NOTES.md)', '--permission-mode', 'dontAsk',
               '--append-system-prompt', d.playbook]
        if resume:
            cmd += ['--resume', resume]
        if d.args.model:
            cmd += ['--model', d.args.model]
        if d.args.budget:
            cmd += ['--max-budget-usd', str(d.args.budget)]
        log(f"[{self.key}] {'resuming' if resume else 'new session'}: {batch[-1]['from']}: {batch[-1]['text'][:100]}")
        self.logf.write(f"\n==== {time.strftime('%F %T')} {'resume ' + resume if resume else 'new'}\n{prompt}\n")
        self.logf.flush()
        t0 = time.time()
        with self.cv:
            if self.asks:        # (another line came while this one was being made ready: both taken in the next round)
                self.asks = batch + self.asks
                return
            # (A tool call may wait five minutes for a long order: fewer turns spent asking "is it over yet".)
            env = dict(os.environ, MCP_TOOL_TIMEOUT='330000', MCP_TIMEOUT='30000')
            self.proc = subprocess.Popen(cmd, cwd=d.dir, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, start_new_session=True)
        timer = threading.Timer(d.args.timeout, self.kill)
        timer.start()
        sid, result, calls = resume, None, 0
        try:
            for line in self.proc.stdout:
                line = line.strip()
                if not line:
                    continue
                try:
                    ev = json.loads(line)
                except ValueError:
                    self.logf.write(line + '\n')
                    continue
                sid = ev.get('session_id') or sid
                if ev.get('type') == 'system' and ev.get('subtype') == 'init':
                    self.logf.write(f"  (model {ev.get('model')}, {len(ev.get('tools', []))} tools)\n")
                if ev.get('type') == 'assistant':
                    for c in ev.get('message', {}).get('content', []):
                        if c.get('type') == 'text' and c.get('text', '').strip():
                            self.logf.write(f"  says: {c['text'].strip()}\n")
                        elif c.get('type') == 'tool_use':
                            calls += 1
                            inp = c.get('input') or {}
                            if isinstance(inp.get('name'), str) and c.get('name', '').startswith('mcp__gtnh__'):
                                self.agents.add(inp['name'])
                            self.logf.write(f"  -> {c.get('name', '').replace('mcp__gtnh__', '')} {json.dumps(inp)[:400]}\n")
                elif ev.get('type') == 'user':
                    for c in ev.get('message', {}).get('content', []) if isinstance(ev.get('message', {}).get('content'), list) else []:
                        if c.get('type') == 'tool_result':
                            body = c.get('content')
                            text = ' '.join(x.get('text', '') for x in body if isinstance(x, dict)) if isinstance(body, list) else str(body)
                            self.logf.write(f"  <- {text[:500]}\n")
                elif ev.get('type') == 'result':
                    result = ev
                self.logf.flush()
        finally:
            timer.cancel()
            code = self.proc.wait()
            with self.cv:
                self.proc = None
        took = time.time() - t0
        if sid:
            d.state['sessions'][self.key] = {'id': sid, 'last': time.time(), 'tasks': (s.get('tasks', 0) + 1) if resume else 1}
            d.save()
        with self.cv:
            cut_now = self.interrupted or bool(self.asks)
            halted, self.stopped = self.stopped, False
        if result is not None and not result.get('is_error'):
            cost = result.get('total_cost_usd')
            log(f"[{self.key}] done in {took:.0f} s, {calls} orders" + (f", ${cost:.2f}" if cost else '') + f": {str(result.get('result', ''))[:160]}")
            self.logf.write(f"==== done in {took:.0f} s, {calls} orders, cost {cost}\n")
        elif halted:
            log(f'[{self.key}] stopped after {took:.0f} s at the player\'s word')
            self.logf.write('==== stopped at the player\'s word\n')
        elif cut_now:
            log(f'[{self.key}] cut short after {took:.0f} s by a new line')
        else:
            why = (result or {}).get('subtype') or (result or {}).get('result') or (f'ran over {d.args.timeout} s' if took >= d.args.timeout - 1 else f'exit {code}')
            log(f'[{self.key}] ended badly after {took:.0f} s: {why}')
            self.logf.write(f'==== ended badly: {why}\n')
            d.api.quiet('say', text=f"{'the planner' if self.key == '*' else self.key + chr(39) + 's planner'} stopped before it was done ({str(why)[:80]}). Ask again to go on.",
                        player=batch[-1].get('from'))
        self.logf.flush()


class Daemon:
    def __init__(self, args):
        self.args = args
        self.api = Api(args.host, args.port, args.token)
        self.dir = os.path.abspath(args.dir or os.path.join(HERE, 'worlds', f'{args.host}-{args.port}'))
        os.makedirs(os.path.join(self.dir, 'logs'), exist_ok=True)
        self.playbook = open(os.path.join(HERE, 'PLAYBOOK.md')).read() + (
            "\n## This connection\n\nA tool call here may wait up to 300 seconds: give long orders (gather, explore, smelt with stay, a queue) "
            "\"wait\": 300, and go on with `wait` or `next` at 300, rather than many short waits.\n")
        self.mcp = os.path.join(self.dir, 'mcp.json')
        server = {'type': 'http', 'url': f'{self.api.base}/mcp'}
        if args.token:
            server['headers'] = {'Authorization': f'Bearer {args.token}'}
        json.dump({'mcpServers': {'gtnh': server}}, open(self.mcp, 'w'))
        if not os.path.exists(os.path.join(self.dir, 'NOTES.md')):
            open(os.path.join(self.dir, 'NOTES.md'), 'w').write('# Notes on this world\n\n')
        self.statef = os.path.join(self.dir, 'state.json')
        self.state = json.load(open(self.statef)) if os.path.exists(self.statef) else {}
        self.state.setdefault('sessions', {})
        self.workers, self.lock = {}, threading.Lock()

    def notes(self):
        try:
            return open(os.path.join(self.dir, 'NOTES.md')).read()[:12000]
        except OSError:
            return ''

    def save(self):
        with self.lock:
            json.dump(self.state, open(self.statef + '.tmp', 'w'))
            os.replace(self.statef + '.tmp', self.statef)

    def worker(self, key):
        if key not in self.workers:
            self.workers[key] = Worker(self, key)
            self.workers[key].start()
        return self.workers[key]

    def dispatch(self, ask):
        w = self.worker(ask['to'])
        if STOP.match(ask['text']):
            log(f"[{ask['to']}] {ask['from']}: stop")
            targets = [w] if ask['to'] != '*' else list(self.workers.values())
            for t in targets:
                t.stop(ask)
            return
        w.give(ask)

    def run(self):
        after = self.state.get('after')
        log(f'listening on {self.api.base} (world dir {self.dir}' + (f', model {self.args.model}' if self.args.model else '') + ')')
        down = False
        while True:
            try:
                r = self.api.call('inbox', timeout=60, **({'after': after, 'wait': 25} if after is not None else {'wait': 0}))
                if down:
                    log('the server is back')
                down = False
            except Exception as e:
                if not down:
                    log(f'the server does not answer ({e}); waiting for it')
                down = True
                time.sleep(5)
                continue
            if not r.get('ok'):
                log(f'inbox: {r}')
                time.sleep(5)
                continue
            for ask in r.get('asks', []):
                if after is not None:
                    self.dispatch(ask)
                after = ask['seq']
            if after is None:
                after = r.get('seq', 0)
            if self.state.get('after') != after:
                self.state['after'] = after
                self.save()


def main():
    ap = argparse.ArgumentParser(description="Listen for what players ask of the agents in chat, and have Claude Code do it.")
    ap.add_argument('--host', default='127.0.0.1')
    ap.add_argument('--port', type=int, default=25620, help="the mod's control port (config/gtnhagents.cfg)")
    ap.add_argument('--token', default=os.environ.get('GTNH_AGENTS_TOKEN', ''), help='the control API token, if one is set')
    ap.add_argument('--model', default=os.environ.get('GTNH_AGENTS_MODEL', ''), help="the planner's model (claude's default unless given: sonnet, opus, …)")
    ap.add_argument('--claude', default='claude', help='the claude command')
    ap.add_argument('--dir', default='', help="where this world's notes, sessions and logs are kept (brain/worlds/<host>-<port> unless given)")
    ap.add_argument('--timeout', type=int, default=3600, help='seconds one ask may take before its planner is ended (3600)')
    ap.add_argument('--forget', type=int, default=3600, help='seconds of quiet after which an agent\'s planner starts a new session (3600)')
    ap.add_argument('--tasks', type=int, default=12, help='asks after which a session is started anew, to keep it short (12)')
    ap.add_argument('--budget', type=float, default=0, help='a limit in dollars for one ask, passed to claude (none unless given)')
    args = ap.parse_args()
    try:
        Daemon(args).run()
    except KeyboardInterrupt:
        pass


if __name__ == '__main__':
    main()
