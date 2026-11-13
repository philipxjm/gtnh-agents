package com.philipxjm.agents;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

/**
 * What the pack's machines make: GregTech's recipe maps, read as they stand on this server (a macerator's, a
 * compressor's, an alloy smelter's), for a planner that should look a thing up rather than be told it. And the names
 * of things: every item a recipe or the ore dictionary knows of, to be found by what it is called.
 */
final class Machines {

    private Machines() {}

    /** One recipe of a machine. */
    private static final class Entry {

        String machine;
        ItemStack[] in, out;
        FluidStack[] fin, fout;
        int[] chances;
        int ticks, eut;

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("machine", machine);
            List<String> o = new ArrayList<>();
            for (int i = 0; i < out.length; i++) if (out[i] != null) {
                o.add(out[i].stackSize + " " + Recipes.name(out[i]) + (chances != null && i < chances.length && chances[i] < 10000 ? " (" + chances[i] / 100 + "% of the time)" : ""));
            }
            for (FluidStack f : fout) if (f != null && f.getFluid() != null) o.add(f.amount + " mB " + f.getFluid().getName());
            m.put("makes", o);
            List<String> t = new ArrayList<>();
            for (ItemStack st : in) if (st != null) t.add(st.stackSize == 0 ? Recipes.name(st) + " (not used up)" : st.stackSize + " " + Recipes.name(st));
            for (FluidStack f : fin) if (f != null && f.getFluid() != null) t.add(f.amount + " mB " + f.getFluid().getName());
            m.put("takes", t);
            m.put("ticks", ticks);
            m.put("eut", eut);
            return m;
        }
    }

    private static List<Entry> all;
    private static Map<Item, List<Entry>> byOut, byIn;
    private static String failed;

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getField(name);
        f.setAccessible(true);
        return f;
    }

    private static synchronized void index() {
        if (all != null) return;
        List<Entry> list = new ArrayList<>();
        Map<Item, List<Entry>> out = new HashMap<>(), in = new HashMap<>();
        try {
            Class<?> maps = Class.forName("gregtech.api.recipe.RecipeMap"), rc = Class.forName("gregtech.api.util.GTRecipe");
            Field fi = field(rc, "mInputs"), fo = field(rc, "mOutputs"), ffi = field(rc, "mFluidInputs"), ffo = field(rc, "mFluidOutputs"), fc = field(rc, "mOutputChances");
            Field fd = field(rc, "mDuration"), fe = field(rc, "mEUt"), fh = field(rc, "mHidden"), ff = field(rc, "mFakeRecipe"), fen = field(rc, "mEnabled");
            Map<?, ?> named = (Map<?, ?>) maps.getField("ALL_RECIPE_MAPS")
                .get(null);
            for (Map.Entry<?, ?> e : named.entrySet()) {
                String machine = String.valueOf(e.getKey())
                    .replaceFirst("^gt\\.recipe\\.", "");
                Collection<?> recipes = (Collection<?>) e.getValue()
                    .getClass()
                    .getMethod("getAllRecipes")
                    .invoke(e.getValue());
                for (Object r : recipes) {
                    if (fh.getBoolean(r) || ff.getBoolean(r) || !fen.getBoolean(r)) continue;
                    Entry n = new Entry();
                    n.machine = machine;
                    n.in = nonNull((ItemStack[]) fi.get(r));
                    n.out = nonNull((ItemStack[]) fo.get(r));
                    n.fin = (FluidStack[]) ffi.get(r);
                    n.fout = (FluidStack[]) ffo.get(r);
                    if (n.fin == null) n.fin = new FluidStack[0];
                    if (n.fout == null) n.fout = new FluidStack[0];
                    n.chances = (int[]) fc.get(r);
                    n.ticks = fd.getInt(r);
                    n.eut = fe.getInt(r);
                    list.add(n);
                    for (ItemStack st : n.out) if (st != null && st.getItem() != null) out.computeIfAbsent(st.getItem(), k -> new ArrayList<>())
                        .add(n);
                    for (ItemStack st : n.in) if (st != null && st.getItem() != null) in.computeIfAbsent(st.getItem(), k -> new ArrayList<>())
                        .add(n);
                }
            }
            AgentLog.info("machine recipes: " + list.size() + " read of " + named.size() + " kinds of machine");
        } catch (Throwable t) {
            failed = "GregTech's recipes could not be read here (" + t + ")";
            AgentLog.info(failed);
        }
        byOut = out;
        byIn = in;
        all = list;
    }

    private static ItemStack[] nonNull(ItemStack[] a) {
        return a == null ? new ItemStack[0] : a;
    }

    /** Why nothing is told of machines, if nothing can be. */
    static String failed() {
        index();
        return failed;
    }

    /**
     * The machines' recipes that make what the words say (or, with 'of', that take it), those of the least power
     * first; 'machine' names one kind of machine to keep to.
     */
    static List<Map<String, Object>> recipes(Spec what, boolean of, String machine, int limit) {
        index();
        List<Entry> hits = new ArrayList<>();
        Map<Item, List<Entry>> by = of ? byIn : byOut;
        String only = machine == null ? null : machine.toLowerCase(Locale.ROOT);
        Map<Item, Map<Integer, Boolean>> asked = new HashMap<>();
        java.util.Set<Entry> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (List<Entry> es : by.values()) for (Entry e : es) {
            if (only != null && !e.machine.toLowerCase(Locale.ROOT)
                .contains(only)) continue;
            boolean hit = false;
            for (ItemStack st : of ? e.in : e.out) {
                if (st == null || st.getItem() == null) continue;
                // (A kind is asked about once: a name is slow to come by, and the same things recur in thousands of recipes.)
                Boolean is = asked.computeIfAbsent(st.getItem(), k -> new HashMap<>())
                    .get(st.getItemDamage());
                if (is == null) asked.get(st.getItem())
                    .put(st.getItemDamage(), is = what.matches(st));
                if (is) hit = true;
            }
            if (hit && seen.add(e)) hits.add(e);
        }
        hits.sort((a, b) -> a.eut != b.eut ? Integer.compare(a.eut, b.eut) : Integer.compare(a.ticks, b.ticks));
        List<Map<String, Object>> outs = new ArrayList<>();
        for (Entry e : hits) {
            if (outs.size() >= limit) break;
            outs.add(e.json());
        }
        if (hits.size() > limit) {
            Map<String, Object> more = new LinkedHashMap<>();
            more.put("more", hits.size() - limit);
            outs.add(more);
        }
        return outs;
    }

    // ------------------------------------------------------------------------------------------- names of things

    private static Map<String, String> names;

    private static void know(Map<String, String> m, ItemStack st) {
        if (st == null || st.getItem() == null) return;
        if (st.getItemDamage() == OreDictionary.WILDCARD_VALUE) st = new ItemStack(st.getItem(), 1, 0);
        String key = Spec.key(st);
        if (m.containsKey(key)) return;
        String label = Spec.label(st);
        if (!label.isEmpty()) m.put(key, label);
    }

    private static synchronized Map<String, String> names() {
        if (names != null) return names;
        index();
        Map<String, String> m = new TreeMap<>();
        for (Recipes.Entry e : Recipes.all()) {
            know(m, e.out);
            for (Object o : e.in) if (o != null) for (ItemStack st : Recipes.alternatives(o)) know(m, st);
        }
        for (String n : OreDictionary.getOreNames()) for (ItemStack st : OreDictionary.getOres(n)) know(m, st);
        for (Object o : FurnaceRecipes.smelting()
            .getSmeltingList()
            .entrySet()) {
            Map.Entry<?, ?> e = (Map.Entry<?, ?>) o;
            if (e.getKey() instanceof ItemStack) know(m, (ItemStack) e.getKey());
            if (e.getValue() instanceof ItemStack) know(m, (ItemStack) e.getValue());
        }
        for (Entry e : all) {
            for (ItemStack st : e.out) know(m, st);
            for (ItemStack st : e.in) know(m, st);
        }
        names = m;
        AgentLog.info("names: " + m.size() + " kinds of thing known by name");
        return m;
    }

    /** The things whose name has all the words given (or whose id has them), the shortest names first. */
    static List<Map<String, Object>> named(String like, int limit) {
        String[] words = like.toLowerCase(Locale.ROOT)
            .trim()
            .split("\\s+");
        List<String[]> hits = new ArrayList<>();
        for (Map.Entry<String, String> e : names().entrySet()) {
            String label = e.getValue()
                .toLowerCase(Locale.ROOT), key = e.getKey()
                    .toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String w : words) if (!label.contains(w) && !key.contains(w)) {
                all = false;
                break;
            }
            if (!all) continue;
            // (Whole words before parts of words: "hoe" is a hoe before it is in "nachoes".)
            boolean whole = true;
            for (String w : words) if (!(" " + label + " ").contains(" " + w + " ")) whole = false;
            hits.add(new String[] { e.getKey(), e.getValue(), whole ? "0" : "1" });
        }
        hits.sort((a, b) -> !a[2].equals(b[2]) ? a[2].compareTo(b[2]) : a[1].length() != b[1].length() ? Integer.compare(a[1].length(), b[1].length()) : a[0].compareTo(b[0]));
        List<Map<String, Object>> out = new ArrayList<>();
        for (String[] h : hits) {
            if (out.size() >= limit) break;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", h[0]);
            m.put("label", h[1]);
            out.add(m);
        }
        if (hits.size() > limit) {
            Map<String, Object> more = new LinkedHashMap<>();
            more.put("more", hits.size() - limit);
            out.add(more);
        }
        return out;
    }
}
