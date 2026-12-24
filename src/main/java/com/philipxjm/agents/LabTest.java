package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import net.minecraft.block.Block;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One test on a plot: so many ticks, things done in them at their times (fed, broken, rained on), and what must be so at
 * the end. A build that lost a block or blew up has failed whatever it made.
 */
final class LabTest {

    /** Ticks left to a plot before the first: a machine just placed or loaded takes nothing in for its first few. */
    private static final int SETTLE = 20;

    private static final class Step {

        JsonObject act;
        int from, every, until, times;
        long moved, asked;
        String error;
    }

    private static final class Expect {

        JsonObject o;
        int[] at;
        Spec items;
        String fluid, field, block;
        double min = Double.NEGATIVE_INFINITY, max = Double.POSITIVE_INFINITY, got;
        int met = -1;
        boolean gone;

        boolean good() {
            return !gone && got >= min && got <= max;
        }
    }

    final Lab.Plot plot;
    final int ticks;
    int age = -SETTLE;
    boolean rain;
    private boolean rained, fed;
    private final List<Step> steps = new ArrayList<>();
    private final List<Expect> expects = new ArrayList<>();
    private final Map<Long, String> stood = new LinkedHashMap<>();
    private final Set<Long> touched = new HashSet<>();
    private final List<int[]> blasts = new ArrayList<>();
    private int blastsAll;
    private final boolean lossy;
    volatile Map<String, Object> answer;
    final CompletableFuture<Map<String, Object>> done = new CompletableFuture<>();

    LabTest(Lab.Plot plot, JsonObject q) {
        this.plot = plot;
        ticks = q.has("ticks") ? q.get("ticks").getAsInt() : 1200;
        if (ticks < 1 || ticks > 72000) throw new IllegalArgumentException("ticks: 1 to 72000");
        lossy = q.has("loss") && q.get("loss").getAsBoolean();
        for (JsonObject o : list(q, "steps")) {
            Step s = new Step();
            s.act = o;
            String word = LabHands.word(o);
            if (!word.equals("rain")) {
                int[] a = plot.cell(o, "at"), b = o.has("to") ? plot.cell(o, "to") : a;
                if (word.equals("place") || word.equals("use")) for (int x = Math.min(a[0], b[0]); x <= Math.max(a[0], b[0]); x++) for (int y = Math.min(a[1], b[1]); y <= Math.max(a[1], b[1]); y++) for (int z = Math.min(a[2], b[2]); z <= Math.max(a[2], b[2]); z++) touched.add(cell(x, y, z));
            }
            s.from = o.has("tick") ? o.get("tick").getAsInt() : 0;
            s.every = o.has("every") ? o.get("every").getAsInt() : 0;
            s.until = o.has("until") ? o.get("until").getAsInt() : ticks;
            if (s.from < 0 || s.from >= ticks || s.every < 0) throw new IllegalArgumentException("steps: tick is 0 to " + (ticks - 1) + ", every 1 or more");
            steps.add(s);
        }
        for (JsonObject o : list(q, "expect")) {
            Expect e = new Expect();
            e.o = o;
            if (o.has("at")) e.at = plot.cell(o, "at");
            int kinds = 0;
            if (o.has("item")) {
                e.items = new Spec(o.get("item").getAsString());
                kinds++;
            }
            if (o.has("fluid")) {
                e.fluid = LabHands.fluid(o.get("fluid").getAsString()).getName();
                kinds++;
            }
            if (o.has("field")) {
                e.field = o.get("field").getAsString();
                kinds++;
            }
            if (o.has("block")) {
                e.block = o.get("block").getAsString();
                e.items = e.block.equals("air") ? null : new Spec(e.block);
                kinds++;
            }
            if (kinds != 1) throw new IllegalArgumentException("expect: each has one of item, fluid, field or block");
            if (e.at == null && (e.field != null || e.block != null)) throw new IllegalArgumentException("expect: a field or a block needs its 'at'");
            if (o.has("min")) e.min = o.get("min").getAsDouble();
            if (o.has("max")) e.max = o.get("max").getAsDouble();
            if (!o.has("min") && !o.has("max")) e.min = 1;
            expects.add(e);
        }
        if (expects.isEmpty()) throw new IllegalArgumentException("expect: at least one thing that must be so at the end");
    }

    private static List<JsonObject> list(JsonObject q, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (!q.has(key)) return out;
        if (!q.get(key).isJsonArray()) throw new IllegalArgumentException(key + " must be a list");
        JsonArray a = q.getAsJsonArray(key);
        for (JsonElement e : a) {
            if (!e.isJsonObject()) throw new IllegalArgumentException(key + ": each is an object");
            out.add(e.getAsJsonObject());
        }
        return out;
    }

    private long cell(int x, int y, int z) {
        return (long) (y - plot.y) * Lab.SIZE * Lab.SIZE + (long) (z - plot.z) * Lab.SIZE + (x - plot.x);
    }

    void tick() {
        if (age < 0) {
            if (++age == 0) begin();
            else return;
        }
        for (Step s : steps) {
            if (age < s.from || age > s.until || (s.every == 0 ? age != s.from : (age - s.from) % s.every != 0)) continue;
            try {
                long n = LabHands.act(plot, s.act);
                s.times++;
                s.moved += n;
                s.asked += LabHands.asked(s.act);
                if (s.act.has("rain")) rain = n > 0;
            } catch (RuntimeException e) {
                // (A step that cannot be done is told and does not end the test: a feed into a machine that blew up.)
                if (s.error == null) s.error = "tick " + age + ": " + (e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }
        rained |= Lab.INSTANCE.raining();
        age++;
        if (age % 10 == 0 || age >= ticks) read();
        if (age >= ticks) end(null);
    }

    private void begin() {
        WorldServer w = LabWorld.get();
        for (int x = plot.x; x < plot.x + Lab.SIZE; x++) for (int z = plot.z; z < plot.z + Lab.SIZE; z++) for (int y = plot.y; y < plot.y + Lab.HIGH; y++) {
            Block b = w.getBlock(x, y, z);
            if (b != net.minecraft.init.Blocks.air && !b.getMaterial().isReplaceable()) stood.put(cell(x, y, z), Agent.blockName(b));
        }
        fed = true;
    }

    void blast(int[] at) {
        blastsAll++;
        if (blasts.size() < 5) blasts.add(at);
    }

    @SuppressWarnings("unchecked")
    private void read() {
        WorldServer w = LabWorld.get();
        List<TileEntity> all = null;
        for (Expect e : expects) {
            e.gone = false;
            if (e.block != null) {
                Block b = w.getBlock(e.at[0], e.at[1], e.at[2]);
                e.got = (e.items == null ? b == net.minecraft.init.Blocks.air : e.items.matches(w, e.at[0], e.at[1], e.at[2], b, w.getBlockMetadata(e.at[0], e.at[1], e.at[2]))) ? 1 : 0;
            } else if (e.field != null) {
                TileEntity te = w.getTileEntity(e.at[0], e.at[1], e.at[2]);
                Object v = te == null ? null : LabHands.numbers(te).get(e.field);
                e.gone = v == null;
                e.got = v instanceof Boolean ? (Boolean) v ? 1 : 0 : v instanceof Number ? ((Number) v).doubleValue() : 0;
            } else {
                List<TileEntity> in;
                if (e.at != null) {
                    in = new ArrayList<>();
                    TileEntity te = w.getTileEntity(e.at[0], e.at[1], e.at[2]);
                    if (te != null) in.add(te);
                    e.gone = te == null;
                } else {
                    if (all == null) {
                        all = new ArrayList<>();
                        for (int cx = plot.x >> 4; cx < plot.x + Lab.SIZE >> 4; cx++) for (int cz = plot.z >> 4; cz < plot.z + Lab.SIZE >> 4; cz++) for (Object te : w.getChunkFromChunkCoords(cx, cz).chunkTileEntityMap.values()) if (plot.holds(((TileEntity) te).xCoord, ((TileEntity) te).yCoord, ((TileEntity) te).zCoord)) all.add((TileEntity) te);
                    }
                    in = all;
                }
                double n = 0;
                for (TileEntity te : in) {
                    if (e.fluid != null) {
                        for (FluidStack f : LabHands.tanks(te)) if (f.getFluid().getName().equals(e.fluid)) n += f.amount;
                    } else if (te instanceof IInventory) {
                        IInventory inv = (IInventory) te;
                        for (int i = 0; i < inv.getSizeInventory(); i++) {
                            ItemStack st = inv.getStackInSlot(i);
                            if (e.items.matches(st)) n += st.stackSize;
                        }
                    }
                }
                e.got = n;
            }
            if (e.good()) {
                if (e.met < 0) e.met = age;
            } else e.met = -1;
        }
    }

    /** Over: with null, run to its last tick and judged; else ended before that, for the reason given, and not passed. */
    void end(String why) {
        if (answer != null) return;
        rain = false;
        Map<String, Object> m = Agent.yes();
        List<String> wrong = new ArrayList<>();
        if (why != null) wrong.add(why);
        List<Object> told = new ArrayList<>();
        for (Expect e : expects) {
            Map<String, Object> t = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> k : e.o.entrySet()) t.put(k.getKey(), k.getValue());
            t.put("got", e.gone ? null : e.got);
            t.put("good", why == null && e.good());
            // Since when it has been so without a break (looked at every 10 ticks).
            if (e.met >= 0) t.put("since", e.met);
            told.add(t);
            if (why == null && !e.good()) {
                String what = e.block != null ? "block " + e.block : e.field != null ? e.field : e.fluid != null ? e.fluid : e.items.toString();
                wrong.add((e.gone ? "no " : Agent.r(e.got) + " ") + what);
            }
        }
        List<Object> lost = new ArrayList<>();
        int gone = 0;
        if (fed && why == null) {
            WorldServer w = LabWorld.get();
            for (Map.Entry<Long, String> s : stood.entrySet()) {
                long c = s.getKey();
                int x = (int) (c % Lab.SIZE), z = (int) (c / Lab.SIZE % Lab.SIZE), y = (int) (c / (Lab.SIZE * Lab.SIZE));
                if (touched.contains(c) || !w.isAirBlock(plot.x + x, plot.y + y, plot.z + z)) continue;
                gone++;
                if (lost.size() < 20) lost.add(s.getValue() + " at " + x + " " + y + " " + z);
            }
        }
        if (!lossy && blastsAll > 0) wrong.add(0, "blew up");
        else if (!lossy && gone > 0) wrong.add(0, "lost " + gone + " blocks");
        List<Object> done = new ArrayList<>();
        for (Step s : steps) {
            Map<String, Object> t = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> k : s.act.entrySet()) t.put(k.getKey(), k.getValue());
            t.put("times", s.times);
            if (s.asked > 0) {
                t.put("asked", s.asked);
                t.put("wentIn", s.moved);
            } else if (s.times > 0) t.put("did", s.moved);
            if (s.error != null) t.put("error", s.error);
            done.add(t);
        }
        boolean passed = wrong.isEmpty();
        m.put("plot", plot.name);
        m.put("passed", passed);
        if (!passed) m.put("why", wrong);
        m.put("ticks", Math.max(0, age));
        m.put("expect", told);
        m.put("steps", done);
        if (gone > 0) {
            m.put("lost", gone);
            m.put("lostBlocks", lost);
        }
        if (blastsAll > 0) {
            m.put("explosions", blastsAll);
            m.put("explodedAt", blasts);
        }
        if (rained) m.put("rained", true);
        answer = m;
        AgentLog.info("lab: " + plot.name + (passed ? " passed" : " failed: " + String.join("; ", wrong)));
        if (LabWorld.on) try {
            Lab.INSTANCE.light(plot, passed ? Lab.Light.PASSED : Lab.Light.FAILED, passed ? expects.size() + " of " + expects.size() + " in " + age + " ticks" : wrong.get(0));
        } catch (RuntimeException e) {
            AgentLog.error("lighting " + plot.name, e);
        }
        this.done.complete(m);
    }
}
