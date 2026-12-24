# Building

You turn stock into things that stand and work. Read [README.md](README.md) first.

**Yours:** the lots the director gives you, placing modules and machines, chests, paths, light, and naming machines to the
scheduler.
**Not yours:** making the parts (post goals), designing modules (engineering), feeding what stands (production).

## Start

1. `watch.py building --fresh --minutes 0`: goals "all there, and kept" are ready for you now. The route's milestones that
   leave something standing are yours, and so are "One more ..." and "More chests", which the scheduler asks for.
2. `modules/README.md`: which modules are `passed`. Build no others in the real world; ask engineering to test them.
3. MCP `base` and `ground` at the lots: what stands, what is level.

## One module, start to end

1. **Materials**: `python modules/modules.py show NAME` (needs PyYAML) ends with the list; the same is in
   `modules/lab/NAME.json`. Post them with `--keep`, unless a milestone holds them already.
2. **Place**: a lot the director has given you, on seen ground, free of `#`. Set the box as `area` on your job.
3. **Plain blocks**: a `build` job, `blocks: [[x, y, z, kind], ...]` or `box`, with `store`. Given again, it goes on where it
   ended.
4. **What faces a way** (machines, furnaces, hoppers, pipes): `build` knows no facing. Use a `rounds` job: `fetch` what it
   needs, then `place {at, what, from}`, where `from` is the cell the agent stands in, and the machine turns to it.
   Pipes are joined with a wrench, by `use {at, side, with}`. **(unconfirmed)** that all of a module can be done so;
   try it on the first pipe before you post the rest.
5. **Check**: `block {at, machine: true}`: a multiblock is whole when `mMachine` is true. Keep vents free, and the cells the
   module lists under `keep_clear`.
6. **Name it and let go**: `--machine NAME X Y Z` for each machine, with `begin` (it counts when the job is done) or with
   `release`. For one that belongs to no goal: `python -m scheduler machine NAME --at X Y Z`. What comes after waits for
   this, so do it at once.
7. Tell production what to feed it, from the module's `tend`.

**The coordinates in `lab/NAME.json` are of a lab plot.** Take its `corner` from each and add the lot's own corner. South of the
corridor a module is turned half about, facings too. No program does this for you yet; check two cells by hand.

## From a held goal to a build

The things of a held goal are kept for **one** job. Two ways:

- **One job does it all**: `python -m scheduler begin ID build ARGS --machine NAME X Y Z`, or `begin ID rounds ARGS` with all
  steps in one list. The things stay kept for it.
- **Several jobs**: `release ID` first, then at once the jobs, each with its own part under `needs` and `urgency: 1`. What
  comes after the milestone then begins before the build is done, and the parts are no longer kept. So use this for large
  builds only, and name the machines with `machine` as each stands.

Never post jobs that take a goal's things while it is still held: it would have them all made again.

## Special ones

- **Iron tools** come to you for the cauldron. Place it, then release: the tools are for all.
- **The way to the Nether** is your goal, held once the flint and steel is there. The order `portal {at, axis}` builds and
  lights it, on level ground, with 10 buckets of lava, 1 of water, 8 dirt or cobblestone and the flint and steel carried. No
  goal asks for the lava, so have the buckets in the chests before. Then one job does it:
  `begin ID rounds {"orders": [fetch all of it, portal]}`, **without** `--machine`. When it is done the Nether is open to the
  scheduler, and production's sulfur goes on. **(unconfirmed)** in a real run.
- **Furnaces**: banks of 8 to 16, more than 24 blocks apart. Closer ones count as one bank, which is lit and emptied as one lot.
- **Blast furnaces**: light each the moment it stands.

## Mind

- Two jobs must not build in one box. Split a big one by rows or walls, never by "whoever is first".
- `after` puts what stands on something behind it: the floor, then the machines, then the pipes.
- A firebrick casing broken comes back as bricks. Lay it where it is to stay.
- Build beside what players and agents have built, never through it.

## When something is stuck

- "could not be put": usually no room to stand, or an agent in the way. Clear it, then `retry`; it goes on where it ended.
- `missing`: somebody used the parts. Post them again, this time with `--keep`.
- It stands but does not work: look at `block {machine: true}`, compare with the module, then ask engineering, with
  the coordinates and what it shows.

## 16 agents, then 32

With 16, two sites at once; with 32, four or more, each its own jobs and its own box, rather than more hands on one. Lots for
twenty blast furnaces (twenty-four with 32 agents) and three furnace banks want room, so ask the director for them early.
Ask for the materials of the next two modules while the first goes up. Chests first: they are what more agents run out of.

## Hand over

Also: each lot, what stands on it, what is half built and by which job, materials still held.
