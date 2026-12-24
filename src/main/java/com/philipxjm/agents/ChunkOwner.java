package com.philipxjm.agents;

import java.lang.reflect.Field;

import net.minecraft.world.WorldServer;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;

/**
 * Whose turn it is with the worlds' chunks. Hodgepodge puts a map of its own in the place of a world's map of loaded
 * chunks: the thread that made the map is told what is in it, and any other what was in it up to a second ago. A
 * {@link Routine} runs on a thread of its own while the server's stands waiting on it, so to it a chunk just loaded was
 * not there: it was loaded again, over the one the others had, and with a tile entity in it (Opis asks after the block
 * of each that comes in) again and again, till the stack or the heap was full. So the maps are handed over with the turn.
 */
final class ChunkOwner {

    private ChunkOwner() {}

    /** The field that says whose a map is; null where there is no such thing (no Hodgepodge, or another one). */
    private static Field owner;
    private static boolean looked, failed;

    /** The maps of all worlds are this thread's from here on. Called by the one whose turn it is, the other standing still. */
    static void give(Thread to) {
        if (looked && owner == null) return;
        for (WorldServer w : DimensionManager.getWorlds()) {
            if (!(w.getChunkProvider() instanceof ChunkProviderServer)) continue;
            Object map = ((ChunkProviderServer) w.getChunkProvider()).loadedChunkHashMap;
            if (!looked) look(map.getClass());
            if (owner == null) return;
            try {
                if (owner.getDeclaringClass()
                    .isInstance(map)) owner.set(map, to);
            } catch (IllegalAccessException | IllegalArgumentException e) {
                // (The others all the same: what was handed over must come back.)
                if (!failed) AgentLog.error("a map of loaded chunks could not be handed over with the turn", e);
                failed = true;
            }
        }
    }

    private static void look(Class<?> of) {
        looked = true;
        for (Class<?> c = of; c != null && owner == null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("ownerThread");
                f.setAccessible(true);
                owner = f;
            } catch (NoSuchFieldException e) {
                // (Not in this one.)
            } catch (RuntimeException e) {
                AgentLog.error("the map of loaded chunks (" + of.getName() + ") does not say whose it is", e);
                return;
            }
        }
        AgentLog.info(owner == null ? "loaded chunks are kept in a " + of.getName() + ", the same to every thread" : "loaded chunks are kept in a " + of.getName() + ", handed over with the turn");
    }
}
