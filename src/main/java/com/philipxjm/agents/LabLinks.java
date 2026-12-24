package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * What is not let into the lab: whatever reaches out of its plot. An ender chest on a plot is the ender chest of the
 * same colours at somebody's home, and what is put in for nothing there would be taken out here. Such things are known
 * by name only (an id, a label, or a class of the block, its tile entity, its GregTech machine or a cover on it), so
 * this holds for the mods it was written against; the config's list adds to it and takes nothing from it.
 */
final class LabLinks {

    private LabLinks() {}

    /** Read without regard to case, * for anything, each against every name a thing has. */
    private static final String[] ALWAYS = {
        // Storage that is one and the same wherever it stands.
        "*enderstorage*", "*ender*chest*", "*enderpouch*", "*fluidlink*", "*fluid link*", "*linkedinputbus*", "*tesseract*", "*hypercube*", "*transceiver*",
        // GregTech's, AE2's and others' wireless power, data, redstone and networks.
        "*wireless*", "*quantumring*", "*quantumlink*", "*quantumbridge*", "*microwaveenergy*", "*metricstransmitter*", "*metrics transmitter*", "*matter*manipulator*", "*linked card*", "*internet card*", "*debug card*",
        // Pieces of world sent elsewhere, or copied from there.
        "*spatial*", "*replicatorcard*",
        // Ways out: teleporters, portals, mirrors, gates.
        "*telep*", "minecraft:portal", "minecraft:end_portal", "*.blockportal*", "*.tileportal*", "*tileentityportal*", "*portaltileentity*", "*eldritchportal*", "*bedrockportal*", "*tfportal*",
        "*relocatorportal*", "*evergladesportal*", "*demonportal*", "*spiritportal*", "*tormentportal*", "*gatewayportal*", "*templeendportal*", "*personalspace*", "*warpgate*", "*warp gate*",
        "*.blockmirror*", "*.tilemirror*", "*tileentitymirror*", "*wallmirror*", "*handmirror*", "*thaumichorizons*vortex*", "gcewing.sg.*", "*launchcontroller*",
        // Eyes, hands and letter boxes elsewhere.
        "remoteio*", "*crystaleye*", "*redcrystalmerc*", "*remotecomparator*", "*inventarium*", "*fetish*", "forestry.mail.*", "*enderletter*",
        // Quests and shops, which are the players' own, and the console.
        "*submitstation*", "*submit_station*", "*vendingmachine*", "*vendinguplink*", "*commandblock*", "*command_block*" };

    private static volatile Pattern refused = pattern(new String[0]);
    private static final Map<Class<?>, Boolean> CLASSES = new HashMap<>();

    static void also(String[] more) {
        refused = pattern(more);
        CLASSES.clear();
    }

    private static Pattern pattern(String[] more) {
        List<String> all = new ArrayList<>();
        for (String[] some : new String[][] { ALWAYS, more }) for (String s : some) if (!s.trim().isEmpty()) {
            StringBuilder b = new StringBuilder();
            for (String part : s.trim().toLowerCase(Locale.ROOT).split("\\*", -1)) b.append(b.length() == 0 ? "" : ".*").append(part.isEmpty() ? "(?:)" : Pattern.quote(part));
            all.add(b.toString());
        }
        return Pattern.compile(String.join("|", all));
    }

    private static boolean named(Object name) {
        return name != null && refused.matcher(name.toString().toLowerCase(Locale.ROOT)).matches();
    }

    /** By its class, or one that is made from. */
    private static boolean made(Object o) {
        if (o == null) return false;
        return CLASSES.computeIfAbsent(o.getClass(), k -> {
            for (Class<?> c = k; c != null; c = c.getSuperclass()) if (named(c.getName())) return true;
            return false;
        });
    }

    static boolean refuses(Block b, int meta) {
        String id = Agent.blockName(b);
        return b != Blocks.air && (made(b) || named(id) || named(id + "@" + meta));
    }

    static boolean refuses(ItemStack st) {
        if (st == null || st.getItem() == null) return false;
        Item it = st.getItem();
        String id = String.valueOf(Item.itemRegistry.getNameForObject(it));
        if (made(it) || named(id) || named(id + "@" + st.getItemDamage()) || named(Spec.label(st))) return true;
        if (!(it instanceof ItemBlock)) return false;
        return made(((ItemBlock) it).field_150939_a) || id.equals("gregtech:gt.blockmachines") && made(machine(st.getItemDamage()));
    }

    /** With covers, too, if asked: those only come by a hand, or with a saved build. */
    static boolean refuses(TileEntity te, boolean covers) {
        if (te == null) return false;
        if (made(te) || made(LabHands.gt(te))) return true;
        if (covers) for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) if (covered(te, d)) return true;
        return false;
    }

    private static boolean covered(TileEntity te, ForgeDirection d) {
        return LabHands.of(te, COVERS) && Boolean.TRUE.equals(LabHands.call(te, COVERS, "hasCoverAtSide", d))
            && (made(LabHands.call(te, COVERS, "getCoverAtSide", d)) || refuses((ItemStack) LabHands.call(te, COVERS, "getCoverItemAtSide", d)));
    }

    private static final String COVERS = "gregtech.api.interfaces.tileentity.ICoverable";
    private static Object[] machines;

    private static Object machine(int id) {
        if (machines == null) try {
            machines = (Object[]) Class.forName("gregtech.api.GregTechAPI").getField("METATILEENTITIES").get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("GregTech's list of machines is not where the lab knows it: " + e);
        }
        return id >= 0 && id < machines.length ? machines[id] : null;
    }

    static final String WHY = " reaches out of its plot (what it holds or does is shared with other places), so it is not let into the lab";

    static ItemStack let(ItemStack st) {
        if (refuses(st)) throw new IllegalArgumentException(Spec.key(st) + " " + Spec.label(st) + WHY);
        return st;
    }

    /**
     * Such things taken off a plot, however they came there (a machine that places blocks, a visitor's hand). Each tile
     * entity is looked at once, on its first tick, so this can be done every tick. Answers with what was taken.
     */
    static List<String> sweep(WorldServer w, Lab.Plot p, boolean covers) {
        List<String> out = new ArrayList<>();
        java.util.Set<TileEntity> fit = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (TileEntity te : LabHands.tiles(w, p)) {
            if (p.known.contains(te) && !covers) {
                fit.add(te);
                continue;
            }
            int x = te.xCoord, y = te.yCoord, z = te.zCoord;
            int[] at = p.told(x, y, z);
            // (A cover comes off, and the machine under it stays.)
            if (covers) for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) if (covered(te, d)) {
                ItemStack off = (ItemStack) LabHands.call(te, COVERS, "detachCover", d);
                out.add((off == null ? "a cover" : Spec.key(off) + " " + Spec.label(off)) + " on the " + d.name().toLowerCase(Locale.ROOT) + " of " + at[0] + " " + at[1] + " " + at[2]);
            }
            if (!refuses(te, covers) && !refuses(w.getBlock(x, y, z), w.getBlockMetadata(x, y, z))) {
                fit.add(te);
                continue;
            }
            ItemStack st = LabSave.item(w, x, y, z);
            out.add((st == null ? Agent.blockName(w.getBlock(x, y, z)) : Spec.key(st) + " " + Spec.label(st)) + " at " + at[0] + " " + at[1] + " " + at[2]);
            w.removeTileEntity(x, y, z);
            w.setBlock(x, y, z, Blocks.air, 0, 2);
            w.removeTileEntity(x, y, z);
        }
        p.known = fit;
        for (String s : out) p.refuse(s);
        return out;
    }
}
