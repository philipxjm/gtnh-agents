package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityFurnace;

/**
 * Smelt what is carried in the furnaces standing near: shared out between those free for it, each given the fuel its
 * share takes, and what any of them has done taken out on the way. Staying ('stay') it waits by them and brings the
 * lot out; otherwise the furnaces are left burning, and a later order (with nothing to smelt) fetches what they made.
 */
final class Smelt extends Skill {

    private static Spec furnaceSpec;

    private final Spec what, fuel;
    private final int n, radius, ticks;
    private final boolean stay;

    Smelt(Spec what, int n, Spec fuel, int radius, boolean stay, int ticks) {
        super("smelt");
        this.what = what;
        this.n = n;
        this.fuel = fuel;
        this.radius = radius;
        this.stay = stay;
        this.ticks = ticks;
    }

    private TileEntityFurnace tile(int[] f) {
        TileEntity te = w().getTileEntity(f[0], f[1], f[2]);
        return te instanceof TileEntityFurnace ? (TileEntityFurnace) te : null;
    }

    private List<int[]> furnaces() {
        if (furnaceSpec == null) furnaceSpec = new Spec("minecraft:furnace|minecraft:lit_furnace");
        EntityPlayerMP p = p();
        int y = Terrain.floor(p.posY);
        List<int[]> out = new ArrayList<>();
        for (Scan.Hit h : Scan.find(p, furnaceSpec, radius, y - 8, y + 8, 64, false).hits) {
            int[] f = { h.x, h.y, h.z };
            if (tile(f) != null) out.add(f);
        }
        return out;
    }

    /** The furnaces in the order of a round that starts where the agent stands: each time the nearest left. */
    private List<int[]> round(List<int[]> of) {
        List<int[]> left = new ArrayList<>(of), out = new ArrayList<>();
        double x = p().posX, z = p().posZ;
        while (!left.isEmpty()) {
            int best = 0;
            double bd = Double.MAX_VALUE;
            for (int i = 0; i < left.size(); i++) {
                int[] f = left.get(i);
                double d = (f[0] + 0.5D - x) * (f[0] + 0.5D - x) + (f[2] + 0.5D - z) * (f[2] + 0.5D - z);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            int[] f = left.remove(best);
            out.add(f);
            x = f[0] + 0.5D;
            z = f[2] + 0.5D;
        }
        return out;
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a != null && b != null && a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    /** The first stack carried that the words name and a furnace makes something of. */
    private ItemStack feed() {
        for (ItemStack st : p().inventory.mainInventory) if (st != null && what.matches(st) && Recipes.smelted(st) != null) return st;
        return null;
    }

    private int carried(ItemStack kind) {
        int c = 0;
        for (ItemStack st : p().inventory.mainInventory) if (same(st, kind)) c += st.stackSize;
        return c;
    }

    @Override
    Map<String, Object> run() {
        Map<String, Integer> before = Inv.totals(p());
        List<int[]> all = furnaces();
        if (all.isEmpty()) throw new Failed("no furnace within " + radius + " blocks");
        int toLoad = 0;
        if (what != null) {
            if (Inv.count(p(), what) == 0) throw new Failed("carries no " + what);
            if (feed() == null) throw new Failed("a furnace makes nothing of " + what);
            for (ItemStack st : p().inventory.mainInventory) if (st != null && what.matches(st) && Recipes.smelted(st) != null) toLoad += st.stackSize;
            toLoad = Math.min(toLoad, n);
        }
        int loaded = 0, used = 0;
        boolean noFuel = false;
        List<String> notes = new ArrayList<>();
        List<int[]> lit = new ArrayList<>();
        List<int[]> order = round(all);
        for (int i = 0; i < order.size(); i++) {
            int[] f = order.get(i);
            TileEntityFurnace t = tile(f);
            if (t == null) continue;
            ItemStack in = t.getStackInSlot(0), out = t.getStackInSlot(2);
            ItemStack kind = loaded < toLoad ? feed() : null;
            // Free for this: nothing in it, or the same going in and the same coming out.
            boolean free = kind != null && (in == null || same(in, kind)) && (out == null || same(out, Recipes.smelted(kind)));
            if (out == null && !free) {
                if (in != null) lit.add(f);
                continue;
            }
            say("at the furnace at " + f[0] + " " + f[1] + " " + f[2] + (toLoad > 0 ? " (" + loaded + " of " + toLoad + " in)" : ""));
            try {
                open(f[0], f[1], f[2]);
            } catch (Failed e) {
                notes.add("the furnace at " + f[0] + " " + f[1] + " " + f[2] + ": " + e.answer.get("error"));
                continue;
            }
            if (in(2) != null) take(null, Tend.ALL, 2);
            if (free) {
                int room = 64 - (in == null ? 0 : in.stackSize), share = Math.min(room, (toLoad - loaded + (order.size() - i) - 1) / (order.size() - i));
                // (A furnace is not lit for an item or two when the rest fit one.)
                if (!stay && toLoad - loaded <= room && toLoad - loaded <= 16) share = toLoad - loaded;
                // No more than there is fire for.
                int fire = (burn(t) + t.furnaceCookTime) / 200 - (in == null ? 0 : in.stackSize);
                if (fire < share) {
                    if (fire <= 0 && !noFuel) notes.add("no more fuel (" + fuel + ") is carried");
                    noFuel = true;
                    share = Math.max(0, fire);
                }
                int had = carried(kind);
                Spec one = new Spec(Spec.key(kind));
                if (share > 0) put(one, share, 0);
                int went = had - carried(kind);
                loaded += went;
                if (went > 0) used++;
                String short_ = fuel(t);
                if (short_ != null) notes.add("the furnace at " + f[0] + " " + f[1] + " " + f[2] + ": " + short_);
            }
            shut();
            if (t.getStackInSlot(0) != null) lit.add(f);
        }
        if (what != null && loaded < toLoad && !noFuel) notes.add("only " + loaded + " of " + toLoad + " went in: the furnaces free for it are full");
        boolean timedOut = false;
        if (stay) {
            // By the furnaces till each has done (or gone out), then the round to bring it out.
            while (!lit.isEmpty()) {
                if (age > ticks) {
                    timedOut = true;
                    break;
                }
                say("waiting on " + lit.size() + " furnaces");
                pause(20);
                List<int[]> done = new ArrayList<>();
                for (int[] f : lit) {
                    TileEntityFurnace t = tile(f);
                    if (t == null || t.getStackInSlot(0) == null || !t.isBurning()) done.add(f);
                }
                if (done.size() < lit.size() && age <= ticks) continue;
                for (int[] f : round(lit)) {
                    TileEntityFurnace t = tile(f);
                    if (t == null) continue;
                    if (t.getStackInSlot(0) != null) notes.add("the furnace at " + f[0] + " " + f[1] + " " + f[2] + " went out with " + t.getStackInSlot(0).stackSize + " not smelted");
                    if (t.getStackInSlot(2) == null) continue;
                    try {
                        open(f[0], f[1], f[2]);
                        take(null, Tend.ALL, 2);
                        shut();
                    } catch (Failed e) {
                        notes.add("the furnace at " + f[0] + " " + f[1] + " " + f[2] + ": " + e.answer.get("error"));
                    }
                }
                lit.clear();
            }
        }
        Map<String, Integer> now = Inv.totals(p());
        Map<String, Object> m = timedOut ? Agent.no("out of time, with " + lit.size() + " furnaces still at it") : Agent.yes();
        if (what != null) {
            m.put("loaded", loaded);
            m.put("furnaces", used);
        }
        m.put("took", Inv.gained(before, now));
        if (!stay && !lit.isEmpty()) m.put("burning", lit.size());
        if (!notes.isEmpty()) m.put("notes", notes);
        if (what != null && loaded == 0) {
            m.put("ok", false);
            m.put("error", "nothing went in: " + (notes.isEmpty() ? "no furnace is free for it" : notes.get(0)));
        }
        return m;
    }

    /** The ticks of fire the open furnace has and the agent could give it: what burns in it, its fuel, and the fuel carried that goes with that. */
    private int burn(TileEntityFurnace t) {
        int ticks = t.furnaceBurnTime;
        ItemStack f = in(1);
        if (f != null) ticks += f.stackSize * TileEntityFurnace.getItemBurnTime(f);
        int room = f == null ? 64 : f.getMaxStackSize() - f.stackSize;
        ItemStack kind = f;
        for (ItemStack st : p().inventory.mainInventory) {
            if (st == null || !fuel.matches(st) || room <= 0) continue;
            int b = TileEntityFurnace.getItemBurnTime(st);
            if (b <= 0 || (kind != null && !same(kind, st))) continue;
            kind = st;
            int k = Math.min(room, st.stackSize);
            ticks += k * b;
            room -= k;
        }
        return ticks;
    }

    /** Give the open furnace the fuel for what is in it; null, or what is short. */
    private String fuel(TileEntityFurnace t) {
        ItemStack in = in(0);
        if (in == null) return null;
        int need = in.stackSize * 200 - t.furnaceCookTime - t.furnaceBurnTime;
        ItemStack f = in(1);
        if (f != null) need -= f.stackSize * TileEntityFurnace.getItemBurnTime(f);
        if (need <= 0) return null;
        int[] own = owns();
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int s = 0; s < 36 && need > 0; s++) {
            ItemStack st = own[s] < 0 ? null : in(own[s]);
            if (st == null || !fuel.matches(st)) continue;
            int burn = TileEntityFurnace.getItemBurnTime(st);
            if (burn <= 0 || (f != null && !same(f, st))) continue;
            int k = Math.min(st.stackSize, (need + burn - 1) / burn);
            int moved = move(own[s], 1, k);
            need -= moved * burn;
            if (moved > 0) f = in(1);
            seen.merge(Spec.label(st), moved, Integer::sum);
        }
        return need <= 0 ? null : "short of fuel for " + (need + 199) / 200 + " of the " + in.stackSize + " in it (" + fuel + ")";
    }
}
