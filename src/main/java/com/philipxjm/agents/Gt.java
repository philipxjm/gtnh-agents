package com.philipxjm.agents;

import java.util.Collection;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/** What a player's own game makes of GregTech's pipes and tools (GTClient.shouldHeldItemForceFullBlockBB); nothing without GregTech. */
final class Gt {

    private static final String[] TOOLS = { "sWrenchList", "sHardHammerList", "sSoftMalletList", "sWireCutterList", "sSolderingToolList", "sCrowbarList" };

    private Gt() {}

    /** A pipe or a cable of GregTech's. */
    static boolean pipe(World w, int x, int y, int z) {
        TileEntity te = w.getTileEntity(x, y, z);
        return te != null && te.getClass()
            .getName()
            .equals("gregtech.api.metatileentity.BaseMetaPipeEntity");
    }

    /** Whether pipes are shown, and clicked, as whole cubes with this in hand: one of the tools that act on them, or a cover. */
    static boolean showsCubes(ItemStack held) {
        if (held == null) return false;
        try {
            Class<?> api = Class.forName("gregtech.api.GregTechAPI");
            java.lang.reflect.Method in = Class.forName("gregtech.api.util.GTUtility")
                .getMethod("isStackInList", ItemStack.class, Collection.class);
            for (String list : TOOLS) if (Boolean.TRUE.equals(
                in.invoke(
                    null,
                    held,
                    api.getField(list)
                        .get(null))))
                return true;
            return Boolean.TRUE.equals(
                Class.forName("gregtech.api.covers.CoverRegistry")
                    .getMethod("isCover", ItemStack.class)
                    .invoke(null, held));
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
