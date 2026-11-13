package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

/** The skills a planner orders by name: each a whole errand, done by the hands in {@link Skill}. */
final class Skills {

    private Skills() {}

    /** Break one block, wherever it is: gone to (through what is in the way, if need be), broken, its drops picked up. */
    static final class Break extends Skill {

        private final int x, y, z, ticks;
        private final boolean anyhow;

        Break(int x, int y, int z, boolean anyhow, int ticks) {
            super("break");
            this.x = x;
            this.y = y;
            this.z = z;
            this.anyhow = anyhow;
            this.ticks = ticks;
        }

        @Override
        Map<String, Object> run() {
            World w = w();
            Block b = w.getBlock(x, y, z);
            if (b.isAir(w, x, y, z)) throw new Failed("there is no block at " + x + " " + y + " " + z);
            String id = Agent.blockName(b);
            Map<String, Integer> before = Inv.totals(p());
            say("going to " + id);
            Map<String, Object> r = approach(x, y, z, ticks);
            if (!ok(r)) return r;
            say("breaking " + id);
            r = dig(x, y, z, !anyhow, 0);
            if (!ok(r)) return r;
            collect(x + 0.5D, y + 0.5D, z + 0.5D, 4D, null, 200);
            Map<String, Object> m = Agent.yes();
            m.put("broke", id);
            m.put("gained", Inv.gained(before, Inv.totals(p())));
            return m;
        }
    }

    /** Pick up what lies about. */
    static final class Collect extends Skill {

        private final double range;
        private final Spec only;
        private final int ticks;

        Collect(double range, Spec only, int ticks) {
            super("collect");
            this.range = range;
            this.only = only;
            this.ticks = ticks;
        }

        @Override
        Map<String, Object> run() {
            EntityPlayerMP p = p();
            Map<String, Integer> before = Inv.totals(p);
            int n = collect(p.posX, p.posY, p.posZ, range, only, ticks);
            Map<String, Object> m = Agent.yes();
            m.put("pickedUp", n);
            m.put("gained", Inv.gained(before, Inv.totals(p())));
            return m;
        }
    }

    /** Put a carried block into a cell. */
    static final class Place extends Skill {

        private final int x, y, z, side;
        private final Spec what;

        Place(int x, int y, int z, Spec what, int side) {
            super("place");
            this.x = x;
            this.y = y;
            this.z = z;
            this.what = what;
            this.side = side;
        }

        @Override
        Map<String, Object> run() {
            return place(x, y, z, what, side);
        }
    }

    /**
     * Get a number of something out of the world: the nearest block of the kind found, gone to, broken with the best
     * tool carried, its drops picked up, and so on till there is enough (counted in what is carried of 'want', or in
     * blocks broken) or no more to be had.
     */
    static final class Gather extends Skill {

        private final Spec block, want;
        private final int n, radius, y0, y1, ticks;
        private final boolean buried;

        Gather(Spec block, Spec want, int n, int radius, int y0, int y1, boolean buried, int ticks) {
            super("gather");
            this.block = block;
            this.want = want;
            this.n = n;
            this.radius = radius;
            this.y0 = y0;
            this.y1 = y1;
            this.buried = buried;
            this.ticks = ticks;
        }

        @Override
        Map<String, Object> run() {
            World w = w();
            Map<String, Integer> before = Inv.totals(p());
            int had = want == null ? 0 : Inv.count(p(), want), broken = 0, got = 0;
            Set<Long> skip = new HashSet<>();
            List<Scan.Hit> hits = new ArrayList<>();
            boolean fresh = false;
            String ended = null, lastWhy = null;
            while (true) {
                got = want == null ? broken : Inv.count(p(), want) - had;
                if (got >= n) break;
                if (age > ticks) {
                    ended = "out of time";
                    break;
                }
                for (Iterator<Scan.Hit> it = hits.iterator(); it.hasNext();) {
                    Scan.Hit h = it.next();
                    if (skip.contains(Burrow.key(h.x, h.y, h.z)) || !block.matches(w, h.x, h.y, h.z, w.getBlock(h.x, h.y, h.z), w.getBlockMetadata(h.x, h.y, h.z))) it.remove();
                }
                if (hits.isEmpty()) {
                    if (fresh) {
                        ended = "no more " + block + " within " + radius + " blocks" + (skip.isEmpty() ? "" : " that could be got (" + skip.size() + " could not: " + lastWhy + ")");
                        break;
                    }
                    say("looking for " + block);
                    Scan.Found f = Scan.find(p(), block, radius, y0, y1, 200 + skip.size(), !buried);
                    for (Scan.Hit h : f.hits) if (!skip.contains(Burrow.key(h.x, h.y, h.z))) hits.add(h);
                    fresh = true;
                    pause();
                    continue;
                }
                // The nearest to where the agent is now.
                EntityPlayerMP p = p();
                Scan.Hit h = null;
                double best = Double.MAX_VALUE;
                for (Scan.Hit c : hits) {
                    double dx = c.x + 0.5D - p.posX, dy = c.y - p.posY, dz = c.z + 0.5D - p.posZ, d = dx * dx + dy * dy * 2D + dz * dz;
                    if (d < best) {
                        best = d;
                        h = c;
                    }
                }
                hits.remove(h);
                String id = Agent.blockName(h.block);
                say("going to " + id + " at " + h.x + " " + h.y + " " + h.z + " (" + got + " of " + n + ")");
                Map<String, Object> r = approach(h.x, h.y, h.z, 1600);
                if (ok(r)) {
                    say("breaking " + id + " at " + h.x + " " + h.y + " " + h.z + " (" + got + " of " + n + ")");
                    try {
                        r = dig(h.x, h.y, h.z, true, 0);
                    } catch (Failed e) {
                        r = e.answer;
                    }
                }
                if (!ok(r)) {
                    skip.add(Burrow.key(h.x, h.y, h.z));
                    lastWhy = String.valueOf(r.get("error"));
                    continue;
                }
                broken++;
                fresh = false;
                collect(h.x + 0.5D, h.y + 0.5D, h.z + 0.5D, 4.5D, null, 200);
            }
            Map<String, Object> m = ended == null ? Agent.yes() : Agent.no(ended);
            m.put("got", got);
            m.put("broken", broken);
            m.put("gained", Inv.gained(before, Inv.totals(p())));
            return m;
        }
    }
}
