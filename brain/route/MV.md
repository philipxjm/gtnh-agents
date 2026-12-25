# The route from LV to MV

From the Basic Bending Machine, where the [route to LV](README.md) ends, through the electric blast furnace (EBF) to
the first MV machines and MV power, for 16 to 32 agents on Peaceful. `mv.json` is the same route as data. It `follows`
`lv.json`, so `route.py --route mv` counts both together, and `tests/route.py` checks that this page and the data agree.

**None of this has been seen in the running game, except where the page says so.** The recipes were read from the
2.9.0 sources; those not found there say `"checked": false`. Minutes are estimates, and count from the flint pickaxe.

## The goal

1. An electric blast furnace that can run without a stop: 128 EU a tick, four LV turbines, twenty high pressure boilers.
2. An Advanced Steam Turbine, the first MV power.
3. An Advanced Electrolyzer, which the quest book advises for aluminium out of clay without the Twilight Forest, and an
   Advanced Extruder.

## What decides the time

`route.py --route mv --agents 8 12 16 24 32` plays the route with that many agents, who share the machines.

| Agents | Assembler | EBF | All |
|---|---|---|---|
| 8 | 5 h 24 | 9 h 18 | 9 h 56 |
| 12 | 4 h 38 | 6 h 56 | 7 h 29 |
| 16 | 4 h 16 | 6 h 18 | 6 h 52 |
| 24 | 4 h 02 | 5 h 56 | 6 h 28 |
| 32 or 48 | 3 h 54 | 5 h 48 | 6 h 22 |

steel > assembler > more steel > the other LV machines > still more steel > hatches > EBF > MV circuits > MV

Differences of ten minutes are within the guesses. No carrying between machines and no tending of boilers is counted,
so 24 to 32 agents have more to do than this shows.

1. **Dig for the blast furnaces from the first hour.** This is what many agents are for. The route takes 860 steel at
   four minutes each, and the first 100 minutes are a narrow chain (smeltery, bronze pick, diamonds, stone dust) that
   three or four agents walk. The others dig the clay, sand, gypsum and calcite of ten more pairs meanwhile, which
   takes no machine, so that the furnaces go up as fast as bricks are fired. Digging only after the second pair stands
   costs half an hour with 32 agents.
2. **Build twenty-four blast furnaces and no more.** See the table below.
3. **Add steam machines first.** Three compressors, two extractors and two alloy smelters cost bronze, no steel, and
   save two hours. In one extractor the rubber of the first assembler alone takes an hour.
4. **Assembler, reactor, centrifuge, in that order.** With molten rubber a cable takes one raw rubber dust, not six.
5. **Begin early what waits by itself:** coke, lubricant (50 minutes in a distillery), alumina, and the search for
   mica, sphalerite, asbestos, gold and lapis, which wants no machine at all.
6. **No steel for MV before the EBF has its share.** Its last ten boilers and the MV machines come after.

Past 32 agents nothing gets quicker. What is left is the first 100 minutes, the wait for steel while the furnaces go up,
and one machine after another. More agents want a second goal, such as storage.

## Where more machines save time

Minutes until all is done, with 16, 24 and 32 agents. The bricks, coke, digging and building are counted.

| Bricked blast furnaces | 16 agents | 24 | 32 |
|---|---|---|---|
| 4 | 1016 | 1016 | 1016 |
| 8 | 599 | 596 | 596 |
| 12 | 469 | 462 | 461 |
| 16 | 424 | 410 | 408 |
| 20 | 412 | 391 | 388 |
| **24** | 412 | 388 | 382 |
| 28 | 424 | 388 | 386 |
| 32 | 426 | 398 | 386 |
| 48 | 531 | 442 | 391 |

**Twenty-four is where more stop helping,** and the last four save only a few minutes. Later ones come too late to pay
for their 3,400 clay, 240 gypsum and 240 calcite a set of four. With 16 agents stop at twenty.

| Machines | The plan | With fewer | With more |
|---|---|---|---|
| Coke ovens | 9: 382 | 3: 1076; 6: 496 | 12: 382 |
| Steam compressors, extractors, alloy smelters | 6, 3, 3: 382 | 3, 1, 1: 513 | 9, 4, 5: 372 |
| Furnaces | 32: 382 | 16: 390 | 48: 378 |
| Assemblers; electrolyzers; wiremill and bender; distilleries | 2; 2; 1 each; 1: 382 | | one more: 391; 382; 389; 378 |

This second table is for 32 agents. A further LV machine costs about as much in steel as it saves before MV, or more. One EBF is
enough: it works 16 minutes on this route.

**Steel from the EBF does not hasten it.** The EBF stands when more than four fifths of the steel is made, and by then
twenty-four blast furnaces make six a minute. It makes a steel in 5 seconds from cast iron dust, but with a bucket of
oxygen, and an LV electrolyzer takes 100 seconds for that. Even if the rest of the steel came for nothing the moment the
EBF stands, waiting for it would take longer than not waiting. After MV it is the way to go on.

## Order of work

| When | What | Agents | Can go on beside it |
|---|---|---|---|
| Iron pick has gypsum | Stock for the third to sixth pair of blast furnaces, then for the seventh to twelfth | up to 32 | everything of the LV route |
| Brick stock in | Six more coke ovens (`coke_ovens`, twice) | 8 | the rest of the LV route |
| Bronze picks levelled | Mica, asbestos, sphalerite, gold and lapis, each its own search | 8 | |
| Sulfur trip | 60 more sulfur dust and two realgar on the same trip | 3 | |
| `ore_line` stands | Three compressors, two extractors, two alloy smelters, four boilers, sixteen furnaces | 6 | |
| Then, five times | Fire the bricks of two pairs and build them (`twin_blast_furnace`) | 8 | resin; clay for alumina |
| Bender stands | 165 steel, then the first assembler and ten boilers with a second turbine (`lv_power_direct`), with the whole cable of the `workshop` | 10 | cast iron |
| Assembler stands | Chemical reactor beside it, then the centrifuge | 4 | two Twilight Crystals, the portal |
| Portal open | Nickel, cryolite and silver | 12 | somebody must stay with the machines |
| 219 steel more | Distillery, then the second assembler, alloy smelter, two electrolyzers, mixer, forming press | 12 | lubricant, alumina and gallium the moment their machine stands |
| 229 steel more | Ten boilers (`steam_boilers`); coils, casings, hatches; the EBF with its four turbines (`electric_blast_furnace_steam`) | 14 | phenolic boards |
| EBF lit | One gallium arsenide, then eleven runs of aluminium | 1 | 154 steel; ten more boilers, polarizer |
| Last | MV circuits, turbine, electrolyzer, extruder | 8 | |

Names in `code` are the building modules.

## How much

Raw materials from the start, with nothing taken off for quest rewards or for doubling ore in a macerator.

| Material | To the bender | To MV |
|---|---|---|
| Clay | 3,952 | 23,048 |
| Raw Brown Limonite Ore | 815 | 3,264 |
| Raw Chalcopyrite Ore | 819 | 2,638 |
| Sand | 641 | 2,221 |
| Cobblestone | 502 | 1,992 |
| Raw Coal Ore | 196 | 1,852 |
| Raw Gypsum Ore | 240 | 1,440 |
| Raw Calcite Ore | 240 | 1,440 |
| Sticky Resin | 130 | 945 |
| Gravel | 276 | 847 |
| Raw Cassiterite Sand Ore | 245 | 749 |
| Raw Sulfur Ore | 98 | 459 |
| Logs | 173 | 441 |
| Raw Redstone Ore | 39 | 424 |
| Raw Garnierite Ore | 0 | 134 |
| Raw Sphalerite Ore | 0 | 60 |
| Raw Gold Ore | 0 | 26 |
| Raw Mica Ore | 0 | 24 |
| Raw Cryolite Ore | 0 | 14 |
| Dandelion | 0 | 12 |
| Raw Asbestos Ore | 0 | 8 |
| Raw Diamond Ore | 4 | 6 |
| Lapis Lazuli | 0 | 3 |
| Raw Realgar Ore | 0 | 2 |
| Raw Silver Ore | 0 | 2 |
| Zinc Gravel Ore | 1 | 1 |
| Steel Ingot | 93 | 860 |

More than four fifths of the added clay is for blast furnaces, with all the added gypsum and calcite. Alumina takes 1,584
clay.
The coal is what becomes coke. Boilers burn at least 370 more, by their power alone, and more while they heat or idle.

## Power

- An EBF recipe here takes 120 EU a tick, and 133 with one maintenance issue open. **Four turbines give 128 only if
  they touch the furnace,** each with its front against an energy hatch of its own. Every block of tin cable takes one
  volt from each amp, so four amps through more than two blocks fall short. Steam goes to them in pipes, and the boilers
  stand apart. All six repairs must be done, which one duct tape does.
- A turbine takes 75 L of steam a tick for 32 EU. A high pressure coal boiler makes 15, so five keep one turbine.
- `lv_power_direct` is ten boilers and two turbines, 64 EU, for the workshop. `steam_boilers` is ten boilers alone. Its ten and
  those of the workshop feed the four turbines at the furnace, so **the workshop rests while the furnace runs** until
  the last ten boilers stand.
- **Lead each ten boilers to two of the turbines through a pipe of its own.** That is 150 L a tick, and a large bronze
  pipe carries 240. One pipe for all four needs large steel pipes, six steel each, and 21 of them are 126 steel, over
  twenty minutes of every blast furnace. `base_mv` is laid out that way.
- **Build `base_mv` from the start:** NW and the workshop's cable, the workshop a machine at a time, SW2 and NE, and SE
  last. Then only the wiremill and bender move once, from the LV turbine. An LV pump as a cover on the reactor, and one
  on the distillery, pushes the fluid into the assembler beside it.
- The MV turbine takes about 341 L for 128 EU, so 23 of the thirty boilers keep it.
- The module `electric_blast_furnace` is built another way: batteries against three hatches, filled by one `lv_power`
  with its own battery buffer.
  It wants six batteries, for which this route fetches no lead, antimony or filling, and works at half the speed.
  Three `lv_power` through up to twelve blocks of cable would do too.
- A Railcraft boiler was left out: a big one takes about 100 minutes and nearly 1,000 coal to heat.

## Choices

- **Aluminium comes from cryolite.** Alumina with carbon wants 2,054 K, more than cupronickel coils reach. Ten alumina
  with five cryolite dust want 963 K and give four. The alumina is electrolyzed from brick dust, 34 a run.
- **Coils take mica foil, not wool.** The wool of sixteen coils takes over an hour and a half in an alloy smelter.
- **A distillery makes the lubricant.** A brewery wants a blaze rod, and there is none on Peaceful.
- **The Twilight portal takes a Twilight Crystal,** a diamond and four LV circuits in the assembler. A bare diamond
  does nothing in this pack. Take a second one for the way home.
- **Tin and glass are melted in the smeltery** and carried in buckets, so no fluid extractor is counted.
- **The EBF has four energy hatches,** nine heat proof casings and no input hatch, so it cannot make steel with oxygen
  until one hatch gives way.

## Quests that help

*EBF Time* gives two duct tapes to each who claims, and by Richie's decision that is only Richie and one agent. One
tape does the whole maintenance hatch, where the tools include a soldering iron, and that wants a battery. The quest
wants the controller, the maintenance hatch and the muffler, so it can be claimed as the furnace is built. An assembler
of LV cannot make duct tape.

## Seen in the running game

An EBF does nothing until its maintenance hatch has been seen to, and duct tape does it.

## Still to check

The most important first.

1. Four LV turbines with their fronts against four energy hatches of an EBF, with no cable and no battery, carry a 120
   EU recipe to the end.
2. Ten alumina and five cryolite dust give four aluminium on cupronickel coils.
3. An agent can open the Twilight portal with a Twilight Crystal, go through and come back.
4. Pick levels: garnierite, cryolite, sphalerite, gold, mica, asbestos, realgar, silver, lapis.
5. A brick block macerates to one brick dust in 16 ticks, and 17 brick dust electrolyze to 5 alumina and 12 silicon
   dioxide.
6. Nine raw rubber and one sulfur make 1,296 L of molten rubber, and a cable takes 144. The reactor pushes it into the
   assembler beside it.
7. The assembler takes molten tin and molten glass from the smeltery by bucket.
8. Coil from 8 cupronickel wire 2x, 8 mica foil and 144 L of tin, and the four steps to the foil.
9. Creosote distills to lubricant at 25 to 8, and an energy hatch takes 2,000 L.
10. The centrifuge makes three raw rubber and 100 L of glue of a resin; a bus takes 720 L of glue.
11. Gallium and arsenic to a crystal in the EBF, and a diode from its dust; how often sphalerite gives gallium.
12. *EBF Time* pays the two duct tapes.
13. How long a coal lasts in a high pressure boiler, cold and hot.
14. Cryolite, mica and the other new ores by hammer and cauldron, and the frame box id `gt.blockframes@302`.
