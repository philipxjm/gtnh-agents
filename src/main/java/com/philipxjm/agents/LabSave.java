package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * A plot's build, in the two forms it is kept in: as it stands to the last number, to be put back on a plot (this never
 * leaves the lab), and as a blueprint, which is what does: which block goes where and what it all takes.
 */
final class LabSave {

    private LabSave() {}

    static NBTTagCompound take(WorldServer w, Lab.Plot p) {
        NBTTagCompound out = new NBTTagCompound();
        NBTTagList cells = new NBTTagList();
        for (int y = p.y; y < p.y + Lab.HIGH; y++) for (int x = p.x; x < p.x + Lab.SIZE; x++) for (int z = p.z; z < p.z + Lab.SIZE; z++) {
            Block b = w.getBlock(x, y, z);
            if (b == Blocks.air) continue;
            NBTTagCompound c = new NBTTagCompound();
            c.setIntArray("at", p.told(x, y, z));
            c.setString("block", Agent.blockName(b));
            c.setInteger("meta", w.getBlockMetadata(x, y, z));
            TileEntity te = w.getTileEntity(x, y, z);
            if (te != null) {
                NBTTagCompound t = new NBTTagCompound();
                te.writeToNBT(t);
                c.setTag("tile", t);
            }
            cells.appendTag(c);
        }
        out.setTag("cells", cells);
        return out;
    }

    /** What stands freely first and then what hangs on it, or a torch would fall before its wall is there. */
    static void put(WorldServer w, Lab.Plot p, NBTTagCompound saved) {
        NBTTagList cells = saved.getTagList("cells", 10);
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < cells.tagCount(); i++) {
            NBTTagCompound c = cells.getCompoundTagAt(i);
            Block b = Block.getBlockFromName(c.getString("block"));
            if (b == null || (b.getMaterial().isSolid() ? 0 : 1) != pass) continue;
            int[] at = c.getIntArray("at");
            int x = p.x + at[0], y = p.y + at[1], z = p.z + at[2], meta = c.getInteger("meta");
            // (Asked before anything is set: a tile entity in a world has hold of what it is linked to.)
            TileEntity te = null;
            boolean no = LabLinks.refuses(b, meta);
            if (!no && c.hasKey("tile")) {
                NBTTagCompound t = (NBTTagCompound) c.getCompoundTag("tile").copy();
                t.setInteger("x", x);
                t.setInteger("y", y);
                t.setInteger("z", z);
                te = TileEntity.createAndLoadEntity(t);
            }
            if (no || LabLinks.refuses(te, true)) {
                p.refuse(c.getString("block") + "@" + meta + " at " + at[0] + " " + at[1] + " " + at[2]);
                continue;
            }
            w.setBlock(x, y, z, b, meta, 2);
            if (w.getBlock(x, y, z) == b && w.getBlockMetadata(x, y, z) != meta) w.setBlockMetadataWithNotify(x, y, z, meta, 2);
            if (te != null) w.setTileEntity(x, y, z, te);
        }
        for (int i = 0; i < cells.tagCount(); i++) {
            int[] at = cells.getCompoundTagAt(i).getIntArray("at");
            w.markBlockForUpdate(p.x + at[0], p.y + at[1], p.z + at[2]);
        }
    }

    /** The item a block was placed from; null when it is nobody's to place (water, a door's upper half). */
    static ItemStack item(WorldServer w, int x, int y, int z) {
        Block b = w.getBlock(x, y, z);
        TileEntity te = w.getTileEntity(x, y, z);
        Object id = te == null ? null : LabHands.call(te, "gregtech.api.interfaces.tileentity.IGregTechTileEntity", "getMetaTileID");
        if (id instanceof Integer && Item.getItemFromBlock(b) != null) return new ItemStack(Item.getItemFromBlock(b), 1, (Integer) id);
        ItemStack st = Spec.stack(w, x, y, z, b);
        if (st != null) return st;
        try {
            int meta = w.getBlockMetadata(x, y, z);
            Item it = b.getItemDropped(meta, w.rand, 0);
            return it == null || b.quantityDropped(meta, 0, w.rand) == 0 ? null : new ItemStack(it, 1, b.damageDropped(meta));
        } catch (Throwable e) {
            return null;
        }
    }

    static Map<String, Object> blueprint(WorldServer w, Lab.Plot p) {
        List<Object> blocks = new ArrayList<>();
        Map<String, Integer> takes = new TreeMap<>();
        TreeSet<String> notes = new TreeSet<>();
        int[] lo = null, hi = null;
        for (int y = p.y; y < p.y + Lab.HIGH; y++) for (int x = p.x; x < p.x + Lab.SIZE; x++) for (int z = p.z; z < p.z + Lab.SIZE; z++) {
            Block b = w.getBlock(x, y, z);
            if (b == Blocks.air) continue;
            int[] at = p.told(x, y, z);
            if (lo == null) {
                lo = at.clone();
                hi = at.clone();
            }
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(lo[i], at[i]);
                hi[i] = Math.max(hi[i], at[i]);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", at);
            ItemStack st = item(w, x, y, z);
            int meta = w.getBlockMetadata(x, y, z);
            m.put("place", st == null ? Agent.blockName(b) + "@" + meta : Spec.key(st));
            if (st != null) {
                m.put("called", Spec.label(st));
                takes.merge(Spec.key(st) + " " + Spec.label(st), 1, Integer::sum);
            }
            TileEntity te = w.getTileEntity(x, y, z);
            Object mte = LabHands.gt(te);
            if (mte == null) {
                if (st != null && meta != st.getItemDamage()) m.put("meta", meta);
                if (te != null && !te.getClass().getName().startsWith("net.minecraft.")) notes.add(Agent.blockName(b) + ": what is set in it is not written here");
            } else {
                List<String> to = LabHands.connected(mte);
                if (to != null) m.put("connect", to);
                else {
                    m.put("facing", String.valueOf(LabHands.facing(te, false)).toLowerCase(java.util.Locale.ROOT));
                    ForgeDirection f = LabHands.facing(te, true);
                    if (f != null) m.put("output", f.name().toLowerCase(java.util.Locale.ROOT));
                }
                for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                    if (Boolean.TRUE.equals(LabHands.call(te, "gregtech.api.interfaces.tileentity.ICoverable", "hasCoverAtSide", d))) notes.add("a cover on the " + d.name().toLowerCase(java.util.Locale.ROOT) + " of " + at[0] + " " + at[1] + " " + at[2] + " is not written here");
                }
            }
            blocks.add(m);
        }
        Map<String, Object> out = Agent.yes();
        out.put("plot", p.name);
        if (lo != null) out.put("box", new int[] { lo[0], lo[1], lo[2], hi[0], hi[1], hi[2] });
        out.put("blocks", blocks);
        out.put("materials", takes);
        if (!notes.isEmpty()) out.put("notes", notes);
        return out;
    }
}
