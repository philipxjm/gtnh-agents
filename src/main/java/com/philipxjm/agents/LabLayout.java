package com.philipxjm.agents;

import java.lang.reflect.Method;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;

import com.google.gson.JsonObject;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * A multiblock laid out about its controller by the mod's own plan of it (StructureLib's, which its hologram projector
 * shows a player). StructureLib tells of each cell before it sets it, and there is no going through a plan on a server
 * without setting it: at the first cell off the plot the work is stopped, and the plot put back as it was.
 */
public final class LabLayout {

    private static final String LIB = "com.gtnewhorizon.structurelib.", CONSTRUCTABLE = LIB + "alignment.constructable.IConstructable", PROVIDER = LIB + "alignment.constructable.IConstructableProvider";

    private final Thread thread = Thread.currentThread();
    private final Lab.Plot plot;
    private int[] off;
    private int cells;

    private LabLayout(Lab.Plot plot) {
        this.plot = plot;
    }

    /** StructureLib tells of each cell it comes to; its event is not known when this is compiled, so all are heard for the moment it takes. */
    @SubscribeEvent
    public void onVisit(Event event) {
        if (Thread.currentThread() != thread || !event.getClass().getName().equals(LIB + "StructureEvent$StructureElementVisitedEvent")) return;
        try {
            int[] at = new int[3];
            for (int i = 0; i < 3; i++) at[i] = (Integer) event.getClass().getMethod("get" + "XYZ".charAt(i)).invoke(event);
            if (!plot.holds(at[0], at[1], at[2])) {
                off = plot.told(at[0], at[1], at[2]);
                throw new IllegalArgumentException("off the plot");
            }
            cells++;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("StructureLib's plan cannot be read: " + e);
        }
    }

    /** How many cells the plan has. The size of it goes by 'tier', as by the number of projectors in a player's hand. */
    static int lay(WorldServer w, Lab.Plot p, int[] at, TileEntity te, JsonObject o) {
        int tier = o.get("layout").getAsInt();
        if (tier < 1 || tier > 64) throw new IllegalArgumentException("layout: 1 to 64, the size or tier of what is laid out (1 for most)");
        Object it = LabHands.gt(te);
        if (it == null) it = te;
        if (LabHands.of(it, PROVIDER)) it = LabHands.call(it, PROVIDER, "getConstructable");
        if (it == null || !LabHands.of(it, CONSTRUCTABLE)) throw new IllegalArgumentException("no multiblock's controller with a plan of its own stands there");
        LabLayout plan = new LabLayout(p);
        net.minecraft.nbt.NBTTagCompound was = LabSave.take(w, p);
        boolean laid = false;
        try {
            Class<?> api = Class.forName(LIB + "StructureLibAPI");
            ItemStack by = new ItemStack((Item) api.getMethod("getDefaultHologramItem").invoke(null), tier);
            if (o.has("nbt")) by.setTagCompound(LabHands.nbt(o));
            Method on = api.getMethod("enableInstrument", Object.class), off = api.getMethod("disableInstrument");
            MinecraftForge.EVENT_BUS.register(plan);
            on.invoke(null, plan);
            try {
                LabHands.call(it, CONSTRUCTABLE, "construct", by, false);
                laid = plan.off == null && plan.cells > 0;
            } catch (RuntimeException e) {
                if (plan.off == null) throw e;
            } finally {
                off.invoke(null);
                MinecraftForge.EVENT_BUS.unregister(plan);
                if (!laid) Lab.restore(w, p, was);
            }
            if (plan.off != null) throw new IllegalArgumentException("it would reach off the plot, to " + plan.off[0] + " " + plan.off[1] + " " + plan.off[2] + " at the least (the plot is 0 0 0 to " + (Lab.SIZE - 1) + " " + (Lab.HIGH - 1) + " " + (Lab.SIZE - 1)
                + "): nothing was laid out. Put its controller further from that side, or facing another way");
            if (plan.cells == 0) throw new IllegalStateException("its plan names no cell: nothing was laid out");
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw new IllegalStateException("StructureLib: " + e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("StructureLib is not as the lab knows it: " + e);
        }
        List<String> gone = LabLinks.sweep(w, p, true);
        if (!gone.isEmpty()) throw new IllegalStateException(String.join(", ", gone) + LabLinks.WHY + ": taken away again");
        return plan.cells;
    }
}
