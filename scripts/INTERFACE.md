# How a job is given to a routine, and what comes back

For whoever writes the scheduler. DRAFT 1 (2026-12-24): agreed on nothing yet, change requests welcome. What is
marked (planned) is not in the code yet.

- A **routine** is a Python file in `scripts/routines/`: one errand of one body, written as a script
  (`gather`, `craft`, `smelt`, `build`, ...). Changed on disk, the next start uses the new text; nothing restarts.
- A **run** is one start of a routine on one body.
- The **runner** (`python scripts/run.py serve`) is one process a server. It holds the bodies, runs all the routines
  side by side, and is the only one that starts them, so several planners and a scheduler can use it at once.
- The **board** (the mod's `job` / `jobs`) stays the one list of jobs.

## A job on the board

Two new fields besides goal, done, items, area, at, who, status, note (planned, in the mod):

    {"id": "j12", "goal": "32 logs at the hut", "status": "open",
     "routine": "gather", "args": {"what": "ore:logWood", "count": 32, "store": [184, 64, 377]}}

`job` also takes `expect`: the status the job must have now, or the order fails and changes nothing. Two that go for
one job cannot both get it: `job {"id": "j12", "who": "Ada", "expect": "open"}` (planned, in the mod).

## Starting a run

The runner listens on loopback, on the control port + 2 (25660 -> 25662), one JSON object a line. The first line is
`{"hello": 1}`. Then `{"id": <any>, "order": <name>, "args": {...}}`, answered by `{"id": <same>, "answer": {...}}` in
any order; events come between as `{"event": ..., ...}`. In Python `gtnh.Line` speaks it:

    runner = await Line.open(port=25662)
    r = await runner.order("start", body="Ada", routine="gather", args={...}, job="j12")
    # {"ok": true, "run": "r7"}       or {"ok": false, "error": "Ada is busy with r5 (craft)", "kind": "busy"}

| Order | Takes | Answers |
|---|---|---|
| `start` | `body`, `routine`, `args`, `job`? , `minutes`? (give up after; 60) | `run`, at once |
| `start` with only `job`, `body` | the routine and args are read from the board | the same |
| `wait` | `run`, `seconds`? | the run (below), when it is over or the time is up |
| `runs` | `body`?, `state`? | `runs`: those going and the last 200 over |
| `stop` | `run` or `body` | the run ends as `stopped` |
| `bodies` | | each body: `free`, its run, place, health, food, what it carries |
| `routines` | | each routine: what it does, its arguments, and why it would not load if it would not |

## What comes back

A run, as `wait` and `runs` tell it and as the event `run` brings it at each change of state:

    {"run": "r7", "routine": "gather", "body": "Ada", "job": "j12", "args": {...},
     "state": "failed", "kind": "missing", "why": "no more ore:logWood has been seen within 96 blocks",
     "lacks": {}, "result": {"got": 20}, "doing": "looking for ore:logWood", "seconds": 212.4}

| State | Means | The scheduler should |
|---|---|---|
| `running` | at it; `doing` says at what in words; `waiting` is set while it waits on purpose (a crop, a furnace) | nothing |
| `done` | what was asked is so; `result` says what came of it | go on |
| `failed` | the world stood in the way; `kind` says how, `why` in words, `result` what was got all the same | re-plan by `kind` |
| `stuck` | nothing moved for a minute (place, things carried, what it says it does), or the script itself broke (`kind`: `bug`) | ask an LLM; do not start it again unchanged |
| `stopped` | somebody called it off | nothing, or start it later |

| `kind` of a failure | Means | Helps |
|---|---|---|
| `missing` | things lacking to go on; `lacks`: {kind in the mod's words: how many} where it is known | jobs for those |
| `unseen` | nobody has seen any (more) of it within reach | a `scout` job |
| `unreachable` | seen, but no way there | another place |
| `tool` | the tool is worn out or too weak | mend it, bring another |
| `full` | no room: in the hands or in the chests | a chest, a `stow` |
| `died` | the body died | `respawn`, its things lie where it fell |
| `hungry` | too hungry to work and nothing to eat | food |
| `time` | the time given was up | more time, or another way |
| `busy` | the body was at something else | another body |
| `args` | the arguments made no sense | fix the job |
| `other` | none of these; read `why` | an LLM |

With a `job` given, the runner writes the board itself, so nobody else need: `taken` with the body's name at the
start, `done` at the end, `blocked` with "kind: why" as the note when it failed or is stuck, `open` again when stopped.

## The routines and their arguments

A kind of thing is written as everywhere in the mod (`minecraft:log@1`, `ore:logWood`, `~copper ore`, with `|`).
`store` is a place [x, y, z] with chests about it.

| Routine | Arguments | Result |
|---|---|---|
| `gather` | `what` (block), `count`, `want`? (item to count), `near`?, `scout`? (how far to go looking, 0: not), `store`? (put it there after) | `got` |
| `craft` | `what`, `count`, `store`? (take what is lacking, put the made thing back), `table`? | `made` |
| `smelt` | `what`, `count`, `store`?, `furnaces`? (place), `fuel`? | `made` |
| `haul` | `take`: [{what, count}], `from`, `to` | `moved` |
| `scout` | `what` (one kind or several), `far`, `heading`?, `pin`? | `found`: {kind: place} |
| `build` | `blocks`: [[x, y, z, kind], ...], or `box` + `kind` + `shape` | `placed`, `left` |
| `harvest` | `at`: [places], `ripe` (block with its meta), `want`, `count` | `got` |
| `rounds` | `orders`: the mod's own orders, one after another | `answers` |

## Rules

- A routine reaches the world only through the mod's orders, so it knows only what the agents have seen. The runner
  passes no `region`, `made` or commands on to scripts.
- One body, one run. A body no run holds is free, whatever an LLM does with it over MCP; the runner sees it is at an
  order of somebody else's and answers `busy`.
