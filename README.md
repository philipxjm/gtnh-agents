# GTNH Agents

A server-side mod for GT New Horizons (Minecraft 1.7.10): helper agents that are players in every way but the
account. An agent is a real `EntityPlayerMP` on a connection that leads nowhere. The server's own code moves it,
feeds it, hurts it and checks what it does; mods see a player. A planner (Claude Code) gives the orders.

Status: the body works, finds its way, and takes its orders from Claude Code over MCP (see `tests/`); the skills
and the recipe solver are not written, so a planner still has to say each step.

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
and searching again when the world is not as planned. Nothing is dug or placed on the way yet. An answer says how
long it took (`ticks`), how much of that was search (`thought`), and, when there is no way, the nearest place a body
gets to.

## Building and testing

    ./deploy.sh              # build, install on ~/fun/gtnh-testserver29 (a flat world), restart it
    ./deploy.sh terrain      # the same on ~/fun/gtnh-minetest (a generated world; control port 25621)
    tests/spike.py           # the body: walk, dig, place, chest, craft, a GT machine, fall, eat, fight, sleep, die
    tests/path.py            # the way: walls, a one-wide lane, steps, slabs, drops, water, a ladder, doors, lava
    tests/terrain.py         # the way over real ground: round the compass and home (needs ./deploy.sh terrain)
    tests/mcp.py             # the MCP server: the handshake, the tools, refusals in words, a long order waited on
    node tests/seen.js       # what a real client sees of it; a kick; an account of its name

The tests need the factory harness mod on the test server (it builds their props) and, for `seen.js`, the Mineflayer
bot of `~/fun/gtnh-mineflayer`.
