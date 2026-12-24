package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * One visit to a block with a window (a chest, a furnace, a machine, a table of parts): gone to and opened, things
 * taken out of it, things carried put into it, and what it then holds told. Slots by number for a window with places
 * that mean something (a furnace's fuel); by kind alone where the window sorts for itself (a chest).
 */
final class Tend extends Skill {

    static final int ALL = Integer.MAX_VALUE;

    /** A thing to move: of a kind (null: whatever is there), so many, from or to a slot of the window (-1: any). */
    static final class Move {

        final Spec what;
        final int count, slot;

        Move(Spec what, int count, int slot) {
            this.what = what;
            this.count = count;
            this.slot = slot;
        }
    }

    private final int x, y, z;
    private final List<Move> takes, puts;
    private final boolean keep;
    /** What to take once the things are put in (what a table of parts then makes), each waited for a little. */
    List<Move> then = new ArrayList<>();

    Tend(int x, int y, int z, List<Move> takes, List<Move> puts, boolean keep) {
        super("tend");
        this.x = x;
        this.y = y;
        this.z = z;
        this.takes = takes;
        this.puts = puts;
        this.keep = keep;
    }

    @Override
    Map<String, Object> run() {
        Map<String, Integer> before = Inv.totals(p());
        mustHaveSeen(x, y, z);
        say("going to the " + Agent.blockName(w().getBlock(x, y, z)) + " at " + x + " " + y + " " + z);
        open(x, y, z);
        List<String> notes = new ArrayList<>();
        for (Move t : takes) {
            int got = take(t.what, t.count, t.slot);
            if (t.count != ALL && got < t.count) notes.add("took " + got + " of " + t.count + " " + (t.what == null ? "from slot " + t.slot : t.what));
        }
        String none = null;
        for (Move m : puts) {
            int put = put(m.what, m.count, m.slot);
            // (Nothing at all of a thing put in: the visit has not done what it came for.)
            if (put == 0 && none == null) none = "nothing of " + m.what + " went in" + (m.slot < 0 ? "" : " (slot " + m.slot + ")");
            if (put < (m.count == ALL ? 1 : m.count)) notes.add("put " + put + (m.count == ALL ? "" : " of " + m.count) + " " + m.what + (m.slot < 0 ? "" : " into slot " + m.slot));
        }
        pause(2);
        boolean first = true;
        for (Move t : then) {
            int got = 0;
            // (The first of them is waited for: a thing being made; the rest are there by then, or are not coming.)
            for (int tries = 0; tries < (first ? 10 : 1) && got < (t.count == ALL ? 1 : t.count); tries++) {
                got += take(t.what, t.count == ALL ? ALL : t.count - got, t.slot);
                if (got < (t.count == ALL ? 1 : t.count)) pause(4);
            }
            first = false;
            if (got < (t.count == ALL ? 1 : t.count)) notes.add("then took " + got + (t.count == ALL ? "" : " of " + t.count) + " " + (t.what == null ? "from slot " + t.slot : t.what));
        }
        Map<String, Integer> now = Inv.totals(p());
        Map<String, Object> m = none == null ? Agent.yes() : Agent.no(none);
        m.put("took", Inv.gained(before, now));
        m.put("put", Inv.gained(now, before));
        m.put("holds", theirs());
        if (!notes.isEmpty()) m.put("short", notes);
        if (!keep) shut();
        return m;
    }

    /** What the opened thing holds: its own slots that are not empty. */
    List<Object> theirs() {
        List<Object> out = new ArrayList<>();
        Container c = win();
        for (int i = 0; i < c.inventorySlots.size(); i++) {
            Slot s = (Slot) c.inventorySlots.get(i);
            ItemStack st = s.getStack();
            if (st == null || a.mine(s) != null) continue;
            Map<String, Object> e = Agent.stack(st);
            e.put("slot", i);
            out.add(e);
        }
        return out;
    }
}
