package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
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

    /** Go to a place, by breaking a way where none goes (out of a hole first, if in one). */
    static final class Travel extends Skill {

        private final Pathfinder.Goal goal;
        private final double x, z;
        private final Double y;
        private final String words;
        private final int ticks;

        Travel(Pathfinder.Goal goal, double x, Double y, double z, String words, int ticks) {
            super("goto");
            this.goal = goal;
            this.x = x;
            this.y = y;
            this.z = z;
            this.words = words;
            this.ticks = ticks;
        }

        @Override
        Map<String, Object> run() {
            say("going to " + words);
            return travel(goal, x, y, z, words, ticks);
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
        /** A cell to stand in for it, if it matters. */
        int[] from;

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
            return place(x, y, z, what, side, from);
        }
    }

    /**
     * Use what is carried on a block: gone to, the thing brought to hand (or a hand that holds nothing), and the block
     * right clicked. On water or lava it is the item that is used, looking at it (a bucket filled).
     */
    static final class Apply extends Skill {

        private int x, y, z;
        private final int side, times;
        private final Spec with;
        /** Instead of one block at a place: the nearest of a kind, one after another ('times' of them). */
        Spec on;
        int radius = 32;
        /** How long one block's approach may take (one of many: not long, the next is tried). */
        private int budget = 1200;

        Apply(int x, int y, int z, Spec with, int side, int times) {
            super("use");
            this.x = x;
            this.y = y;
            this.z = z;
            this.with = with;
            this.side = side;
            this.times = times;
        }

        /** Each of the nearest blocks of a kind used once (water: only where it is still and open above). */
        private Map<String, Object> each() {
            World w = w();
            Map<String, Integer> before = Inv.totals(p());
            Set<Long> skip = new HashSet<>();
            int done = 0;
            String why = null;
            List<int[]> used = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            budget = 400;
            while (done < times) {
                if (with != null && Inv.count(p(), with) == 0) {
                    why = done == 0 ? "carries no " + with : null;
                    break;
                }
                Scan.Hit h = null;
                for (Scan.Hit c : Scan.find(p(), on, radius, 0, 255, 600 + skip.size(), true).hits) {
                    if (skip.contains(Burrow.key(c.x, c.y, c.z))) continue;
                    // (A liquid: a source, open above. What flows in where one was taken fills no bucket.)
                    if (c.block.getMaterial()
                        .isLiquid() && (!w.isAirBlock(c.x, c.y + 1, c.z) || w.getBlockMetadata(c.x, c.y, c.z) != 0)) continue;
                    h = c;
                    break;
                }
                if (h == null) {
                    why = "no more " + on + " within " + radius + " blocks" + (skip.isEmpty() ? "" : " that could be used (" + skip.size() + " could not)");
                    break;
                }
                skip.add(Burrow.key(h.x, h.y, h.z));
                x = h.x;
                y = h.y;
                z = h.z;
                Map<String, Integer> was = Inv.totals(p());
                String not = null;
                try {
                    Map<String, Object> r = one(1);
                    if (!ok(r)) not = String.valueOf(r.get("error"));
                    else if (Inv.totals(p())
                        .equals(was)) not = "nothing came of it";
                } catch (Failed e) {
                    not = String.valueOf(e.answer.get("error"));
                }
                if (not != null) {
                    if (failed.size() < 6) failed.add(h.x + " " + h.y + " " + h.z + ": " + not);
                    continue;
                }
                done++;
                used.add(new int[] { h.x, h.y, h.z });
            }
            Map<String, Integer> now = Inv.totals(p());
            Map<String, Object> m = why == null ? Agent.yes() : Agent.no(why);
            m.put("times", done);
            m.put("at", used);
            if (!failed.isEmpty()) m.put("failed", failed);
            m.put("gained", Inv.gained(before, now));
            m.put("lost", Inv.gained(now, before));
            return m;
        }

        @Override
        Map<String, Object> run() {
            return on != null ? each() : one(times);
        }

        private Map<String, Object> one(int times) {
            World w = w();
            Block b = w.getBlock(x, y, z);
            if (b.isAir(w, x, y, z)) throw new Failed("there is no block at " + x + " " + y + " " + z);
            String id = Agent.blockName(b);
            Map<String, Integer> before = Inv.totals(p());
            say("going to " + id);
            shut();
            Map<String, Object> r = approach(x, y, z, budget);
            if (!ok(r)) return r;
            int done = 0;
            int window = p().openContainer.windowId;
            for (int i = 0; i < times; i++) {
                if (with == null) freeHand();
                else if (!Inv.hold(a, with)) {
                    if (i == 0) throw new Failed("carries no " + with);
                    break;
                }
                pause(2);
                net.minecraft.util.MovingObjectPosition hit = Agent.sight(w, a.eye(), x, y, z, a.reach(), side, null);
                if (hit == null) throw new Failed("the " + id + " at " + x + " " + y + " " + z + " is not in sight");
                a.look(hit.hitVec.xCoord, hit.hitVec.yCoord, hit.hitVec.zCoord);
                pause(2);
                net.minecraft.item.ItemStack held = p().inventory.getCurrentItem();
                say("using " + (held == null ? "a hand" : Spec.label(held)) + " on " + id);
                if (b.getMaterial()
                    .isLiquid()) {
                    if (held == null) throw new Failed("nothing in hand to use on " + id);
                    Packets.useItem(a.handler, held);
                } else Packets.place(a.handler, x, y, z, hit.sideHit, held, (float) (hit.hitVec.xCoord - x), (float) (hit.hitVec.yCoord - y), (float) (hit.hitVec.zCoord - z));
                Packets.swing(a.handler);
                pause(4);
                done++;
                if (!ownWindow()) break;
                b = w.getBlock(x, y, z);
                if (b.isAir(w, x, y, z)) break;
            }
            Map<String, Integer> now = Inv.totals(p());
            Map<String, Object> m = Agent.yes();
            m.put("times", done);
            m.put("gained", Inv.gained(before, now));
            m.put("lost", Inv.gained(now, before));
            boolean opened = !ownWindow() && p().openContainer.windowId != window;
            m.put("opened", opened);
            if (opened) m.put("window", a.window());
            m.put("sleeping", p().isPlayerSleeping());
            return m;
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
        /** Where to look about, if not about the agent: [x, y, z]. */
        double[] near;
        /** The uses a wearing tool is left with: the getting ends there (enough to break a way home with). */
        int spare = 10;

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
            if (near != null && Math.max(Math.abs(p().posX - near[0]), Math.abs(p().posZ - near[2])) > Math.max(8, radius / 2)) {
                // The place is elsewhere: first the way there (what is far is not loaded, and cannot be looked for).
                say("going to " + Agent.r(near[0]) + " " + Agent.r(near[1]) + " " + Agent.r(near[2]));
                Map<String, Object> r = travel(Pathfinder.near(near[0], null, near[2], 6D), near[0], null, near[2], "the place", Math.max(600, ticks / 2));
                if (!ok(r) && Math.max(Math.abs(p().posX - near[0]), Math.abs(p().posZ - near[2])) > radius) {
                    r.put("error", "could not come to the place: " + r.get("error"));
                    return r;
                }
            }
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
                    Scan.Found f = near == null ? Scan.find(p(), block, radius, y0, y1, 200 + skip.size(), !buried)
                        : Scan.find(w, near[0], near[1], near[2], block, radius, y0, y1, 200 + skip.size(), !buried);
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
                    // (What lies under much ground is dearer than what is as far off in the open: the ground has to be
                    // dug through, as far as the agent is not already down there with it.)
                    double dx = c.x + 0.5D - p.posX, dy = c.y - p.posY, dz = c.z + 0.5D - p.posZ, d = Math.sqrt(dx * dx + dy * dy * 2D + dz * dz);
                    double cover = Math.max(0, w.getHeightValue(c.x, c.z) - 1 - c.y);
                    d += 3D * Math.min(cover, d);
                    if (d < best) {
                        best = d;
                        h = c;
                    }
                }
                hits.remove(h);
                String id = Agent.blockName(h.block);
                // (What nothing carried gets the drops of is not gone to: a pick worn out ends the getting here.)
                if (!Inv.best(p, h.x, h.y, h.z).harvests) {
                    skip.add(Burrow.key(h.x, h.y, h.z));
                    lastWhy = "nothing carried gets the drops of " + id + " (it wants a " + h.block.getHarvestTool(w.getBlockMetadata(h.x, h.y, h.z)) + " of level "
                        + h.block.getHarvestLevel(w.getBlockMetadata(h.x, h.y, h.z)) + ")";
                    continue;
                }
                Inv.Tool tool = Inv.best(p, h.x, h.y, h.z);
                if (tool.slot >= 0 && spare > 0 && Inv.left(p.inventory.mainInventory[tool.slot]) <= spare) {
                    ItemStack worn = p.inventory.mainInventory[tool.slot];
                    ended = "the " + worn.getDisplayName() + " is all but worn out (" + Inv.left(worn) + " uses left in it): to be mended, or another brought";
                    break;
                }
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

    /**
     * Eat of what is carried till fed: each thing to eat taken in hand and eaten, the most filling first, while the
     * hunger has room for it.
     */
    static final class Eat extends Skill {

        private final Spec what;
        private final int upTo;

        Eat(Spec what, int upTo) {
            super("eat");
            this.what = what;
            this.upTo = upTo;
        }

        @Override
        Map<String, Object> run() {
            Map<String, Integer> before = Inv.totals(p());
            int was = p().getFoodStats().getFoodLevel(), meals = 0;
            String ended = null;
            while (p().getFoodStats().getFoodLevel() < upTo) {
                int slot = -1, best = 0;
                ItemStack[] inv = p().inventory.mainInventory;
                for (int i = 0; i < inv.length; i++) {
                    ItemStack st = inv[i];
                    if (st == null || !(st.getItem() instanceof net.minecraft.item.ItemFood) || what != null && !what.matches(st)) continue;
                    int heal = Math.max(1, ((net.minecraft.item.ItemFood) st.getItem()).func_150905_g(st));
                    if (heal > best) {
                        best = heal;
                        slot = i;
                    }
                }
                if (slot < 0) {
                    ended = meals == 0 ? "nothing to eat is carried" + (what == null ? "" : " (of " + what + ")") : "no more to eat is carried";
                    break;
                }
                shut();
                Inv.hold(a, slot);
                pause(2);
                int food = p().getFoodStats().getFoodLevel(), n = inv[p().inventory.currentItem] == null ? 0 : inv[p().inventory.currentItem].stackSize;
                say("eating " + p().inventory.getCurrentItem().getDisplayName() + " (hunger " + food + " of 20)");
                sub(new Tasks.UseItem(0));
                pause(2);
                ItemStack now = p().inventory.getCurrentItem();
                if ((now == null ? 0 : now.stackSize) >= n && p().getFoodStats().getFoodLevel() <= food) {
                    ended = "it would not go down (hunger " + food + " of 20)";
                    break;
                }
                meals++;
            }
            Map<String, Object> m = ended == null || meals > 0 ? Agent.yes() : Agent.no(ended);
            if (ended != null && meals > 0) m.put("note", ended);
            m.put("ate", Inv.gained(Inv.totals(p()), before));
            m.put("food", p().getFoodStats().getFoodLevel());
            m.put("was", was);
            return m;
        }
    }
}
