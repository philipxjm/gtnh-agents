package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * Where the blocks of a kind are, round an agent: what a client knows of the chunks it has been sent (all of them, to
 * the depth of the world), and no more than that: nothing of chunks not loaded.
 */
final class Scan {

    private Scan() {}

    static final class Hit implements Comparable<Hit> {

        final int x, y, z, meta;
        final Block block;
        final double far;

        Hit(int x, int y, int z, Block block, int meta, double far) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.block = block;
            this.meta = meta;
            this.far = far;
        }

        @Override
        public int compareTo(Hit o) {
            return Double.compare(far, o.far);
        }

        Map<String, Object> json(World w) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", new int[] { x, y, z });
            m.put("id", Agent.blockName(block));
            ItemStack st = Spec.stack(w, x, y, z, block);
            m.put("meta", st != null ? st.getItemDamage() : meta);
            if (st != null) m.put("label", Spec.label(st));
            m.put("distance", Agent.r(far));
            return m;
        }
    }

    static final class Found {

        final List<Hit> hits = new ArrayList<>();
        /** How many there are in all (the hits are the nearest of them). */
        int count;
        int chunks, unloaded;
    }

    /** Whether a block has a side open to air or water: what could be seen of it, and come at without digging. */
    static boolean exposed(World w, int x, int y, int z) {
        return open(w, x + 1, y, z) || open(w, x - 1, y, z) || open(w, x, y + 1, z) || open(w, x, y - 1, z) || open(w, x, y, z + 1) || open(w, x, y, z - 1);
    }

    private static boolean open(World w, int x, int y, int z) {
        if (y < 0 || y > 255 || !w.blockExists(x, y, z)) return false;
        Block b = w.getBlock(x, y, z);
        return !b.getMaterial()
            .blocksMovement() && !b.getMaterial()
                .isLiquid()
            || b.getMaterial() == net.minecraft.block.material.Material.water;
    }

    /**
     * The blocks matching the words within a radius (a square of columns round the agent) and between two heights:
     * the nearest first, 'limit' of them at most.
     */
    static Found find(EntityPlayerMP p, Spec spec, int radius, int y0, int y1, int limit, boolean exposedOnly) {
        return find(p.worldObj, p.posX, p.posY + p.getEyeHeight(), p.posZ, spec, radius, y0, y1, limit, exposedOnly);
    }

    /** The same about a point that need not be where anyone stands. */
    static Found find(World w, double cx0, double ey, double cz0, Spec spec, int radius, int y0, int y1, int limit, boolean exposedOnly) {
        Found out = new Found();
        int px = Terrain.floor(cx0), pz = Terrain.floor(cz0);
        y0 = Math.max(0, y0);
        y1 = Math.min(255, y1);
        // What each kind of block is to the words: 0 not looked at yet, 1 never, 2 always, 3 ask at each place (a kind
        // that keeps what it is in a tile entity).
        // (Ids go past 4095 and kinds past 15: the pack widens both.)
        java.util.HashMap<Integer, Byte> verdict = new java.util.HashMap<>();
        int lastKey = -1;
        byte lastV = 0;
        boolean byName = spec.byName();
        for (int cx = (px - radius) >> 4; cx <= (px + radius) >> 4; cx++) for (int cz = (pz - radius) >> 4; cz <= (pz + radius) >> 4; cz++) {
            if (!w.getChunkProvider()
                .chunkExists(cx, cz)) {
                out.unloaded++;
                continue;
            }
            Chunk chunk = w.getChunkFromChunkCoords(cx, cz);
            out.chunks++;
            ExtendedBlockStorage[] layers = chunk.getBlockStorageArray();
            for (int ly = y0 >> 4; ly <= y1 >> 4; ly++) {
                ExtendedBlockStorage s = layers[ly];
                if (s == null || s.isEmpty()) continue;
                for (int by = 0; by < 16; by++) {
                    int y = (ly << 4) + by;
                    if (y < y0 || y > y1) continue;
                    for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++) {
                        int x = (cx << 4) + bx, z = (cz << 4) + bz;
                        if (Math.abs(x - px) > radius || Math.abs(z - pz) > radius) continue;
                        Block b = s.getBlockByExtId(bx, by, bz);
                        if (b == net.minecraft.init.Blocks.air) continue;
                        int id = Block.getIdFromBlock(b), meta = s.getExtBlockMetadata(bx, by, bz);
                        int key = id << 16 | meta & 0xFFFF;
                        byte v;
                        if (key == lastKey) v = lastV;
                        else {
                            Byte got = verdict.get(key);
                            v = got == null ? 0 : got;
                            lastKey = key;
                            lastV = v;
                        }
                        if (v == 1) continue;
                        if (v != 2) {
                            boolean match = spec.matches(w, x, y, z, b, meta);
                            if (v == 0) {
                                lastV = b.hasTileEntity(meta) && !byName ? 3 : match ? (byte) 2 : (byte) 1;
                                verdict.put(key, lastV);
                            }
                            if (!match) continue;
                        }
                        if (exposedOnly && !exposed(w, x, y, z)) continue;
                        out.count++;
                        double dx = x + 0.5D - cx0, dy = y + 0.5D - ey, dz = z + 0.5D - cz0;
                        out.hits.add(new Hit(x, y, z, b, meta, Math.sqrt(dx * dx + dy * dy + dz * dz)));
                    }
                }
            }
            // (Kept small as it goes: a search for stone would else hold a million hits.)
            if (out.hits.size() > 4 * limit + 4096) trim(out.hits, limit);
        }
        trim(out.hits, limit);
        return out;
    }

    private static void trim(List<Hit> hits, int limit) {
        Collections.sort(hits);
        if (hits.size() > limit) hits.subList(limit, hits.size()).clear();
    }
}
