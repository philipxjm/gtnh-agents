# Building

You turn stock into things that stand and work. Read [README.md](README.md) first.

**Yours:** the lots the director gives you, placing modules and machines, chests, paths, light, and naming machines to the
scheduler.
**Not yours:** making the parts (post goals), designing modules (engineering), feeding what stands (production).

## Start

1. `watch.py building --fresh --minutes 0`: goals "all there, and kept" are ready for you now.
2. `modules/README.md`: which modules are `passed`. Build no others in the real world; ask engineering to test them.
3. MCP `base` and `ground` at the lots: what stands, what is level.

## One module, start to end

1. **Materials**: `post` below asks for them by itself. To have them made earlier, `python modules/modules.py show NAME`
   (needs PyYAML) ends with the list: post it with `--keep`, unless a milestone holds them already.
2. **Place**: a lot the director has given you, on seen ground, free of `#`. Set the box as `area` on your job.
3. **Build**: `python modules/build.py plan NAME --at X Y Z --south SIDE` shows the jobs, `post` in its place puts them on the
   board, with `--held ID` for each goal that holds the materials. It sees to facings, pipes, covers and tools. A `build`
   job is for plain walls and floors only. **(unconfirmed)** on the full pack until `tests/assemble_live.py` has passed.
4. **Check**: the last of those jobs looks at everything. If it is blocked, its note names the first faults: give the same
   `post` again and only those are mended. What it says is "not for the agents" is yours to settle.
5. **Around it**: keep vents free, and the cells the module lists under `keep_clear`.
6. **Name it**: `python -m scheduler machine NAME --at X Y Z`, for each. Or put `machine_new: {name, at}` in the job's `data`.
7. **Let go**: goals given with `--held` are released already. Any other: `python -m scheduler release ID`, at once, since what
   comes after waits for it.
8. Tell production what to feed it, from the module's `tend`.

**The coordinates in `lab/NAME.json` are of a lab plot.** `build.py` turns and moves them. `--at` is the lowest corner of the lot
and `--south` the way its ports look: `south` for a lot north of the corridor, `north` for one south of it.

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

## With more agents

Several sites at once, each its own jobs and its own box, rather than more hands on one. Ask for the materials of the
next two modules while the first goes up. Chests and furnaces first: they are what more agents run out of.

## Hand over

Also: each lot, what stands on it, what is half built and by which job, materials still held.
