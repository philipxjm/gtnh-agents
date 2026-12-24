# The route to LV

From a flint pickaxe to the first LV machines in GT New Horizons 2.9.0, for a swarm on Peaceful. `lv.json` is the
same route as data, `route.py` counts it, and `tests/route.py` checks that this page and the data agree.

**Nothing here has been run in the game.** Recipes and amounts were read from the 2.9.0 sources. Those not found
there say `"checked": false` in `lv.json` and are listed at the end. Minutes are estimates.

## The goal

1. A Basic Steam Turbine, the first LV machine: 24 steel.
2. A Basic Wiremill, then a Basic Bending Machine, which the quest book advises first: 69 steel more.

## What decides the time

The longest chain is about 3 h 5 min to the turbine and 4 h 30 min to the bender. The first 110 minutes rest on
guesses at how long finding things takes; the steel waits after that are read from the recipes.

smeltery > bronze pick > 4 diamonds > macerators > stone dust > blast furnaces > steel > turbine

1. **Diamonds are the hidden gate.** A firebrick casing wants concrete, concrete wants stone dust, and stone dust was
   found only as a macerator's product. A steam macerator takes two diamonds. A flint or new
   iron pick does not break diamond ore; by source a new bronze head breaks the small ore. So build the one-block
   smeltery early and cast bronze heads in clay casts, which need no zinc.
2. **Stone dust is slow.** One takes 40 seconds in a steam macerator, and the first furnace wants 36. Two macerators
   halve that. Feed them gravel before any ore.
3. **Coke makes steel in 4 minutes, coal in 6** (by source, untested), and takes 2 a steel in place of 4. Light the first coke oven within
   the first half hour. Three ovens keep four blast furnaces.
4. **Light each blast furnace the moment it stands.** Use the first ingot for flint and steel, so that sulfur is
   fetched while the furnaces go on. No sulfur means no rubber, no cable and no circuit.

## Order of work

| When | What | Agents | Can go on beside it |
|---|---|---|---|
| Start | Mortars, flint knives, brick forms, 16 furnaces | 4 | everyone else digs clay and sand, fells trees |
| Then, all at once | Dust and brick stock | up to 12 | needs no metal and no steam |
| | Look for zinc gravel on the surface, one block | scouts | |
| | Iron hand tools, then gypsum and calcite | 4 | |
| | First coke oven, then two more on shared walls | 3 | |
| Iron tools ready | The one-block smeltery with a basin, then its casting table (the table wants seared stone cast in the basin), three bronze pickaxe heads, then 4 diamonds | 3 | rubber trees |
| Bronze picks ready | `brickworks`: 3 boilers, 3 compressors, 3 furnaces; firebricks | 5 | |
| Next | `boiler_steam`: 3 boilers, forge hammer, alloy smelter, extractor | 5 | raw rubber, which needs no sulfur |
| Diamonds in | `ore_line`: 2 macerators, 2 steam furnaces; stone dust | 4 | |
| 36 casings | Blast furnace 1, lit; then 2 on a shared wall (`twin_blast_furnace`) | 4 | |
| First ingot | Flint and steel, portal, sulfur | 3 | the furnace makes 4 steel for the ball mould |
| Sulfur back | Cables, circuit, hull, turbine | 4 | stock for blast furnaces 3 and 4 |
| Last | Wiremill, bender | 4 | |

Names in `code` are the building modules.

## How much

Raw materials, with nothing taken off for quest rewards or for doubling ore in a macerator.

| Material | To the turbine | With wiremill and bender |
|---|---|---|
| Clay | 2,272 | 3,952 |
| Raw Chalcopyrite Ore | 543 | 819 |
| Raw Brown Limonite Ore | 610 | 815 |
| Sand | 573 | 641 |
| Gravel | 304 | 396 |
| Cobblestone | 334 | 382 |
| Raw Cassiterite Sand Ore | 191 | 245 |
| Raw Gypsum Ore | 120 | 240 |
| Raw Calcite Ore | 120 | 240 |
| Raw Coal Ore | 50 | 196 |
| Logs | 161 | 173 |
| Sticky Resin | 30 | 130 |
| Raw Sulfur Ore | 98 | 98 |
| Raw Redstone Ore | 10 | 39 |
| Raw Diamond Ore | 4 | 4 |
| Zinc Gravel Ore | 1 | 1 |
| Steel Ingot | 24 | 93 |

Also two blank patterns and about 101 buckets of water (161 for all), not counting the 16 that fill
each boiler. Water in the open is finite, so work by a large lake.

The second column includes a second pair of blast furnaces.

## How many blast furnaces

| Steel wait | 1 furnace | 2 | 4 |
|---|---|---|---|
| Turbine (24) | 96 min | 48 | 24 |
| Wiremill and bender (69) | 276 min | 138 | 69 |

Build two for the turbine. The second is cheap, as it shares a wall: 20 casings and its controller. The second pair
costs about 1,700 clay, 120 gypsum, 120 calcite and 60 stone dust, and saves about an hour of the wait for wiremill
and bender. Skip it if gypsum or calcite is hard to find.

Press steel plates in the forge hammer: 3 ingots make 2 plates, by hand 4 do.

## Steam

A small coal boiler gives 6 L a tick. A compressor drinks 8, a macerator 4, an extractor 4 and an alloy smelter up to
32. The six boilers here run three compressors and two macerators, but not the alloy smelter as well: make firebricks
and stone dust first, cables after. Boilers and blast furnaces take nothing from hoppers or pipes, so someone must
bring fuel and water and carry off the steel. A boiler that ran dry while hot explodes when watered.

## Quests that help

The route needs none of these, and nothing is taken off the amounts for them. Agents can not hand in, tick or claim
a quest, so **a person has to do each one**. Rewards go to each player, not once to the party.

| Quest | Gives | Without it |
|---|---|---|
| *Upgrade 2.0*, after *Your First Tool* and *Copper Sky, Iron Curtain* | an iron pickaxe head for 256 cobblestone, which it uses up | cast a bronze head: one bronze, a clay cast (4 clay) and the smeltery |
| *Options For Finding Zinc*, after *Upgrade 2.0* | one zinc dust for a tick, all the zinc wanted | one zinc gravel ore from the surface, or small zinc ore at y 80-210 |
| *Gypsum*; *Lapis, Lazurite, Sodalite, Calcite* | 16 gypsum or 16 calcite dust each | mine 16 more |
| *Time to Get Some Steel*; *Lit Way to Get Charred*; *Obzinite* | 32 coke; 2 steel; 8 steel, by choice | make them |

If a player is on, the first two are worth asking for at the start. In `lv.json` they are the `shortcut` of
`better_pick` and `zinc`, marked `needs_person`. The iron head must be levelled by use before it breaks what a new
bronze one does, but it can start as soon as it is given. It is one pick where the route casts three.

## To check in the running game

First the ones that could change the route:

1. `recipes` for stone dust: is there any way without a macerator? Does cobblestone macerate to it, as the quest says?
2. What pick level cassiterite sand, cassiterite, redstone, diamond and small diamond ore want. Source says 1, 3, 2, 4
   and 3; the playbook says level 1 breaks tin veins. And what level a new bronze and a new iron
   head have, and reach.
3. A bronze pickaxe head from a clay cast: what it costs, and that zinc gravel smelts to zinc.
4. A Bricked Blast Furnace with 1 iron and 2 coke: 4800 ticks?
5. A second blast furnace on a shared wall: 20 new casings, and both form?
6. The block of seared stone that a casting table wants, cast in a basin: how much seared stone does one stone melt to?

Then the recipes not read or not found in source: sticks, iron block, cauldron, coke oven bricks (block) and
controller, steel nuggets, seared bricks and channel, glass, and the power of the compressor for cast iron and wood
plates.

## The data

- `items`: a key, its name and its id. `kinds`: which item stands for a kind such as `ore:sand` in the counts.
- `recipes`: `out`, `in`, `tools` (not used up), `at`, `ticks` for one run (in the bronze machine, twice the
  recipe's own), `steam` in L a run. `alt` marks a second way.
- `gather`: what to break, the pick level, and how to look. Never where.
- `milestones`: `needs`, `keep` (machines it leaves standing), `after` (the only order), `agents` (the most that
  help), `long` (waiting, not work), `stock` (what it makes is laid by for later milestones), `overhead` (guessed
  minutes for finding, walking and building), `module` (the building module it places), `shortcut` (a quest that
  a person can do in its place).

    ./route.py                       # everything
    ./route.py --until steam_turbine
    ./route.py lv_bender             # one item, from nothing
