# GTNH Agents

A server-side mod for GT New Horizons (Minecraft 1.7.10): helper agents that are players in every way but the
account. An agent is a real `EntityPlayerMP` on a connection that leads nowhere. The server's own code moves it,
feeds it, hurts it and checks what it does; mods see a player. A planner (Claude Code) gives the orders.

Status: a spike. The body works (see `tests/`); the pathfinder, the skills, the recipe solver and the MCP server
are not written.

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
| `/look {at}` or `{yaw, pitch}` | |
| `/dig {at, ticks}` | break a block at the speed of what is in hand |
| `/use {at, side?}` | right click a block (place, open, sleep) |
| `/use {release?}` | use what is in hand (eat, draw a bow) |
| `/select {slot}` | the hotbar slot in hand |
| `/click {slot, button, mode}`, `/close` | the open window, as a mouse does (slot -999: outside) |
| `/attack {entity}`, `/interact {entity}` | |
| `/drop {stack?}`, `/wake`, `/respawn`, `/stop` | |
| `/chat {text}` | say it (a leading `/` runs a command as the agent) |

## What an agent being a player means

- It counts for sleeping, mob spawning, chunk loading and the player list, and mobs hunt it.
- It dies like a player and stays dead until told to `/respawn`.
- A kick or a ban removes it. An account logging in under its name makes it leave, and it cannot join while that
  account is on.
- It is not checked against the whitelist or the player limit: whoever may reach the control port may add players.
  Keep the port on the loopback.

## Building and testing

    ./deploy.sh              # build, install on ~/fun/gtnh-testserver29, restart it
    tests/spike.py           # the body: walk, dig, place, chest, craft, a GT machine, fall, eat, fight, sleep, die
    node tests/seen.js       # what a real client sees of it; a kick; an account of its name

The tests need the factory harness mod on the test server (it builds their props) and, for `seen.js`, the Mineflayer
bot of `~/fun/gtnh-mineflayer`.
