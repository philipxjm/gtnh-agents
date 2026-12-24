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
| 8 | 5 h 30 | 8 h 04 | 8 h 37 |
| 12 | 4 h 52 | 6 h 52 | 7 h 26 |
| 16 | 4 h 44 | 6 h 34 | 7 h 18 |
| 24 or 32 | 4 h 44 | 6 h 32 | 7 h 18 |

steel > assembler > more steel > the other LV machines > still more steel > hatches > EBF > aluminium > MV

1. **Steel is the wait, not hands.** The whole route takes 842 steel at four minutes each, and 93 of it was made for
   LV. Past 16 agents the count gains nothing, because the longest chain is steel with the first 100 minutes before it.
   It counts no carrying between machines and no tending of boilers, so 24 or 32 agents still have work, but it is that
   work and not a faster route. What would use them is a second goal, such as storage or food.
2. **Build sixteen blast furnaces.** See the table below. Their clay, gypsum and calcite is digging, which many agents
   can share, and needs no metal.
3. **Add steam machines first.** Three compressors, two extractors and two alloy smelters cost bronze, no steel, and
   save over an hour. In one extractor the rubber of the first assembler alone takes an hour.
4. **Assembler, reactor, centrifuge, in that order.** With molten rubber a cable takes one raw rubber dust, not six.
5. **Begin early what waits by itself:** coke, lubricant (38 minutes in a distillery), alumina, and the search for
   mica, sphalerite, asbestos, gold and lapis, which wants no machine at all.
6. **No steel for MV before the EBF has its share.** Its last ten boilers and the MV machines come after.

## Where more machines save time

Minutes until all is done, with 16 agents.

| Machines | The plan | With fewer | With more |
|---|---|---|---|
| Bricked blast furnaces | 16: 438 | 4: 998; 8: 609; 12: 490 | 20: 418 |
| Coke ovens | 9: 438 | 3: 1,083; 6: 556 | 12: 439 |
| Steam compressors, extractors, alloy smelters | 6, 3, 3: 438 | 3, 1, 1: 502 | four more alloy smelters: 438 |
| LV wiremill and bender | 1 each: 438 | | 2 each: 436 |
| Assemblers | 2: 438 | | 3: 438 |
| Electrolyzers | 2: 438 | | 3: 438 |
| Furnaces | 16: 438 | | 32: 438 |

Four more blast furnaces (20) still save 20 minutes for about 3,400 clay, 240 gypsum and 240 calcite.
Build it if the digging is done early. One EBF is enough: it works 16 minutes on this route.

## Order of work

| When | What | Agents | Can go on beside it |
|---|---|---|---|
| Brick stock in | Six more coke ovens (`coke_ovens`, twice) | 8 | the rest of the LV route |
| Bronze picks levelled | Mica, asbestos, sphalerite, gold and lapis, each its own search | 8 | |
| Sulfur trip | 60 more sulfur dust and two realgar on the same trip | 3 | |
| `ore_line` stands | Three compressors, two extractors, two alloy smelters, four boilers | 6 | |
| Then, three times | Stock for two pairs of blast furnaces, then the pairs (`twin_blast_furnace`) | up to 24 | resin; clay for alumina |
| Bender stands | 165 steel, then the first assembler and ten boilers with a second turbine (`lv_power`) | 10 | cast iron |
| Assembler stands | Chemical reactor beside it, then the centrifuge | 4 | two Twilight Crystals, the portal |
| Portal open | Nickel, cryolite and silver | 12 | somebody must stay with the machines |
| 219 steel more | Second assembler, alloy smelter, two electrolyzers, mixer, forming press, distillery | 12 | lubricant, alumina and gallium the moment their machine stands |
| 183 steel more | Second `lv_power`; coils, casings, hatches; the EBF (`electric_blast_furnace`) | 14 | phenolic boards |
| EBF lit | One gallium arsenide, then eleven runs of aluminium | 1 | 182 steel; third `lv_power`, polarizer |
| Last | MV circuits, turbine, electrolyzer, extruder | 8 | |

Names in `code` are the building modules.

## How much

Raw materials from the start, with nothing taken off for quest rewards or for doubling ore in a macerator.

| Material | To the bender | To MV |
|---|---|---|
| Clay | 3,952 | 16,328 |
| Raw Brown Limonite Ore | 815 | 2,793 |
| Raw Chalcopyrite Ore | 819 | 2,387 |
| Sand | 641 | 1,979 |
| Raw Coal Ore | 196 | 1,814 |
| Cobblestone | 502 | 1,464 |
| Raw Gypsum Ore | 240 | 960 |
| Raw Calcite Ore | 240 | 960 |
| Sticky Resin | 130 | 849 |
| Gravel | 276 | 701 |
| Raw Cassiterite Sand Ore | 245 | 577 |
| Logs | 173 | 441 |
| Raw Redstone Ore | 39 | 414 |
| Raw Sulfur Ore | 98 | 371 |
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
| Steel Ingot | 93 | 842 |

About four fifths of the added clay is for blast furnaces, with all the added gypsum and calcite. Alumina takes 1,584
clay.
The coal is what becomes coke. Boilers burn at least 340 more, by their power alone, and more while they heat or idle.

## Power

- An EBF recipe here takes 120 EU a tick, and 133 with one maintenance issue open. An LV energy hatch takes 2 amps, 64
  EU, before the loss in the cable, so it wants **three energy hatches and four turbines**, joined by 4x tin cable.
- A turbine takes 75 L of steam a tick for 32 EU. A high pressure coal boiler makes 15, so five keep one turbine.
- `lv_power` is ten boilers and two turbines, 64 EU. Two of them carry the EBF, a third the workshop.
- The MV turbine takes about 341 L for 128 EU, so 23 of the thirty boilers keep it.
- The modules `lv_power` and `electric_blast_furnace` also hold battery buffers with batteries. **The route does not
  count those.** With four turbines the furnace should run without them. With fewer it works in bursts from them.
- A Railcraft boiler was left out: a big one takes about 100 minutes and nearly 1,000 coal to heat.

## Choices

- **Aluminium comes from cryolite.** Alumina with carbon wants 2,054 K, more than cupronickel coils reach. Ten alumina
  with five cryolite dust want 963 K and give four. The alumina is electrolyzed from brick dust, 34 a run.
- **Coils take mica foil, not wool.** The wool of sixteen coils takes over an hour and a half in an alloy smelter.
- **A distillery makes the lubricant.** A brewery wants a blaze rod, and there is none on Peaceful.
- **The Twilight portal takes a Twilight Crystal,** a diamond and four LV circuits in the assembler. A bare diamond
  does nothing in this pack. Take a second one for the way home.
- **Tin and glass are melted in the smeltery** and carried in buckets, so no fluid extractor is counted.
- The EBF is counted with ten heat proof casings in its shell. The module has nine and an input hatch, which only
  recipes with a fluid want.

## Quests that help

*EBF Time* gives two duct tapes to each who claims, and by Richie's decision that is only Richie and one agent. One
tape does the whole maintenance hatch, where the tools include a soldering iron, and that wants a battery. The quest
wants the controller, the maintenance hatch and the muffler, so it can be claimed as the furnace is built. An assembler
of LV cannot make duct tape.

## Seen in the running game

An EBF does nothing until its maintenance hatch has been seen to, and duct tape does it.

## Still to check

The most important first.

1. The EBF runs a 120 EU recipe to the end on three LV energy hatches and four turbines, with no battery.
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
