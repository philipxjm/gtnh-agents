package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/**
 * A store: the chests standing about a place, and what the agents remember of them. Nothing is known of a chest till
 * one of them has had it open; what was seen then is remembered by them all (as a team tells each other), and that is
 * what says which chest to go to. The taking and the putting are done by hand, in the chest's window.
 */
final class Store {

    private Store() {}

    /** What a chest held when last it was open. */
    static final class Seen {

        final List<ItemStack> stacks = new ArrayList<>();
        int slots, free;
        long when;
        /** What stood there then (another thing standing there now is not what was seen). */
        net.minecraft.block.Block block;

        int count(Spec what) {
            int n = 0;
            for (ItemStack st : stacks) if (what.matches(st)) n += st.stackSize;
            return n;
        }
    }

    private static final Map<String, Seen> SEEN = new LinkedHashMap<>();
    private static Spec chests;

    static Spec chests() {
        if (chests == null) chests = new Spec("minecraft:chest|minecraft:trapped_chest");
        return chests;
    }

    private static String key(World w, int x, int y, int z) {
        return w.provider.dimensionId + ":" + x + ":" + y + ":" + z;
    }

    static Seen seen(World w, int x, int y, int z) {
        Seen s = SEEN.get(key(w, x, y, z));
        if (s != null && s.block != w.getBlock(x, y, z)) {
            SEEN.remove(key(w, x, y, z));
            return null;
        }
        return s;
    }

    /** An open window looked over: what the thing at a place holds now. */
    static void saw(Agent a, int x, int y, int z) {
        Container c = a.player.openContainer;
        if (c == null || c == a.player.inventoryContainer) return;
        Seen s = new Seen();
        for (Object o : c.inventorySlots) {
            Slot slot = (Slot) o;
            if (a.mine(slot) != null) continue;
            s.slots++;
            ItemStack st = slot.getStack();
            if (st == null) s.free++;
            else s.stacks.add(st.copy());
        }
        s.when = a.player.worldObj.getTotalWorldTime();
        s.block = a.player.worldObj.getBlock(x, y, z);
        SEEN.put(key(a.player.worldObj, x, y, z), s);
    }

    /** The chests about a place, the nearest to it first. */
    static List<Scan.Hit> about(World w, double[] c, int radius, Spec in) {
        int y = Terrain.floor(c[1]);
        List<Scan.Hit> hits = new ArrayList<>(Scan.find(w, c[0], c[1], c[2], in, radius, y - 12, y + 12, 128, false).hits);
        Collections.sort(hits);
        return hits;
    }

    /** What is remembered of the chests about a place: each one's, and the sum. */
    static Map<String, Object> told(World w, double[] c, int radius, Spec in) {
        Map<String, Integer> all = new TreeMap<>();
        List<Object> each = new ArrayList<>();
        int unseen = 0, free = 0;
        for (Scan.Hit h : about(w, c, radius, in)) {
            Seen s = seen(w, h.x, h.y, h.z);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("at", new int[] { h.x, h.y, h.z });
            if (s == null) {
                unseen++;
                e.put("seen", false);
            } else {
                Map<String, Integer> has = new TreeMap<>();
                for (ItemStack st : s.stacks) {
                    String k = Spec.key(st);
                    has.merge(k, st.stackSize, Integer::sum);
                    all.merge(k, st.stackSize, Integer::sum);
                }
                e.put("free", s.free);
                e.put("holds", has);
                free += s.free;
            }
            each.add(e);
        }
        Map<String, Object> m = Agent.yes();
        m.put("chests", each.size());
        m.put("notOpenedYet", unseen);
        m.put("freeSlots", free);
        m.put("holds", all);
        m.put("each", each);
        return m;
    }

    /**
     * Fetch things out of the chests about a place: for each kind the chests remembered to hold it (the fullest
     * first), then those no one has opened yet; opened, and taken from, till there is enough.
     */
    static final class Fetch extends Skill {

        private final List<Tend.Move> takes;
        private final double[] near;
        private final int radius;
        private final Spec in;

        Fetch(List<Tend.Move> takes, double[] near, int radius, Spec in) {
            super("fetch");
            this.takes = takes;
            this.near = near;
            this.radius = radius;
            this.in = in;
        }

        @Override
        Map<String, Object> run() {
            final World w = w();
            double[] c = near != null ? near : new double[] { p().posX, p().posY, p().posZ };
            Map<String, Integer> before = Inv.totals(p());
            List<Scan.Hit> chests = about(w, c, radius, in);
            if (chests.isEmpty()) throw new Failed("no chest within " + radius + " blocks of " + Agent.r(c[0]) + " " + Agent.r(c[1]) + " " + Agent.r(c[2]));
            List<String> notes = new ArrayList<>();
            int opened = 0;
            boolean full = false;
            for (final Tend.Move t : takes) {
                int got = 0;
                List<Scan.Hit> order = new ArrayList<>();
                for (Scan.Hit h : chests) {
                    Seen s = seen(w, h.x, h.y, h.z);
                    if (s == null || s.count(t.what) > 0) order.add(h);
                }
                Collections.sort(order, new Comparator<Scan.Hit>() {

                    @Override
                    public int compare(Scan.Hit a, Scan.Hit b) {
                        Seen sa = seen(w, a.x, a.y, a.z), sb = seen(w, b.x, b.y, b.z);
                        return Integer.compare(sb == null ? 0 : sb.count(t.what), sa == null ? 0 : sa.count(t.what));
                    }
                });
                for (Scan.Hit h : order) {
                    if (got >= t.count) break;
                    say("fetching " + t.what + " from the chest at " + h.x + " " + h.y + " " + h.z + " (" + got + (t.count == Tend.ALL ? "" : " of " + t.count) + ")");
                    try {
                        open(h.x, h.y, h.z);
                    } catch (Failed e) {
                        notes.add("the chest at " + h.x + " " + h.y + " " + h.z + ": " + e.answer.get("error"));
                        continue;
                    }
                    opened++;
                    int came = take(t.what, t.count == Tend.ALL ? Tend.ALL : t.count - got, -1);
                    got += came;
                    shut();
                    if (came == 0 && Inv.freeSlots(p()) == 0) {
                        full = true;
                        break;
                    }
                }
                if (t.count == Tend.ALL ? got == 0 : got < t.count) notes.add("got " + got + (t.count == Tend.ALL ? "" : " of " + t.count) + " " + t.what);
            }
            Map<String, Object> m = notes.isEmpty() ? Agent.yes()
                : Agent.no((full ? "no room is left to carry more: " : "the chests about hold no more: ") + String.join("; ", notes));
            m.put("got", Inv.gained(before, Inv.totals(p())));
            m.put("opened", opened);
            return m;
        }
    }

    /**
     * Put what is carried away into the chests about a place: each kind into a chest remembered to hold it already,
     * then into one with room, then into one no one has opened yet.
     */
    static final class Stow extends Skill {

        private final List<Spec> what;
        private final Spec except;
        private final double[] near;
        private final int radius;
        private final Spec in;

        /** 'what' empty: all that stacks (tools, buckets and books are kept), but for 'except'. */
        Stow(List<Spec> what, Spec except, double[] near, int radius, Spec in) {
            super("stow");
            this.what = what;
            this.except = except;
            this.near = near;
            this.radius = radius;
            this.in = in;
        }

        private boolean goes(ItemStack st) {
            if (st == null) return false;
            if (except != null && except.matches(st)) return false;
            if (what.isEmpty()) return st.getMaxStackSize() > 1;
            for (Spec s : what) if (s.matches(st)) return true;
            return false;
        }

        private int left() {
            int n = 0;
            for (ItemStack st : p().inventory.mainInventory) if (goes(st)) n += st.stackSize;
            return n;
        }

        @Override
        Map<String, Object> run() {
            final World w = w();
            double[] c = near != null ? near : new double[] { p().posX, p().posY, p().posZ };
            Map<String, Integer> before = Inv.totals(p());
            int all = left();
            if (all == 0) {
                Map<String, Object> m = Agent.yes();
                m.put("put", new LinkedHashMap<String, Integer>());
                m.put("note", "nothing of that is carried");
                return m;
            }
            List<Scan.Hit> chests = about(w, c, radius, in);
            if (chests.isEmpty()) throw new Failed("no chest within " + radius + " blocks of " + Agent.r(c[0]) + " " + Agent.r(c[1]) + " " + Agent.r(c[2]));
            // Three rounds: chests that hold a kind carried, chests with room, chests not opened yet.
            java.util.Set<Long> done = new java.util.HashSet<>();
            int opened = 0;
            for (int round = 0; round < 3 && left() > 0; round++) for (Scan.Hit h : chests) {
                if (left() == 0) break;
                if (done.contains(Burrow.key(h.x, h.y, h.z))) continue;
                Seen s = seen(w, h.x, h.y, h.z);
                boolean fits;
                if (round == 0) fits = s != null && shares(s);
                else if (round == 1) fits = s != null && s.free > 0;
                else fits = s == null;
                if (!fits) continue;
                done.add(Burrow.key(h.x, h.y, h.z));
                say("stowing in the chest at " + h.x + " " + h.y + " " + h.z + " (" + left() + " things left)");
                try {
                    open(h.x, h.y, h.z);
                } catch (Failed e) {
                    continue;
                }
                opened++;
                int[] own = owns();
                // (In the first round only the kinds the chest holds: like to like.)
                for (int i = 0; i < 36; i++) {
                    if (own[i] < 0) continue;
                    ItemStack st = in(own[i]);
                    if (!goes(st)) continue;
                    if (round == 0 && !holds(seen(w, h.x, h.y, h.z), st)) continue;
                    click(own[i], 0, 1);
                }
                shut();
            }
            int left = left();
            Map<String, Object> m = left == 0 ? Agent.yes() : Agent.no("no room in the chests about for " + left + " of the " + all + " things (" + chests.size() + " chests)");
            m.put("put", Inv.gained(Inv.totals(p()), before));
            m.put("opened", opened);
            return m;
        }

        private boolean shares(Seen s) {
            for (ItemStack st : p().inventory.mainInventory) if (goes(st) && holds(s, st)) return true;
            return false;
        }

        private boolean holds(Seen s, ItemStack kind) {
            if (s == null) return false;
            for (ItemStack st : s.stacks) if (st.isItemEqual(kind) && (st.stackSize < st.getMaxStackSize() || s.free > 0)) return true;
            return false;
        }
    }
}
