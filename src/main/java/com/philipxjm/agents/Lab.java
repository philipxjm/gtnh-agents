package com.philipxjm.agents;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.event.entity.living.LivingSpawnEvent;
import net.minecraftforge.event.world.ExplosionEvent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * The lab's plots: squares of floor in a row of rows, each with a name, a lamp and a sign, one build and one test at a
 * time on each. A plot's chunks are held loaded while something is done with it and let go a minute after, so a lab
 * nobody uses costs nothing.
 */
public final class Lab {

    public static final Lab INSTANCE = new Lab();

    private Lab() {}

    /** A plot is SIZE by SIZE and HIGH high, every PITCH blocks; its floor is at FLOOR and its cell 0 0 0 on that. */
    static final int SIZE = 32, HIGH = 64, PITCH = 48, FLOOR = 63, MARGIN = 3, WIDE = 16;
    private static final int AWAKE = 1200;

    enum Light {
        IDLE(0), RUNNING(4), PASSED(5), FAILED(14);

        final int wool;

        Light(int wool) {
            this.wool = wool;
        }
    }

    /** How long a build put back is given before its nets are drawn anew: GregTech's machines do nothing in their first second. */
    private static final int SETTLED = 45;

    static final class Plot {

        final String name;
        final int index, x, y, z;
        Light light = Light.IDLE;
        /** The last test's end, in a few words. */
        String said = "";
        LabTest test;
        /** The server's tick at which a block on it was last set or joined: a cable's net told before that is out of date. */
        int wired;
        /** When the machines put back on it are to draw their cables' nets again ({@link LabHands#redraw}); 0: not. */
        private long redraw;
        /** What was not let onto it since it was last emptied ({@link LabLinks}), the first few; and the tile entities seen to be fit. */
        final java.util.Set<String> refused = new java.util.LinkedHashSet<>();
        java.util.Set<TileEntity> known = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        private ForgeChunkManager.Ticket ticket;
        private long until;

        Plot(String name, int index) {
            this.name = name;
            this.index = index;
            x = index % WIDE * PITCH;
            y = FLOOR + 1;
            z = index / WIDE * PITCH;
        }

        void refuse(String what) {
            if (refused.size() < 10) refused.add(what);
            AgentLog.info("lab: not let onto " + name + ": " + what);
        }

        boolean running() {
            return test != null && test.answer == null;
        }

        boolean awake() {
            return ticket != null;
        }

        boolean holds(int wx, int wy, int wz) {
            return wx >= x && wx < x + SIZE && wy >= y && wy < y + HIGH && wz >= z && wz < z + SIZE;
        }

        /** A cell of the plot (as an order writes it) as a place in the world. */
        int[] cell(JsonObject o, String key) {
            if (!o.has(key) || !o.get(key).isJsonArray() || o.getAsJsonArray(key).size() != 3) throw new IllegalArgumentException(key + ": [x, y, z] in the plot, from its corner, y 0 on the floor");
            int[] at = new int[3];
            for (int i = 0; i < 3; i++) at[i] = (int) Math.floor(o.getAsJsonArray(key).get(i).getAsDouble());
            if (at[0] < 0 || at[1] < 0 || at[2] < 0 || at[0] >= SIZE || at[1] >= HIGH || at[2] >= SIZE) throw new IllegalArgumentException(key + ": " + at[0] + " " + at[1] + " " + at[2] + " is outside the plot (" + SIZE + " by " + SIZE + ", " + HIGH + " high)");
            return new int[] { x + at[0], y + at[1], z + at[2] };
        }

        int[] told(int wx, int wy, int wz) {
            return new int[] { wx - x, wy - y, wz - z };
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("plot", name);
            m.put("light", light.name().toLowerCase(Locale.ROOT));
            if (!said.isEmpty()) m.put("last", said);
            m.put("corner", new int[] { x, y, z });
            if (running()) m.put("ticks", test.age);
            List<String> here = LabFigure.on(this);
            if (!here.isEmpty()) m.put("by", here);
            if (!refused.isEmpty()) m.put("refused", new ArrayList<>(refused));
            return m;
        }
    }

    private final Map<String, Plot> plots = new LinkedHashMap<>();
    /** The server's ticks since the start, for whoever waits a few of them from another thread. */
    static volatile long ticks;

    // ---------------------------------------------------------------------------------------------- the plots kept

    private static File dir() {
        File root = DimensionManager.getCurrentSaveRootDirectory();
        if (root == null) throw new IllegalStateException("no world is loaded");
        File d = new File(root, "gtnhagents-lab");
        d.mkdirs();
        return d;
    }

    void load() {
        plots.clear();
        if (!LabWorld.on) return;
        File f = new File(dir(), "plots.json");
        if (f.isFile()) try {
            JsonArray all = new JsonParser().parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).getAsJsonArray();
            for (JsonElement e : all) {
                JsonObject o = e.getAsJsonObject();
                Plot p = new Plot(o.get("name").getAsString(), o.get("index").getAsInt());
                p.light = Light.valueOf(o.get("light").getAsString());
                p.said = o.get("said").getAsString();
                if (p.light == Light.RUNNING) {
                    p.light = Light.IDLE;
                    p.said = "cut short: the server stopped";
                }
                plots.put(key(p.name), p);
            }
        } catch (Exception e) {
            AgentLog.error("reading the lab's plots", e);
        }
        AgentLog.info("lab in dimension " + AgentsMod.labDimension + ", " + plots.size() + " plots");
    }

    private void save() {
        JsonArray all = new JsonArray();
        for (Plot p : plots.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", p.name);
            o.addProperty("index", p.index);
            o.addProperty("light", p.light.name());
            o.addProperty("said", p.said);
            all.add(o);
        }
        try {
            Files.write(new File(dir(), "plots.json").toPath(), all.toString().getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            AgentLog.error("writing the lab's plots", e);
        }
    }

    void stop() {
        for (Plot p : plots.values()) {
            if (p.running()) p.test.end("the server stopped");
            sleep(p);
        }
        LabFigure.gone(null);
        plots.clear();
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    List<Plot> all() {
        return new ArrayList<>(plots.values());
    }

    Plot get(String name) {
        Plot p = name == null ? null : plots.get(key(name));
        if (p == null) throw new IllegalArgumentException("no plot named " + name + " ('lab' lists them, 'lab_reset' makes one)");
        return p;
    }

    /** A plot to change: there, awake, and with no test running on it. */
    Plot free(String name) {
        Plot p = get(name);
        if (p.running()) throw new IllegalStateException("a test is running on " + p.name + " ('lab_test' with only the plot waits for it, 'lab_stop' ends it)");
        wake(p);
        return p;
    }

    /** The plot by this name, made if there is none, with nothing on it or with a saved build. */
    Plot reset(String name, String to) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,24}")) throw new IllegalArgumentException("plot: a name of 1 to 24 letters, digits, _ or -");
        NBTTagCompound saved = to == null ? null : read(to);
        WorldServer w = LabWorld.get();
        Plot p = plots.get(key(name));
        if (p == null) {
            java.util.Set<Integer> taken = new java.util.HashSet<>();
            for (Plot q : plots.values()) taken.add(q.index);
            int i = 0;
            while (taken.contains(i)) i++;
            if (i >= AgentsMod.labPlots) throw new IllegalStateException("no more than " + AgentsMod.labPlots + " plots (config); 'lab_remove' frees one");
            plots.put(key(name), p = new Plot(name, i));
        }
        free(name);
        clear(w, p);
        floor(w, p);
        p.refused.clear();
        if (saved != null) {
            LabSave.put(w, p, saved);
            p.redraw = ticks + SETTLED;
        }
        p.test = null;
        light(p, Light.IDLE, "");
        return p;
    }

    void remove(String name) {
        Plot p = free(name);
        WorldServer w = LabWorld.get();
        LabFigure.gone(p);
        clear(w, p);
        for (int x = p.x - MARGIN; x < p.x + SIZE + MARGIN; x++) for (int z = p.z - MARGIN; z < p.z + SIZE + MARGIN; z++) for (int y = FLOOR; y < FLOOR + 6; y++) wipe(w, x, y, z);
        sleep(p);
        plots.remove(key(p.name));
        save();
    }

    private static void wipe(WorldServer w, int x, int y, int z) {
        if (w.getBlock(x, y, z) == Blocks.air) return;
        // (Its tile first, so that what it held does not spill.)
        w.removeTileEntity(x, y, z);
        w.setBlock(x, y, z, Blocks.air, 0, 2);
        w.removeTileEntity(x, y, z);
    }

    /** Everything on a plot gone, and what has run or fallen over its edge; the floor left. */
    static void clear(WorldServer w, Plot p) {
        int out = (PITCH - SIZE) / 2;
        for (int x = p.x - out; x < p.x + SIZE + out; x++) for (int z = p.z - out; z < p.z + SIZE + out; z++) for (int y = 255; y >= 0; y--) {
            if (y == FLOOR && !p.holds(x, p.y, z)) continue;
            wipe(w, x, y, z);
        }
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(p.x - out, -64, p.z - out, p.x + SIZE + out, 320, p.z + SIZE + out);
        for (Object o : new ArrayList<Object>(w.getEntitiesWithinAABB(Entity.class, box))) if (!(o instanceof EntityPlayer)) ((Entity) o).setDead();
    }

    /** A plot as it was taken ({@link LabSave#take}) a moment ago. */
    static void restore(WorldServer w, Plot p, NBTTagCompound was) {
        clear(w, p);
        floor(w, p);
        LabSave.put(w, p, was);
        p.redraw = ticks + SETTLED;
        INSTANCE.light(p, p.light, p.said);
    }

    private static void floor(WorldServer w, Plot p) {
        for (int x = p.x - MARGIN; x < p.x + SIZE + MARGIN; x++) for (int z = p.z - MARGIN; z < p.z + SIZE + MARGIN; z++) {
            boolean in = p.holds(x, p.y, z);
            // A board of 8 by 8 within, for the eye to count by; a dark walk about it.
            int meta = in ? ((x - p.x) / 8 + (z - p.z) / 8) % 2 == 0 ? 0 : 8 : 15;
            w.setBlock(x, FLOOR, z, Blocks.stained_hardened_clay, meta, 2);
        }
    }

    // ---------------------------------------------------------------------------------------------- the lamp

    void light(Plot p, Light light, String said) {
        p.light = light;
        p.said = said;
        WorldServer w = LabWorld.get();
        int x = p.x - 2, z = p.z + 3;
        for (int y = p.y; y < p.y + 4; y++) w.setBlock(x, y, z, y == p.y + 3 ? Blocks.glowstone : Blocks.wool, y == p.y + 3 ? 0 : light.wool, 2);
        w.setBlock(x, p.y, z - 1, Blocks.standing_sign, 8, 2);
        TileEntity te = w.getTileEntity(x, p.y, z - 1);
        if (te instanceof TileEntitySign) {
            String[] text = ((TileEntitySign) te).signText;
            text[0] = cut(p.name);
            text[1] = light == Light.IDLE ? "" : light.name();
            text[2] = cut(said);
            text[3] = said.length() > 15 ? cut(said.substring(15).trim()) : "";
            te.markDirty();
            w.markBlockForUpdate(x, p.y, z - 1);
        }
        save();
        if (light == Light.PASSED || light == Light.FAILED) for (Object o : w.playerEntities) {
            ((EntityPlayer) o).addChatMessage(new ChatComponentText((light == Light.PASSED ? "\u00a7a" : "\u00a7c") + p.name + " " + light.name().toLowerCase(Locale.ROOT) + "\u00a7r: " + said));
        }
    }

    private static String cut(String s) {
        return s.length() > 15 ? s.substring(0, 15) : s;
    }

    // ---------------------------------------------------------------------------------------------- awake, asleep

    void wake(Plot p) {
        p.until = ticks + AWAKE;
        if (p.ticket != null) return;
        WorldServer w = LabWorld.get();
        p.ticket = ForgeChunkManager.requestTicket(AgentsMod.instance, w, ForgeChunkManager.Type.NORMAL);
        if (p.ticket == null) throw new IllegalStateException("no more chunks may be held loaded (Forge's limit for a mod)");
        for (int cx = (p.x >> 4) - 1; cx <= (p.x >> 4) + 2; cx++) for (int cz = (p.z >> 4) - 1; cz <= (p.z >> 4) + 2; cz++) {
            ForgeChunkManager.forceChunk(p.ticket, new ChunkCoordIntPair(cx, cz));
            w.theChunkProviderServer.loadChunk(cx, cz);
        }
        LabLinks.sweep(w, p, true);
    }

    private static void sleep(Plot p) {
        if (p.ticket == null) return;
        try {
            ForgeChunkManager.releaseTicket(p.ticket);
        } catch (RuntimeException e) {
            AgentLog.error("letting go of a plot's chunks", e);
        }
        p.ticket = null;
        p.known.clear();
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ticks++;
        if (!LabWorld.on || plots.isEmpty()) return;
        boolean rain = false;
        for (Plot p : plots.values()) {
            if (p.ticket != null) LabLinks.sweep(LabWorld.get(), p, false);
            if (p.ticket != null && p.redraw != 0 && ticks >= p.redraw) {
                p.redraw = 0;
                LabHands.redraw(LabWorld.get(), p);
            }
            if (p.running()) {
                p.until = ticks + AWAKE;
                try {
                    p.test.tick();
                } catch (Throwable e) {
                    AgentLog.error("test on " + p.name, e);
                    p.test.end("error: " + e);
                }
                rain |= p.running() && p.test.rain;
            } else if (p.ticket != null && ticks > p.until) sleep(p);
        }
        WorldServer w = DimensionManager.getWorld(AgentsMod.labDimension);
        if (w == null || !LabWorld.is(w)) return;
        ((LabWorld.Provider) w.provider).rain = rain;
        LabFigure.tick(w);
    }

    boolean raining() {
        return ((LabWorld.Provider) LabWorld.get().provider).rain;
    }

    /** A blast on a plot stays on it, and is held against the test there. */
    @SubscribeEvent
    public void onBlast(ExplosionEvent.Detonate event) {
        if (!LabWorld.is(event.world)) return;
        double x = event.explosion.explosionX, y = event.explosion.explosionY, z = event.explosion.explosionZ;
        Plot on = null;
        for (Plot p : plots.values()) if (p.holds((int) Math.floor(x), Math.max(p.y, Math.min(p.y + HIGH - 1, (int) Math.floor(y))), (int) Math.floor(z))) on = p;
        final Plot at = on;
        event.getAffectedBlocks().removeIf(c -> at == null || !at.holds(c.chunkPosX, c.chunkPosY, c.chunkPosZ));
        if (at != null && at.running()) at.test.blast(at.told((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)));
    }

    @SubscribeEvent
    public void onSpawn(LivingSpawnEvent.CheckSpawn event) {
        if (LabWorld.is(event.world)) event.setResult(Event.Result.DENY);
    }

    // ---------------------------------------------------------------------------------------------- saved builds

    private static File file(String name) {
        if (!name.matches("[A-Za-z0-9_.-]{1,40}")) throw new IllegalArgumentException("a saved build's name is 1 to 40 letters, digits, _ . or -");
        return new File(dir(), key(name) + ".dat");
    }

    static NBTTagCompound read(String name) {
        File f = file(name);
        if (!f.isFile()) throw new IllegalArgumentException("no build saved as " + name + " (there are: " + String.join(", ", saved()) + ")");
        try (java.io.InputStream in = Files.newInputStream(f.toPath())) {
            return CompressedStreamTools.readCompressed(in);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("reading " + name + ": " + e.getMessage());
        }
    }

    static int store(Plot p, String name) {
        File f = file(name);
        NBTTagCompound t = LabSave.take(LabWorld.get(), p);
        try (java.io.OutputStream out = Files.newOutputStream(f.toPath())) {
            CompressedStreamTools.writeCompressed(t, out);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("writing " + name + ": " + e.getMessage());
        }
        return t.getTagList("cells", 10).tagCount();
    }

    static List<String> saved() {
        List<String> out = new ArrayList<>();
        String[] all = dir().list();
        if (all != null) for (String n : all) if (n.endsWith(".dat")) out.add(n.substring(0, n.length() - 4));
        java.util.Collections.sort(out);
        return out;
    }

    // ---------------------------------------------------------------------------------------------- a visit

    /** Where a visitor stands: at the corner of the walk, the lamp and its sign to the right and the plot ahead. */
    void visit(EntityPlayerMP who, Plot p) {
        if (Agents.INSTANCE.is(who)) throw new IllegalStateException("agents do not go into the lab: they work on it by orders");
        wake(p);
        NBTTagCompound kept = who.getEntityData();
        if (!LabWorld.is(who.worldObj)) {
            NBTTagCompound b = new NBTTagCompound();
            b.setInteger("dimension", who.dimension);
            b.setDouble("x", who.posX);
            b.setDouble("y", who.posY);
            b.setDouble("z", who.posZ);
            kept.setTag("gtnhagentsLabBack", b);
        }
        who.rotationYaw = -45F;
        LabWorld.send(who, LabWorld.get(), p.x - 1.5D, p.y, p.z - 1.5D);
    }

    static void back(EntityPlayerMP who) {
        if (!LabWorld.is(who.worldObj)) throw new IllegalStateException("you are not in the lab");
        NBTTagCompound b = who.getEntityData().getCompoundTag("gtnhagentsLabBack");
        WorldServer w = who.mcServer.worldServerForDimension(b.hasKey("dimension") ? b.getInteger("dimension") : 0);
        if (b.hasKey("x")) LabWorld.send(who, w, b.getDouble("x"), b.getDouble("y"), b.getDouble("z"));
        else {
            net.minecraft.util.ChunkCoordinates s = w.getSpawnPoint();
            LabWorld.send(who, w, s.posX + 0.5D, w.getTopSolidOrLiquidBlock(s.posX, s.posZ) + 0.5D, s.posZ + 0.5D);
        }
    }
}
