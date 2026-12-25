package com.philipxjm.agents;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;

/**
 * What is done on a plot, each thing for nothing and at once: a block placed (as its own item places it, so a machine
 * is set up as it would be from a hand), a tool used, items, fluid or power put in, things taken out. An action is a
 * JSON object with the one word that says what it does ({@link #WORDS}) and where ("at").
 */
final class LabHands {

    private LabHands() {}

    static final String[] WORDS = { "place", "connect", "face", "output", "use", "put", "fluid", "eu", "take", "layout", "rain" };
    // (GregTech lets no hand but a player's at a maintenance hatch, unless it is called a robot's.)
    private static final GameProfile WHO = new GameProfile(UUID.nameUUIDFromBytes("gtnhagents:lab".getBytes(java.nio.charset.StandardCharsets.UTF_8)), "[Lab].robot");

    static String word(JsonObject o) {
        // (A block is placed with its pipes' holds told in the same breath.)
        if (o.has("place")) return "place";
        String w = null;
        for (String k : WORDS) if (o.has(k)) {
            if (w != null) throw new IllegalArgumentException("one action does one thing: " + w + " or " + k);
            w = k;
        }
        if (w == null) throw new IllegalArgumentException("an action has one of: " + String.join(", ", WORDS));
        return w;
    }

    /**
     * One action done. The answer is how much of it went in (or out, or how many blocks), which for a full machine is
     * less than was asked for; what cannot be done at all is thrown, in words.
     */
    static long act(Lab.Plot p, JsonObject o) {
        WorldServer w = LabWorld.get();
        String word = word(o);
        if (word.equals("rain")) return o.get("rain").getAsBoolean() ? 1 : 0;
        if (word.equals("place") || word.equals("connect") || word.equals("use") || word.equals("layout")) p.wired = MinecraftServer.getServer().getTickCounter();
        if (word.equals("place")) return place(w, p, o);
        int[] at = p.cell(o, "at");
        TileEntity te = w.getTileEntity(at[0], at[1], at[2]);
        switch (word) {
            case "use":
                return use(w, p, at, o) ? 1 : 0;
            case "connect": {
                Object mte = gt(te);
                if (mte == null || connected(mte) == null) throw new IllegalArgumentException("no GregTech pipe or cable at " + where(p, at));
                int n = 0;
                for (JsonElement e : o.getAsJsonArray("connect")) {
                    ForgeDirection d = side(e.getAsString());
                    call(mte, CONNECT, "connect", d);
                    if (!Boolean.TRUE.equals(call(mte, CONNECT, "isConnectedAtSide", d))) throw new IllegalStateException("the pipe at " + where(p, at) + " does not connect " + e.getAsString() + " (nothing there that takes it?)");
                    n++;
                }
                return n;
            }
            case "layout":
                return LabLayout.lay(w, p, at, te, o);
            case "face":
            case "output":
                if (gt(te) == null) throw new IllegalArgumentException("no GregTech machine at " + where(p, at) + " (other blocks are turned by placing them with \"meta\")");
                turn(te, word.equals("output"), side(o.get(word).getAsString()));
                return 1;
            case "put": {
                IInventory inv = inventory(te, p, at);
                int n = put(inv, LabLinks.let(stack(o.get("put").getAsString(), count(o, 1), o)), o);
                // (Into a Bricked Blast Furnace nothing goes by a side, and a window's slots are not told apart from here.)
                if (n == 0 && !o.has("slot") && !o.has("side") && inv instanceof ISidedInventory && !full(inv)) throw new IllegalStateException(
                    "what stands at " + where(p, at) + " takes that in by none of its sides, though it has room: if a player would put it in by hand, name the \"slot\" (0 to " + (inv.getSizeInventory() - 1) + ")");
                return n;
            }
            case "take":
                return take(inventory(te, p, at), new Spec(o.get("take").getAsString()), count(o, Integer.MAX_VALUE), o.has("slot") ? o.get("slot").getAsInt() : -1);
            case "fluid": {
                if (!(te instanceof IFluidHandler)) throw new IllegalArgumentException("nothing that holds a fluid at " + where(p, at));
                Fluid f = fluid(o.get("fluid").getAsString());
                FluidStack st = new FluidStack(f, count(o, 1000));
                if (o.has("side")) return ((IFluidHandler) te).fill(side(o.get("side").getAsString()), st, true);
                int n = ((IFluidHandler) te).fill(ForgeDirection.UNKNOWN, st, true);
                for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) if (n == 0) n = ((IFluidHandler) te).fill(d, st, true);
                return n;
            }
            case "eu": {
                // As a cable would bring it: so many amps of a voltage at a side, too high a voltage and all that comes of it.
                long volts = o.get("eu").getAsLong(), amps = o.has("amps") ? o.get("amps").getAsLong() : 1L;
                if (te == null || !of(te, ENERGY)) throw new IllegalArgumentException("nothing that takes GregTech's power at " + where(p, at));
                net(p, te);
                if (o.has("side")) return num(call(te, ENERGY, "injectEnergyUnits", side(o.get("side").getAsString()), volts, amps));
                for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                    long n = num(call(te, ENERGY, "injectEnergyUnits", d, volts, amps));
                    if (n > 0) return n;
                }
                return 0;
            }
            default:
                throw new IllegalArgumentException(word);
        }
    }

    /** How much an action asked for, to be told beside what was done. */
    static long asked(JsonObject o) {
        String w = word(o);
        if (w.equals("put")) return count(o, 1);
        if (w.equals("fluid")) return count(o, 1000);
        if (w.equals("eu")) return o.has("amps") ? o.get("amps").getAsLong() : 1L;
        return -1;
    }

    private static int count(JsonObject o, int otherwise) {
        if (!o.has("count")) return otherwise;
        int n = o.get("count").getAsInt();
        if (n < 1) throw new IllegalArgumentException("count: 1 or more");
        return n;
    }

    private static String where(Lab.Plot p, int[] at) {
        int[] t = p.told(at[0], at[1], at[2]);
        return t[0] + " " + t[1] + " " + t[2];
    }

    static ForgeDirection side(String s) {
        try {
            ForgeDirection d = ForgeDirection.valueOf(s.trim().toUpperCase(Locale.ROOT));
            if (d != ForgeDirection.UNKNOWN) return d;
        } catch (IllegalArgumentException e) {
            // Told below.
        }
        throw new IllegalArgumentException("\"" + s + "\" is no side: up, down, north, south, east or west");
    }

    static Fluid fluid(String name) {
        Fluid f = FluidRegistry.getFluid(name);
        if (f != null) return f;
        List<String> near = new ArrayList<>();
        for (String n : FluidRegistry.getRegisteredFluids().keySet()) if (near.size() < 12 && n.toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT))) near.add(n);
        throw new IllegalArgumentException("no fluid is called " + name + (near.isEmpty() ? "" : "; like it: " + String.join(", ", near)));
    }

    /** "id@damage" as a stack; "nbt" in the action, in the game's own writing of it, for what an id does not say. */
    static ItemStack stack(String words, int count, JsonObject o) {
        String id = words.trim();
        int damage = 0, a = id.lastIndexOf('@');
        if (a >= 0) {
            try {
                damage = Integer.parseInt(id.substring(a + 1));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("\"" + words + "\": after @ a number");
            }
            id = id.substring(0, a);
        }
        if (id.indexOf(':') < 0) id = "minecraft:" + id;
        Object it = Item.itemRegistry.getObject(id);
        if (it == null) throw new IllegalArgumentException("no item is called " + id + " (one exact id, as 'items' and 'recipes' tell them)");
        ItemStack st = new ItemStack((Item) it, count, damage);
        if (o != null && o.has("nbt")) st.setTagCompound(nbt(o));
        return st;
    }

    static NBTTagCompound nbt(JsonObject o) {
        try {
            return (NBTTagCompound) JsonToNBT.func_150315_a(o.get("nbt").getAsString());
        } catch (Exception e) {
            throw new IllegalArgumentException("nbt: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------------------------------------- blocks, tools

    private static FakePlayer hand(WorldServer w, int[] at, ItemStack held, boolean sneak) {
        FakePlayer f = FakePlayerFactory.get(w, WHO);
        f.setPositionAndRotation(at[0] + 0.5D, at[1] + 1D, at[2] - 1.5D, 0F, 45F);
        f.inventory.currentItem = 0;
        f.inventory.mainInventory[0] = held;
        f.setSneaking(sneak);
        return f;
    }

    private static void empty(FakePlayer f) {
        f.setSneaking(false);
        java.util.Arrays.fill(f.inventory.mainInventory, null);
    }

    private static long place(WorldServer w, Lab.Plot p, JsonObject o) {
        int[] a = p.cell(o, "at"), b = o.has("to") ? p.cell(o, "to") : a;
        String what = o.get("place").getAsString();
        long n = 0;
        for (int y = Math.min(a[1], b[1]); y <= Math.max(a[1], b[1]); y++) for (int x = Math.min(a[0], b[0]); x <= Math.max(a[0], b[0]); x++) for (int z = Math.min(a[2], b[2]); z <= Math.max(a[2], b[2]); z++) {
            one(w, p, new int[] { x, y, z }, what, o);
            n++;
        }
        return n;
    }

    private static void one(WorldServer w, Lab.Plot p, int[] at, String what, JsonObject o) {
        int x = at[0], y = at[1], z = at[2];
        String id = what.trim();
        if (id.equals("air") || id.equals("minecraft:air")) {
            clear(w, x, y, z);
            return;
        }
        int k = id.lastIndexOf('@');
        String bare = k < 0 ? id : id.substring(0, k);
        if (bare.indexOf(':') < 0) bare = "minecraft:" + bare;
        int meta = o.has("meta") ? o.get("meta").getAsInt() : -1;
        if (Item.itemRegistry.getObject(bare) == null) {
            // A block that is no item (water, fire): set as it is.
            Block b = Block.getBlockFromName(bare);
            if (b == null) throw new IllegalArgumentException("no block or item is called " + bare);
            int m = meta >= 0 ? meta : k < 0 ? 0 : Integer.parseInt(id.substring(k + 1));
            if (LabLinks.refuses(b, m)) throw new IllegalArgumentException(bare + LabLinks.WHY);
            clear(w, x, y, z);
            w.setBlock(x, y, z, b, m, 3);
            return;
        }
        ItemStack st = LabLinks.let(stack(id, 1, o));
        clear(w, x, y, z);
        ForgeDirection on = o.has("side") ? side(o.get("side").getAsString()) : ForgeDirection.UP;
        FakePlayer f = hand(w, at, st, true);
        try {
            boolean done;
            if (st.getItem() instanceof ItemBlock) {
                ItemBlock ib = (ItemBlock) st.getItem();
                int m = ib.field_150939_a.onBlockPlaced(w, x, y, z, on.ordinal(), 0.5F, 0.5F, 0.5F, ib.getMetadata(st.getItemDamage()));
                done = ib.placeBlockAt(st, f, w, x, y, z, on.ordinal(), 0.5F, 0.5F, 0.5F, m);
            } else done = st.tryPlaceItemIntoWorld(f, w, x - on.offsetX, y - on.offsetY, z - on.offsetZ, on.ordinal(), 0.5F, 0.5F, 0.5F);
            if (!done || w.getBlock(x, y, z) == Blocks.air) throw new IllegalStateException(id + " does not go at " + where(p, at) + (st.getItem() instanceof ItemBlock ? "" : " (it is hung on what is behind \"side\", the floor under it unless given)"));
        } finally {
            empty(f);
        }
        TileEntity te = w.getTileEntity(x, y, z);
        if (LabLinks.refuses(te, true) || LabLinks.refuses(w.getBlock(x, y, z), w.getBlockMetadata(x, y, z))) {
            clear(w, x, y, z);
            throw new IllegalArgumentException(id + LabLinks.WHY);
        }
        Object mte = gt(te);
        if (mte == null) {
            if (meta >= 0) w.setBlockMetadataWithNotify(x, y, z, meta, 3);
            return;
        }
        // A pipe takes hold of what it is placed against: here it holds to what it is told to ("connect") and no more.
        if (connected(mte) != null) for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) if (Boolean.TRUE.equals(call(mte, CONNECT, "isConnectedAtSide", d))) call(mte, CONNECT, "disconnect", d);
        if (o.has("facing")) turn(te, false, side(o.get("facing").getAsString()));
        if (o.has("output")) turn(te, true, side(o.get("output").getAsString()));
    }

    private static void clear(WorldServer w, int x, int y, int z) {
        if (w.getBlock(x, y, z) == Blocks.air) return;
        w.removeTileEntity(x, y, z);
        w.setBlock(x, y, z, Blocks.air, 0, 3);
    }

    private static boolean use(WorldServer w, Lab.Plot p, int[] at, JsonObject o) {
        String with = o.get("use").getAsString();
        ItemStack st = with.isEmpty() || with.equals("hand") ? null : LabLinks.let(stack(with, count(o, 1), o));
        int side = o.has("side") ? side(o.get("side").getAsString()).ordinal() : 1;
        float hx = 0.5F, hy = 0.5F, hz = 0.5F;
        if (o.has("hit")) {
            // Where on the face: a wrench or a cover goes by it.
            hx = o.getAsJsonArray("hit").get(0).getAsFloat();
            hy = o.getAsJsonArray("hit").get(1).getAsFloat();
            hz = o.getAsJsonArray("hit").get(2).getAsFloat();
        }
        FakePlayer f = hand(w, at, st, o.has("sneak") && o.get("sneak").getAsBoolean());
        try {
            boolean did = f.theItemInWorldManager.activateBlockOrUseItem(f, w, st, at[0], at[1], at[2], side, hx, hy, hz);
            List<String> gone = LabLinks.sweep(w, p, true);
            if (!gone.isEmpty()) throw new IllegalStateException(String.join(", ", gone) + LabLinks.WHY + ": taken away again");
            return did;
        } catch (NullPointerException e) {
            throw new IllegalStateException("that opens a window, and nobody stands here to see it");
        } finally {
            empty(f);
        }
    }

    // ---------------------------------------------------------------------------------------------- items

    private static IInventory inventory(TileEntity te, Lab.Plot p, int[] at) {
        if (!(te instanceof IInventory)) throw new IllegalArgumentException("nothing that holds items at " + where(p, at));
        return (IInventory) te;
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    /** Into the slots it would go to by itself (by a side, as a hopper there would); into a named slot whatever it is. */
    private static int put(IInventory inv, ItemStack st, JsonObject o) {
        int left = st.stackSize, from = 0, to = inv.getSizeInventory();
        int[] slots = null;
        int side = -1;
        boolean named = o.has("slot");
        if (named) {
            from = o.get("slot").getAsInt();
            if (from < 0 || from >= to) throw new IllegalArgumentException("slot: 0 to " + (to - 1));
            to = from + 1;
        } else if (o.has("side") && inv instanceof ISidedInventory) {
            side = side(o.get("side").getAsString()).ordinal();
            slots = ((ISidedInventory) inv).getAccessibleSlotsFromSide(side);
            to = slots.length;
        }
        boolean sided = !named && slots == null && inv instanceof ISidedInventory;
        for (int pass = 0; pass < 2; pass++) for (int i = from; i < to && left > 0; i++) {
            int s = slots == null ? i : slots[i];
            ItemStack in = inv.getStackInSlot(s);
            if (in == null != (pass == 1) || in != null && !same(in, st)) continue;
            ItemStack one = st.copy();
            one.stackSize = Math.min(left, st.getMaxStackSize());
            if (!named && !inv.isItemValidForSlot(s, one)) continue;
            // (A machine says by its sides what is fed to it: its battery's slot and the like take anything otherwise.)
            if (sided && !anySide((ISidedInventory) inv, s, one)) continue;
            if (slots != null && !((ISidedInventory) inv).canInsertItem(s, one, side)) continue;
            int room = Math.min(inv.getInventoryStackLimit(), st.getMaxStackSize()) - (in == null ? 0 : in.stackSize), n = Math.min(room, left);
            if (n <= 0) continue;
            one.stackSize = n + (in == null ? 0 : in.stackSize);
            inv.setInventorySlotContents(s, one);
            left -= n;
        }
        inv.markDirty();
        return st.stackSize - left;
    }

    private static boolean full(IInventory inv) {
        for (int i = 0; i < inv.getSizeInventory(); i++) if (inv.getStackInSlot(i) == null) return false;
        return true;
    }

    private static boolean anySide(ISidedInventory inv, int slot, ItemStack st) {
        for (int d = 0; d < 6; d++) for (int s : inv.getAccessibleSlotsFromSide(d)) if (s == slot && inv.canInsertItem(slot, st, d)) return true;
        return false;
    }

    private static int take(IInventory inv, Spec what, int count, int slot) {
        int n = 0;
        for (int i = 0; i < inv.getSizeInventory() && n < count; i++) {
            ItemStack in = inv.getStackInSlot(i);
            if (in == null || slot >= 0 && slot != i || !what.matches(in)) continue;
            int k = Math.min(in.stackSize, count - n);
            n += k;
            if (k == in.stackSize) inv.setInventorySlotContents(i, null);
            else {
                ItemStack rest = in.copy();
                rest.stackSize -= k;
                inv.setInventorySlotContents(i, rest);
            }
        }
        inv.markDirty();
        return n;
    }

    // ---------------------------------------------------------------------------------------------- GregTech, by name

    /**
     * The front of a machine: for one that works by itself (a macerator, a steam smelter) the face with its picture,
     * which GregTech keeps apart from the side it gives out by and calls its main facing; null then for a machine whose
     * one facing is all there is, asked for its output.
     */
    static ForgeDirection facing(TileEntity te, boolean output) {
        Object mte = gt(te);
        ForgeDirection f = (ForgeDirection) call(te, TILE, "getFrontFacing");
        try {
            ForgeDirection main = (ForgeDirection) mte.getClass().getField("mMainFacing").get(mte);
            return output ? f : main;
        } catch (NoSuchFieldException | IllegalAccessException e) {
            return output ? null : f;
        }
    }

    private static void turn(TileEntity te, boolean output, ForgeDirection d) {
        Object mte = gt(te);
        ForgeDirection was = facing(te, output);
        if (was == null) throw new IllegalArgumentException("this machine has no output side of its own, only a \"facing\"");
        if (was == d) return;
        if (output || facing(te, true) == null) call(te, TILE, "setFrontFacing", d);
        else try {
            mte.getClass().getMethod("setMainFacing", ForgeDirection.class).invoke(mte, d);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("setMainFacing: " + e);
        }
        if (facing(te, output) != d) throw new IllegalStateException("this machine cannot " + (output ? "give out to" : "face") + " " + d.name().toLowerCase(Locale.ROOT) + (output ? " (its front, or no side it may use)" : ""));
    }

    static final String TILE = "gregtech.api.interfaces.tileentity.IGregTechTileEntity", ENERGY = "gregtech.api.interfaces.tileentity.IEnergyConnected",
        CONNECT = "gregtech.api.interfaces.metatileentity.IConnectable";
    private static final Map<String, Class<?>> KINDS = new java.util.HashMap<>();

    private static Class<?> kind(String name) {
        return KINDS.computeIfAbsent(name, n -> {
            try {
                return Class.forName(n);
            } catch (ClassNotFoundException e) {
                return Void.class;
            }
        });
    }

    static boolean of(Object o, String kind) {
        return kind(kind).isInstance(o);
    }

    /** A method of one of GregTech's interfaces; null if the thing is none of its. */
    static Object call(Object on, String kind, String method, Object... args) {
        if (!of(on, kind)) return null;
        for (Method m : kind(kind).getMethods()) if (m.getName().equals(method) && m.getParameterTypes().length == args.length && takes(m.getParameterTypes(), args)) try {
            return m.invoke(on, args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw new IllegalStateException(method + ": " + e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(method + ": " + e);
        }
        throw new IllegalStateException("this GregTech has no " + method + " as the lab knows it");
    }

    private static boolean takes(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) if (!(types[i] == long.class ? args[i] instanceof Long : types[i] == boolean.class ? args[i] instanceof Boolean : types[i].isInstance(args[i]))) return false;
        return true;
    }

    private static long num(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : 0L;
    }

    /**
     * A cable passes power on by a map of its net that only a generator beside it draws, and draws again when the
     * cables have changed: where the lab's hand is the generator, that is done here.
     */
    private static void net(Lab.Plot p, TileEntity te) {
        String pipe = "gregtech.api.metatileentity.BaseMetaPipeEntity", graphs = "gregtech.api.graphs.", cable = "gregtech.api.metatileentity.implementations.MTECable";
        if (!of(te, pipe) || !of(gt(te), cable)) return;
        try {
            Object node = call(te, pipe, "getNode");
            Class<?> maps = Class.forName(graphs + "GenerateNodeMap");
            if (node != null) {
                // (A machine on the net draws it anew by itself now and then, and then the cable's end is a dead end again.)
                if (of(node, graphs + "PowerNode") && kind(graphs + "Node").getField("mCreationTime").getInt(node) > p.wired) return;
                maps.getMethod("clearNodeMap", kind(graphs + "Node"), int.class).invoke(null, node, -1);
            }
            // (A cable joined at one side only is a dead end to GregTech, and takes nothing. This one is not: the lab's
            // hand is at another side of it, which for the drawing is joined, at a side where nothing stands.)
            Object mte = gt(te);
            java.lang.reflect.Field joints = kind("gregtech.api.metatileentity.MetaPipeEntity").getField("mConnections");
            byte was = joints.getByte(mte);
            if (Integer.bitCount(was & 63) == 1) for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) {
                if ((was & d.flag) != 0 || te.getWorldObj().getTileEntity(te.xCoord + d.offsetX, te.yCoord + d.offsetY, te.zCoord + d.offsetZ) != null) continue;
                joints.setByte(mte, (byte) (was | d.flag));
                break;
            }
            try {
                Class.forName(graphs + "GenerateNodeMapPower").getConstructor(kind(pipe)).newInstance(te);
            } finally {
                joints.setByte(mte, was);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("this GregTech's cables are not as the lab knows them: " + e);
        }
    }

    /**
     * A build put back all at once draws its cables' nets before all that hangs on them is ready, and leaves machines
     * out for good. So, a while after, each machine is told what a cable set beside it would tell it: to draw anew.
     */
    static void redraw(WorldServer w, Lab.Plot p) {
        String machine = "gregtech.api.metatileentity.BaseMetaTileEntity";
        for (Object o : new ArrayList<Object>(w.loadedTileEntityList)) {
            TileEntity te = (TileEntity) o;
            if (te.isInvalid() || !p.holds(te.xCoord, te.yCoord, te.zCoord) || !of(te, machine)) continue;
            try {
                kind(machine).getMethod("setCableUpdateDelay", int.class).invoke(te, 5);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("this GregTech's cables are not as the lab knows them: " + e);
            }
        }
    }

    /** What a GregTech block is behind its tile entity; null for all others. */
    static Object gt(TileEntity te) {
        return te == null ? null : call(te, TILE, "getMetaTileEntity");
    }

    /** The sides a pipe or cable holds to; null for what is neither. */
    static List<String> connected(Object mte) {
        if (!of(mte, CONNECT)) return null;
        List<String> out = new ArrayList<>();
        for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS) if (Boolean.TRUE.equals(call(mte, CONNECT, "isConnectedAtSide", d))) out.add(d.name().toLowerCase(Locale.ROOT));
        return out;
    }

    // ---------------------------------------------------------------------------------------------- looking

    private static final String[] FIELDS = { "mMachine", "mTemperature", "mProgresstime", "mMaxProgresstime", "mSteam", "mEUt", "mEfficiency" };
    private static final String[] TOLD = { "isActive", "isAllowedToWork", "getProgress", "getMaxProgress", "getStoredEU", "getEUCapacity", "getStoredSteam" };

    /** The numbers a GregTech machine keeps, by GregTech's names for them. */
    static Map<String, Object> numbers(TileEntity te) {
        Map<String, Object> g = new LinkedHashMap<>();
        Object mte = gt(te);
        if (mte == null) return g;
        for (String f : FIELDS) for (Class<?> c = mte.getClass(); c != null; c = c.getSuperclass()) try {
            java.lang.reflect.Field fd = c.getDeclaredField(f);
            fd.setAccessible(true);
            Object v = fd.get(mte);
            if (v instanceof Number || v instanceof Boolean) g.put(f, v);
            else if (v instanceof FluidStack) g.put(f, ((FluidStack) v).amount);
            break;
        } catch (NoSuchFieldException | IllegalAccessException e) {
            // Further up, or not this machine's.
        }
        for (String f : TOLD) try {
            g.put(f, te.getClass().getMethod(f).invoke(te));
        } catch (ReflectiveOperationException e) {
            // Not told.
        }
        return g;
    }

    static FluidStack[] tanks(TileEntity te) {
        if (!(te instanceof IFluidHandler)) return new FluidStack[0];
        FluidTankInfo[] info = ((IFluidHandler) te).getTankInfo(ForgeDirection.UNKNOWN);
        List<FluidStack> out = new ArrayList<>();
        if (info != null) for (FluidTankInfo i : info) if (i != null && i.fluid != null && i.fluid.getFluid() != null) out.add(i.fluid);
        return out.toArray(new FluidStack[0]);
    }

    /** Everything on a plot that holds or does something, and what lies or lives there. */
    static Map<String, Object> all(WorldServer w, Lab.Plot p) {
        Map<String, Object> m = Agent.yes();
        List<Object> out = new ArrayList<>(), loose = new ArrayList<>();
        for (TileEntity te : tiles(w, p)) {
            Map<String, Object> one = look(w, p, new int[] { te.xCoord, te.yCoord, te.zCoord }, false);
            one.remove("ok");
            out.add(one);
        }
        for (Object o : w.getEntitiesWithinAABB(net.minecraft.entity.Entity.class, net.minecraft.util.AxisAlignedBB.getBoundingBox(p.x, p.y, p.z, p.x + Lab.SIZE, p.y + Lab.HIGH, p.z + Lab.SIZE))) {
            if (o instanceof net.minecraft.entity.player.EntityPlayer) continue;
            net.minecraft.entity.Entity e = (net.minecraft.entity.Entity) o;
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("at", new double[] { Agent.r(e.posX - p.x), Agent.r(e.posY - p.y), Agent.r(e.posZ - p.z) });
            ItemStack st = e instanceof net.minecraft.entity.item.EntityItem ? ((net.minecraft.entity.item.EntityItem) e).getEntityItem() : null;
            one.put("what", st == null ? String.valueOf(net.minecraft.entity.EntityList.getEntityString(e)) : st.stackSize + " " + Spec.key(st) + " " + Spec.label(st));
            loose.add(one);
        }
        m.put("holds", out);
        m.put("loose", loose);
        return m;
    }

    static List<TileEntity> tiles(WorldServer w, Lab.Plot p) {
        List<TileEntity> out = new ArrayList<>();
        for (int cx = p.x >> 4; cx < p.x + Lab.SIZE >> 4; cx++) for (int cz = p.z >> 4; cz < p.z + Lab.SIZE >> 4; cz++) for (Object o : w.getChunkFromChunkCoords(cx, cz).chunkTileEntityMap.values()) {
            TileEntity te = (TileEntity) o;
            if (p.holds(te.xCoord, te.yCoord, te.zCoord)) out.add(te);
        }
        return out;
    }

    static Map<String, Object> look(World w, Lab.Plot p, int[] at, boolean whole) {
        Map<String, Object> m = Agent.yes();
        Block b = w.getBlock(at[0], at[1], at[2]);
        m.put("at", p.told(at[0], at[1], at[2]));
        m.put("id", Agent.blockName(b));
        m.put("meta", w.getBlockMetadata(at[0], at[1], at[2]));
        ItemStack as = b == Blocks.air ? null : LabSave.item((WorldServer) w, at[0], at[1], at[2]);
        if (as != null) m.put("called", Spec.label(as));
        TileEntity te = w.getTileEntity(at[0], at[1], at[2]);
        if (te == null) return m;
        if (te instanceof IInventory) {
            Map<String, Object> slots = new LinkedHashMap<>();
            IInventory inv = (IInventory) te;
            for (int i = 0; i < inv.getSizeInventory(); i++) {
                ItemStack st = inv.getStackInSlot(i);
                if (st != null) slots.put(String.valueOf(i), st.stackSize + " " + Spec.key(st) + " " + Spec.label(st));
            }
            m.put("size", inv.getSizeInventory());
            m.put("slots", slots);
        }
        Map<String, Object> tanks = new LinkedHashMap<>();
        for (FluidStack f : tanks(te)) tanks.merge(f.getFluid().getName(), f.amount, (x, y) -> (Integer) x + (Integer) y);
        if (te instanceof IFluidHandler) m.put("fluids", tanks);
        Object mte = gt(te);
        if (mte != null) {
            Map<String, Object> g = numbers(te);
            List<String> to = connected(mte);
            if (to != null) g.put("connected", to);
            else {
                g.put("facing", String.valueOf(facing(te, false)).toLowerCase(Locale.ROOT));
                if (facing(te, true) != null) g.put("output", String.valueOf(facing(te, true)).toLowerCase(Locale.ROOT));
            }
            m.put("gregtech", g);
        }
        if (whole) try {
            NBTTagCompound tag = new NBTTagCompound();
            te.writeToNBT(tag);
            String s = tag.toString();
            m.put("keeps", s.length() > 20000 ? s.substring(0, 20000) + " (and more)" : s);
        } catch (RuntimeException e) {
            // Not every tile entity can be written at any moment.
        }
        return m;
    }
}
