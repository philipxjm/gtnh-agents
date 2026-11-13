# GTNH Agents

A server-side mod for GT New Horizons (Minecraft 1.7.10): helper agents that are players in every way but the
account. An agent is a real `EntityPlayerMP` on a connection that leads nowhere. The server's own code moves it,
feeds it, hurts it and checks what it does; mods see a player. A planner (Claude Code) gives the orders.

Status: the body works and finds its way; the skills (find, explore, gather, break, place, craft by the server's
recipes, tend, smelt, store, give, mend, eat) make whole errands of one order; a planner (Claude Code) says what is
wanted and the mod sees to how. A player can ask for things in the game's chat ("Ada, go get some iron") and have
them done (see "Asking in chat"). With the mod eight agents went from bare hands to a running Bricked Blast
Furnace in a generated survival world (see "The Bricked Blast Furnace run").

## How it works

- **Joining** goes through `ServerConfigurationManager.initializeConnectionToPlayer`, so every mod's login
  handler runs. The profile is offline-style: the id is made from the name (`Agent:<name>`), so an agent keeps its
  playerdata (inventory, place, quests) between sessions.
- **The body** is ticked by the mod where a client's movement packets would tick it: keys in (forward, strafe, jump,
  sneak, sprint), the server's physics out. Nothing is teleported.
- **Acts** are a client's packets handed to the server's own handlers (dig, place, use, click a window, attack), so
  the server's rules and the mods' hooks apply. On top, the mod checks what a client's own code would: the arm's
  reach, a clear line of sight to the block's face, the ticks a block takes to break with what is in hand.
- **Orders** come over local HTTP (`config/gtnhagents.cfg`: 127.0.0.1:25620 by default). The mod's own log is
  `logs/gtnhagents.log`.

## Asking in chat

    brain/agentd.py                 # listens to the server on 127.0.0.1:25620; needs python3 and `claude`, logged in
    brain/agentd.py --port 25621 --model sonnet

Then, in the game:

    Ada, go get some iron                      (or "@Ada …", "Ada: …")
    Bea, find rubber trees and tell me where
    agents, set up a wheat farm by the lake    (whichever agents suit; "agents, spawn a helper called Cyd")
    Ada, stop

A line that begins with an agent's name is kept by the mod (`/inbox`); `agentd.py` hands it to a headless Claude
Code session, which looks the world over, plans, gives the agent its orders over MCP, and answers in chat as the
agent: a line when it starts, at the turns of a long task, and when it is done (things asked for are brought to
the asker and thrown at their feet). What it knows of the pack it looks up as it goes (`recipes`, `items`,
`quests`); what it learns of the world it writes in `brain/worlds/<server>/NOTES.md` for the next task.

- One session per agent, so two agents can be at two tasks at once; a session is taken up again for the next
  ask, so "no, the other chest" is understood. After an hour of quiet, or a dozen asks, it starts afresh from the
  notes.
- A new line to an agent at work interrupts its planner, not its hands: the agent goes on with its order while
  the planner reads the line and decides. "stop" ends the task and the order.
- `brain/PLAYBOOK.md` is what the planner is told: how a task goes, and what was learned of this pack. Edit it
  to change how the agents think.
- `config/gtnhagents.cfg`: `masters` (who may ask; anyone unless set), `rejoin` (the agents in the world when the
  server stops come back when it starts).
- `/tell {to, text, from, at}` puts an ask in the inbox from outside the game (another front end, a test);
  `/say {text, player}` says a line to players from the mod.
- The session has only the agents' tools and its one notes file (the only file it may read or write): no shell,
  no web, none of your own Claude Code settings, hooks or MCP servers. Whoever may ask in chat steers a planner on
  your machine and spends your tokens: set `masters` on a server that is not yours alone. `--budget` caps what one ask may cost; logs are under `brain/worlds/<server>/logs/`.

Without `agentd.py`: a Claude Code session with the MCP server added (below) can be asked to "watch the inbox
and do what players ask" (the `inbox` tool waits for the next line), with `brain/PLAYBOOK.md` given it to read.

## Hooking up Claude Code

The control port speaks the Model Context Protocol at `/mcp` (plain HTTP, JSON answers): each order below is a tool
of the same name, with what it does and takes written for a planner.

    claude mcp add --transport http gtnh-agents http://127.0.0.1:25620/mcp

and then, in Claude Code: "spawn an agent called Ada and walk it to the chest at 120 64 -30". With `token` set in
`config/gtnhagents.cfg`, every request must carry it (`--header "Authorization: Bearer <token>"`); set one whenever
anything but the planner can reach the port. Requests naming a foreign `Origin` (a web page) are refused.

An order that takes time answers when it is over, or after `wait` seconds (45 over MCP unless given; over plain HTTP
only when given) with `running`; `/wait` takes up the waiting and `/stop` ends the order.

## Orders

GET with a query or POST with JSON; every answer has `ok`, and `error` when not. All but the first two take `name`.

| | |
|---|---|
| `/agents` | who is on |
| `/spawn {name, dimension?, at?}` | join (where it left off, if it has been before) |
| `/despawn` | leave |
| `/state` | place, health, food, inventory, the open window, what it heard |
| `/block {at}`, `/entities {range}` | the world round it |
| `/hold {forward, strafe, jump, sneak, sprint, ticks}` | keys held for a time |
| `/walk {to:[x,z], range, sprint, ticks}` | a straight line, stopped at rest on the mark |
| `/goto {to:[x,y,z] or [x,z], range, maxFall, sprint, ticks}` | a way found and walked: round walls, up by jumps and ladders, down by drops that do not hurt (`maxFall`, 3 unless said), through water, through wooden doors and gates, never through lava, fire or cactus |
| `/goto {block:[x,y,z]}` | to where the block can be touched |
| `/look {at}` or `{yaw, pitch}` | |
| `/dig {at, ticks}` | break a block at the speed of what is in hand |
| `/use {at, side?}` | right click a block (place, open, sleep) |
| `/use {release?}` | use what is in hand (eat, draw a bow) |
| `/select {slot}` | the hotbar slot in hand |
| `/click {slot, button, mode}`, `/close` | the open window, as a mouse does (slot -999: outside) |
| `/attack {entity}`, `/interact {entity}` | |
| `/drop {stack?}`, `/wake`, `/respawn`, `/stop` | |
| `/wait {wait}` | the answer of what the agent is at, when it is over (or of what it did last) |
| `/chat {text}` | say it (a leading `/` runs a command as the agent) |

The skills: each a whole errand, the way to it found by the mod (the tool descriptions at `/mcp` say all each takes).

| | |
|---|---|
| `/find {what, radius, exposed?, y?}` | where the blocks of a kind are, the nearest first |
| `/explore {what, far, heading?}` | the same farther off than is loaded: walked outward in a widening square till some are found |
| `/items {like}` | things by what they are called: the kind ("mod:name@meta") every other order takes |
| `/quests {player?, like?, id?}` | the pack's quest book: what is open, what each quest wants, a quest's text |
| `/players`, `/inbox {after, wait}` | who is in the world; what players have asked of the agents in chat |
| `/give {to, what, count}` | carried things handed to a player: gone to, thrown at their feet |
| `/ground {at?, radius?}` | the lie of the land: a map of heights, with water and things made marked |
| `/gather {what, count, want?, near?, spare?}` | the nearest blocks of a kind gone to (through what is in the way), broken with the best tool carried, the drops picked up, till there is enough |
| `/break {at}`, `/collect {range, what?}` | one block broken and its drop picked up; items lying about picked up |
| `/place {what, at, from?, side?}` | a carried block put into a cell; where no face is in sight from the ground a scaffold is built of the dirt or cobblestone carried, and taken down again |
| `/equip {what}`, `/eat {what?}` | a carried thing brought to hand; eating till fed |
| `/recipes {what}` or `{of}` | what makes a thing (crafting, furnace, GregTech's machines), or what a thing is good for |
| `/craft {what, count, using?}` | made from what is carried: the way worked out through the things between, laid out by hand in the grid or at a crafting table |
| `/tend {at, take?, put?, then?}` | one visit to a chest, furnace, machine or table of parts: things taken out and put in by slot or by kind |
| `/smelt {what, count?, fuel?, stay?}` | what is carried shared between the furnaces near, each with the fuel for its share |
| `/use {at or on, with, times?, area?}` | a carried thing used on a block, on the nearest blocks of a kind (buckets filled at water sources), or on every block of a kind in a box (a field tilled, sown) |
| `/fetch`, `/stow`, `/store` | the chests about a place as a store: what the agents saw in them is remembered by all |
| `/mend {what?, with?}` | worn Tinkers tools mended at a Tool Station near |
| `/queue {orders:[…]}` | orders one after another as one task (`"anyway": true` to go on past one that fails) |
| `/next {after, wait}` | wait for any agent's task to end: for a planner with several agents at long tasks |

A kind is written `minecraft:log` (any sort), `minecraft:log@1`, `ore:logWood`, `~copper ore` (what is called so),
`any:food`, `any:fuel`, or several with `|` between.

## What an agent being a player means

- It counts for sleeping, mob spawning, chunk loading and the player list, and mobs hunt it.
- It dies like a player and stays dead until told to `/respawn`.
- A kick or a ban removes it. An account logging in under its name makes it leave, and it cannot join while that
  account is on.
- It is not checked against the whitelist or the player limit: whoever may reach the control port may add players.
  Keep the port on the loopback.

## Finding the way

`Terrain` reads each block as the boxes the game's own collision code gives for it (so a slab, a fence, a chest and a
mod's machine need no names), `Pathfinder` searches places a body can stand, float or cling (A*, a few milliseconds
of each tick, 40000 places at most; a search cut short by that or by chunks not loaded gives the part of the way
found, and the rest is searched from its end), and `Navigate` walks it with a player's keys, opening doors by hand
and searching again when the world is not as planned. An answer says how long it took (`ticks`), how much of that
was search (`thought`), and, when there is no way, the nearest place a body gets to.

Where no way goes on foot, `Burrow` searches over whole cells whose steps may break what is in the way (a tunnel, a
stair down to an ore, out of a hole into the open) or build a pillar under the feet of the dirt or cobblestone
carried. It never breaks what holds something (a chest, a machine), nor what wants a better tool than is carried
(an ore, a casing: broken so, it would be lost), nor glass, nor a block with lava against it.

## Building and testing

    ./deploy.sh              # build, install on ~/fun/gtnh-testserver29 (a flat world), restart it
    ./deploy.sh terrain      # the same on ~/fun/gtnh-minetest (a generated world; control port 25621)
    tests/spike.py           # the body: walk, dig, place, chest, craft, a GT machine, fall, eat, fight, sleep, die
    tests/path.py            # the way: walls, a one-wide lane, steps, slabs, drops, water, a ladder, doors, lava
    tests/terrain.py         # the way over real ground: round the compass and home (needs ./deploy.sh terrain)
    tests/skills.py          # the skills: gather, break through, build up, place, craft, tend, smelt, store, scaffold
    tests/mcp.py             # the MCP server: the handshake, the tools, refusals in words, a long order waited on, the inbox
    node tests/player.js     # a client that joins, asks in chat and prints what it hears and is given: for trying the brain
    node tests/seen.js       # what a real client sees of it; a kick; an account of its name

The tests need the factory harness mod on the test server (it builds their props) and, for `seen.js`, the Mineflayer
bot of `~/fun/gtnh-mineflayer`.

## The Bricked Blast Furnace run

The mod's proof: the Stone Age speedrun of `~/fun/gtnh-mineflayer` (`SPEEDRUN=bbf`: from nothing to a Bricked Blast
Furnace) done again with this mod, Claude Code planning over the control port and eight agents (Ada to Hal) doing.
On `~/fun/gtnh-minetest` (a generated world), 2026-11-12:

- Survival, Peaceful, `keepInventory` on, hunger real and fed from the wild gardens. Nothing given, nothing built
  for them, no protection: the harness only read machine states. One death (an agent suffocated in a wall).
- Flint picks at a Tinkers Tool Station, iron and coal and copper and tin from veins found by `find`, a hammer and
  the other GregTech tools, bronze by mortar and by hand, a Small Coal Boiler watered by bucket from a lake, a Steam
  Alloy Smelter (red alloy for the pistons), a Steam Compressor, 216 fireclay dust pressed and fired to firebricks,
  36 buckets of concrete, 36 firebrick casings, the furnace built 3 x 3 x 4 with the controller in its front.
- The controller went in 3 h 39 min after the start by the clock (restarts of the server for fixes to the mod, and
  the planner's own thinking, included), took iron and coal by an agent's hand, and made steel.
- The old run took 115.6 min with 23 Mineflayer bots, a script written for that one
  goal, and the harness keeping the bots alive. This one had no script: the planner's orders were of the kind
  "gather 40 of this ore near there", "craft 6 of these", "smelt that", "place a casing here".

What the run taught went into the mod as it went: sources only for a bucket, a solver that does not make a thing of
itself and reuses a bucket given back, scaffolds for what cannot be reached from the ground, casings never broken to
get by, furnaces shared between agents without one taking another's work.
