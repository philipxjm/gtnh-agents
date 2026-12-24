package com.philipxjm.agents;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemArmor;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S04PacketEntityEquipment;
import net.minecraft.network.play.server.S0BPacketAnimation;
import net.minecraft.network.play.server.S0CPacketSpawnPlayer;
import net.minecraft.network.play.server.S13PacketDestroyEntities;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityHeadLook;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;

/**
 * Who works in the lab, for whoever comes to look: a figure by the agent's name that flies from block to block with what
 * it places in its hand, and stands by while its test runs. It is a picture and nothing else. The clients in the lab are
 * told of a player there and the server has none: no inventory, no quests, nothing a machine or a creature could meet.
 * The lab's work is done at once, so the figure goes over it after the fact.
 */
final class LabFigure {

    private static final int STAYS = 1200, QUEUE = 48;
    private static final double FAR = 96D;
    private static final Map<String, LabFigure> ALL = new LinkedHashMap<>();

    /** Never put in a world: it lends the packets its number, name and place. */
    private static final class Body extends EntityPlayer {

        Body(World w, GameProfile who) {
            super(w, who);
        }

        @Override
        public void addChatMessage(IChatComponent c) {}

        @Override
        public boolean canCommandSenderUseCommand(int level, String command) {
            return false;
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates(0, 0, 0);
        }
    }

    private static final class Job {

        final int[] at;
        final ItemStack held;

        Job(int[] at, ItemStack held) {
            this.at = at;
            this.held = held;
        }
    }

    private final Body body;
    private final Set<EntityPlayerMP> seenBy = new HashSet<>();
    private final Deque<Job> jobs = new ArrayDeque<>();
    private Lab.Plot plot;
    private Job job;
    private int busy;
    private long until;
    private double x, y, z;

    private static final int[] COLOURS = { 0xE53935, 0x1E88E5, 0xFDD835, 0x43A047, 0x8E24AA, 0xFB8C00, 0x00ACC1, 0xF48FB1, 0xF5F5F5, 0x303030 };
    /** The colour of its clothes: by its name, or the next one nobody here wears. */
    private int colour;
    private final ItemStack[] clothes = { new ItemStack(Items.leather_boots), new ItemStack(Items.leather_leggings), new ItemStack(Items.leather_chestplate) };

    private LabFigure(WorldServer w, String name) {
        int n = COLOURS.length;
        colour = Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), n);
        for (int tries = 0; tries < n && ALL.values().stream().anyMatch(f -> f.colour == colour); tries++) colour = (colour + 1) % n;
        for (ItemStack st : clothes) ((ItemArmor) st.getItem()).func_82813_b(st, COLOURS[colour]);
        body = new Body(w, new GameProfile(UUID.nameUUIDFromBytes(("LabFigure:" + name).getBytes(StandardCharsets.UTF_8)), name));
    }

    /** The name an order says it comes from; the game shows no more than 16 letters of one. */
    static String by(JsonObject q) {
        String n = q.has("by") && q.get("by").isJsonPrimitive() ? q.get("by").getAsString().trim() : "";
        if (n.isEmpty()) return "Lab hand";
        if (!n.matches("[A-Za-z0-9_ -]{1,16}")) throw new IllegalArgumentException("by: a name of 1 to 16 letters, digits, _ or -");
        return n;
    }

    private static LabFigure of(Lab.Plot p, String name) {
        LabFigure f = ALL.get(name.toLowerCase(Locale.ROOT));
        if (f == null) {
            ALL.put(name.toLowerCase(Locale.ROOT), f = new LabFigure(LabWorld.get(), name));
            f.plot = null;
        }
        if (f.plot != p) {
            // From another plot it comes at once, to the walk by the sign.
            f.vanish();
            f.jobs.clear();
            f.job = null;
            f.plot = p;
            double[] s = f.stand();
            f.x = s[0];
            f.y = s[1];
            f.z = s[2];
            f.turn(p.x + Lab.SIZE / 2D, p.y + 1D, p.z + Lab.SIZE / 2D);
        }
        f.until = Lab.ticks + STAYS;
        return f;
    }

    /** By a plot, at nothing in particular (a reset, a test, a look). */
    static void at(Lab.Plot p, String name) {
        of(p, name);
    }

    /** What an action was done to, gone over in its turn; of a great many, some. */
    static void did(Lab.Plot p, String name, List<JsonObject> acts) {
        LabFigure f = of(p, name);
        int step = Math.max(1, (acts.size() + QUEUE - 1) / QUEUE);
        for (int i = 0; i < acts.size(); i += step) {
            JsonObject o = acts.get(i);
            if (!o.has("at")) continue;
            if (f.jobs.size() >= QUEUE) f.jobs.poll();
            try {
                f.jobs.add(new Job(p.cell(o, "at"), held(o)));
            } catch (RuntimeException e) {
                // (An action off the plot: it was refused, and nobody goes there.)
            }
        }
    }

    private static ItemStack held(JsonObject o) {
        for (String k : new String[] { "place", "use", "put" }) if (o.has(k)) try {
            String id = o.get(k).getAsString();
            return id.equals("hand") || id.endsWith("air") ? null : LabHands.stack(id, 1, null);
        } catch (RuntimeException e) {
            return null;
        }
        if (o.has("fluid")) return new ItemStack(Items.bucket);
        return null;
    }

    static List<String> on(Lab.Plot p) {
        List<String> out = new ArrayList<>();
        for (LabFigure f : ALL.values()) if (f.plot == p) out.add(f.body.getCommandSenderName());
        return out;
    }

    /** The plot somebody is at; null if they are at none. */
    static Lab.Plot where(String name) {
        LabFigure f = name == null ? null : ALL.get(name.toLowerCase(Locale.ROOT));
        return f == null ? null : f.plot;
    }

    static void gone(Lab.Plot p) {
        for (LabFigure f : new ArrayList<>(ALL.values())) if (p == null || f.plot == p) {
            f.vanish();
            ALL.remove(f.body.getCommandSenderName().toLowerCase(Locale.ROOT));
        }
    }

    static void tick(WorldServer w) {
        for (LabFigure f : new ArrayList<>(ALL.values())) {
            if (f.plot.running()) f.until = Math.max(f.until, Lab.ticks + 200);
            if (Lab.ticks > f.until) {
                f.vanish();
                ALL.remove(f.body.getCommandSenderName().toLowerCase(Locale.ROOT));
                continue;
            }
            f.live(w);
        }
    }

    // ---------------------------------------------------------------------------------------------- one figure

    /** Its place by the plot when it is at no block: on the walk, side by side with others there. */
    private double[] stand() {
        int n = 0;
        for (LabFigure f : ALL.values()) {
            if (f == this) break;
            if (f.plot == plot) n++;
        }
        return new double[] { plot.x + 2.5D + n * 2 % Lab.SIZE, plot.y, plot.z - 1.5D };
    }

    private void live(WorldServer w) {
        if (job == null && !jobs.isEmpty()) {
            job = jobs.poll();
            busy = 8;
            tell(new S04PacketEntityEquipment(body.getEntityId(), 0, job.held));
        }
        double[] to = job == null ? stand() : new double[] { job.at[0] + 0.5D, job.at[1] + 0.3D, job.at[2] - 1.2D };
        double dx = to[0] - x, dy = to[1] - y, dz = to[2] - z, far = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (far > 0.01D) {
            // (The more there is to go over, the quicker it goes.)
            double go = Math.min(1D, (0.5D + jobs.size() * 0.05D) / far);
            x += dx * go;
            y += dy * go;
            z += dz * go;
        }
        if (job != null) {
            turn(job.at[0] + 0.5D, job.at[1] + 0.5D, job.at[2] + 0.5D);
            if (far < 0.6D) {
                if (busy == 8) tell(new S0BPacketAnimation(body, 0));
                if (--busy <= 0 || jobs.size() > 12) {
                    job = null;
                    if (jobs.isEmpty()) tell(new S04PacketEntityEquipment(body.getEntityId(), 0, null));
                }
            }
        } else turn(plot.x + Lab.SIZE / 2D, plot.y + 1D, plot.z + Lab.SIZE / 2D);
        body.setPosition(x, y, z);

        seenBy.removeIf(p -> {
            if (p.worldObj == w && !p.isDead && w.playerEntities.contains(p) && near(p, FAR + 16D)) return false;
            // (Who has left the lab has forgotten it with the rest of the lab.)
            if (p.worldObj == w && !p.isDead) p.playerNetServerHandler.sendPacket(new S13PacketDestroyEntities(body.getEntityId()));
            return true;
        });
        for (Object o : w.playerEntities) {
            EntityPlayerMP p = (EntityPlayerMP) o;
            if (seenBy.contains(p) || p.playerNetServerHandler == null || !near(p, FAR)) continue;
            p.playerNetServerHandler.sendPacket(new S0CPacketSpawnPlayer(body));
            p.playerNetServerHandler.sendPacket(new S04PacketEntityEquipment(body.getEntityId(), 0, job == null ? null : job.held));
            for (int i = 1; i <= 3; i++) p.playerNetServerHandler.sendPacket(new S04PacketEntityEquipment(body.getEntityId(), i, clothes[i - 1]));
            seenBy.add(p);
        }
        if (far > 0.01D && Lab.ticks % 2 == 0 || Lab.ticks % 40 == 0) {
            tell(new S18PacketEntityTeleport(body));
            tell(new S19PacketEntityHeadLook(body, (byte) (int) (body.rotationYaw * 256F / 360F)));
        }
    }

    private boolean near(EntityPlayerMP p, double far) {
        return Math.abs(p.posX - x) < far && Math.abs(p.posZ - z) < far;
    }

    private void turn(double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - (y + 1.62D), dz = tz - z;
        body.rotationYaw = (float) (Math.atan2(dz, dx) * 180D / Math.PI) - 90F;
        body.rotationPitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180D / Math.PI);
    }

    private void tell(Packet p) {
        for (EntityPlayerMP who : seenBy) who.playerNetServerHandler.sendPacket(p);
    }

    private void vanish() {
        if (body.worldObj != null) for (EntityPlayerMP p : seenBy) if (p.worldObj == body.worldObj) p.playerNetServerHandler.sendPacket(new S13PacketDestroyEntities(body.getEntityId()));
        seenBy.clear();
    }
}
