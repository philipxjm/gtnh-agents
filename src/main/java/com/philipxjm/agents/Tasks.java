package com.philipxjm.agents;

import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

/** The tasks of the first cut: the fewest that show a body can do what a player's does. */
final class Tasks {

    private Tasks() {}

    /**
     * Dig the head out of what came down on it (gravel, sand): a body's own doing, before whatever it was at, as
     * its breath is. The block the head is in is broken with what is in hand, and the next, till the head is free.
     */
    static final class Unbury extends Task {

        private int[] cell;
        private Block block;
        private float progress;
        private boolean begun;
        int dug;

        Unbury() {
            super("unbury");
        }

        /** The cell a body's head is stuck in, if it is (what the game suffocates it for). */
        static int[] cell(EntityPlayerMP p) {
            for (int i = 0; i < 8; i++) {
                double fx = ((i >> 0) % 2 - 0.5D) * p.width * 0.8D, fy = ((i >> 1) % 2 - 0.5D) * 0.1D, fz = ((i >> 2) % 2 - 0.5D) * p.width * 0.8D;
                int x = MathHelper.floor_double(p.posX + fx), y = MathHelper.floor_double(p.posY + p.getEyeHeight() + fy), z = MathHelper.floor_double(p.posZ + fz);
                if (p.worldObj.getBlock(x, y, z)
                    .isNormalCube()) return new int[] { x, y, z };
            }
            return null;
        }

        @Override
        Map<String, Object> tick(Agent a) {
            EntityPlayerMP p = a.player;
            World w = p.worldObj;
            // (Only while the head is in it: a body pushed out of what it was set down in, a portal's post, lets the post be.)
            int[] in = cell(p);
            if (cell != null && (in == null || in[0] != cell[0] || in[1] != cell[1] || in[2] != cell[2])) {
                if (begun) Packets.dig(a.handler, Packets.DIG_ABORT, cell[0], cell[1], cell[2], 0);
                cell = null;
            }
            if (cell == null) {
                cell = in;
                if (cell == null) return Agent.yes();
                block = w.getBlock(cell[0], cell[1], cell[2]);
                progress = 0F;
                begun = false;
            }
            if (w.getBlock(cell[0], cell[1], cell[2]) != block) {
                cell = null; // gone (or another come down in its place): looked at again
                return null;
            }
            float speed = block.getPlayerRelativeBlockHardness(p, w, cell[0], cell[1], cell[2]);
            if (speed <= 0F) return Agent.no(Agent.blockName(block) + " cannot be broken");
            if (!begun) {
                if (a.hitDelay > 0) return null;
                Packets.dig(a.handler, Packets.DIG_START, cell[0], cell[1], cell[2], 0);
                Packets.swing(a.handler);
                begun = true;
                if (speed >= 1F) {
                    dug++;
                    cell = null;
                }
                return null;
            }
            progress += speed;
            Packets.swing(a.handler);
            if (progress < 1F) return null;
            Packets.dig(a.handler, Packets.DIG_FINISH, cell[0], cell[1], cell[2], 0);
            a.hitDelay = 5;
            dug++;
            cell = null;
            return null;
        }
    }

    /** Hold the controls as given for some ticks, then let go. (All let go: a wait.) */
    static final class Hold extends Task {

        private final float forward, strafe;
        private final boolean jump, sneak, sprint;
        private final int ticks;

        Hold(float forward, float strafe, boolean jump, boolean sneak, boolean sprint, int ticks) {
            super("hold");
            this.forward = Math.max(-1F, Math.min(1F, forward));
            this.strafe = Math.max(-1F, Math.min(1F, strafe));
            this.jump = jump;
            this.sneak = sneak;
            this.sprint = sprint;
            this.ticks = ticks;
        }

        @Override
        Map<String, Object> tick(Agent a) {
            if (age >= ticks) return a.state();
            a.forward = forward;
            a.strafe = strafe;
            a.jump = jump;
            a.sneak = sneak;
            a.sprint = sprint;
            return null;
        }

        @Override
        void stop(Agent a) {
            a.forward = a.strafe = 0F;
            a.jump = a.sneak = a.sprint = false;
        }
    }

    /**
     * Walk straight at a point till within range of it, jumping at what stands in the way and swimming up in water.
     * No path is found: this is the stand-in a pathfinder takes the place of.
     */
    static final class Walk extends Task {

        private final double x, z, range;
        private final boolean sprint;
        private final int maxTicks;
        private double markX, markZ;
        private int markAge;

        Walk(double x, double z, double range, boolean sprint, int maxTicks) {
            super("walk");
            this.x = x;
            this.z = z;
            this.range = Math.max(0.05D, range);
            this.sprint = sprint;
            this.maxTicks = maxTicks;
        }

        @Override
        Map<String, Object> tick(Agent a) {
            EntityPlayerMP p = a.player;
            double dx = x - p.posX, dz = z - p.posZ;
            double d = Math.sqrt(dx * dx + dz * dz);
            // Arrived is there and at rest: a body let go at a walk slides on a quarter block (further on ice).
            double speed = Math.sqrt(p.motionX * p.motionX + p.motionZ * p.motionZ);
            float slide = !p.onGround ? 0.91F
                : p.worldObj.getBlock(MathHelper.floor_double(p.posX), MathHelper.floor_double(p.boundingBox.minY) - 1, MathHelper.floor_double(p.posZ)).slipperiness * 0.91F;
            double coast = speed / (1D - Math.min(slide, 0.99F));
            if (d <= range && speed < 0.003D) return over(a, true, null);
            if (age >= maxTicks) return over(a, false, "out of time, " + Agent.r(d) + " short");
            if (d <= range || coast >= d - range * 0.5D) {
                // Let go and slide in (or back, by the steps below, if the slide goes past).
                a.forward = a.strafe = 0F;
                a.jump = a.sprint = a.sneak = false;
                return null;
            }
            if (age == 0 || age - markAge >= 60) {
                if (age > 0 && Math.abs(p.posX - markX) + Math.abs(p.posZ - markZ) < 0.3D) return over(a, false, "stuck, " + Agent.r(d) + " short");
                markX = p.posX;
                markZ = p.posZ;
                markAge = age;
            }
            p.rotationYaw = (float) (Math.atan2(-dx, dz) * 180D / Math.PI);
            p.rotationPitch = 0F;
            a.forward = 1F;
            a.strafe = 0F;
            a.sprint = sprint && d > 2D;
            a.sneak = d < 0.4D;   // the last of it at a creep
            a.jump = p.isInWater() || p.isCollidedHorizontally && p.onGround;
            return null;
        }

        private Map<String, Object> over(Agent a, boolean arrived, String why) {
            Map<String, Object> m = arrived ? Agent.yes() : Agent.no(why);
            m.put("arrived", arrived);
            m.put("ticks", age);
            m.put("pos", new double[] { Agent.r(a.player.posX), Agent.r(a.player.posY), Agent.r(a.player.posZ) });
            return m;
        }

        @Override
        void stop(Agent a) {
            a.forward = a.strafe = 0F;
            a.jump = a.sprint = a.sneak = false;
        }
    }

    /**
     * Break a block as a client does: say the dig has begun, swing at it each tick for as long as the block takes with
     * what is in hand, say it is done. (The server keeps its own count, and breaks nothing said to be done too soon.)
     */
    static final class Dig extends Task {

        private final int x, y, z, maxTicks;
        private Block block;
        private int meta, side, digTicks;
        private float progress;
        private boolean begun, finished;
        /** Whether it may break what somebody built (the player asked for just this block to go). */
        private final boolean built;

        Dig(int x, int y, int z, int maxTicks) {
            this(x, y, z, maxTicks, false);
        }

        Dig(int x, int y, int z, int maxTicks, boolean built) {
            super("dig");
            this.x = x;
            this.y = y;
            this.z = z;
            this.maxTicks = maxTicks;
            this.built = built;
        }

        @Override
        Map<String, Object> tick(Agent a) {
            EntityPlayerMP p = a.player;
            World w = p.worldObj;
            if (!begun) {
                if (a.hitDelay > 0) return null;
                if (!built) {
                    String kept = Built.guard(w, x, y, z);
                    if (kept != null) throw new IllegalStateException(kept + ": it is left standing (broken only at a player's word, with \"built\": true)");
                }
                MovingObjectPosition hit = a.aim(x, y, z, -1);
                block = w.getBlock(x, y, z);
                meta = w.getBlockMetadata(x, y, z);
                side = hit.sideHit;
                boolean creative = p.theItemInWorldManager.isCreative();
                float speed = block.getPlayerRelativeBlockHardness(p, w, x, y, z);
                if (!creative && speed <= 0F) throw new IllegalArgumentException(Agent.blockName(block) + " cannot be broken with what is in hand");
                if (!creative && speed < 1F && 1F / speed > maxTicks) throw new IllegalArgumentException(
                    Agent.blockName(block) + " would take " + (int) Math.ceil(1F / speed) + " ticks with what is in hand (the limit given: " + maxTicks + ")");
                Packets.dig(a.handler, Packets.DIG_START, x, y, z, side);
                Packets.swing(a.handler);
                begun = true;
                if (creative) {
                    a.hitDelay = 5;
                    return over(a, w);
                }
                if (speed >= 1F) return over(a, w); // broken at a touch
                return null;
            }
            if (w.getBlock(x, y, z) != block || w.getBlockMetadata(x, y, z) != meta) throw new IllegalStateException("the block changed under the dig");
            a.aim(x, y, z, -1); // still in reach, still in sight
            progress += block.getPlayerRelativeBlockHardness(p, w, x, y, z);
            digTicks++;
            Packets.swing(a.handler);
            if (progress < 1F) return null;
            Packets.dig(a.handler, Packets.DIG_FINISH, x, y, z, side);
            a.hitDelay = 5;
            return over(a, w);
        }

        private Map<String, Object> over(Agent a, World w) {
            finished = true;
            boolean broken = w.getBlock(x, y, z) != block || w.getBlockMetadata(x, y, z) != meta;
            Map<String, Object> m = broken ? Agent.yes() : Agent.no("the server did not break it (protected, or a mod said no)");
            m.put("broken", broken);
            m.put("block", Agent.blockName(block));
            m.put("meta", meta);
            m.put("ticks", digTicks);
            return m;
        }

        @Override
        void stop(Agent a) {
            if (begun && !finished) Packets.dig(a.handler, Packets.DIG_ABORT, x, y, z, side);
        }
    }

    /**
     * Use the item in hand on nothing (eat, drink, draw a bow) and keep at it: till the use ends of itself, or for the
     * ticks given and then let go.
     */
    static final class UseItem extends Task {

        private final int release;
        private boolean begun;

        /** release: let go after this many ticks; 0, wait for the use to end of itself. */
        UseItem(int release) {
            super("use");
            this.release = release;
        }

        @Override
        Map<String, Object> tick(Agent a) {
            EntityPlayerMP p = a.player;
            if (!begun) {
                if (p.inventory.getCurrentItem() == null) throw new IllegalArgumentException("nothing in hand");
                Packets.useItem(a.handler, p.inventory.getCurrentItem());
                begun = true;
                if (!p.isUsingItem()) return over(a);
                return null;
            }
            if (!p.isUsingItem()) return over(a);
            if (release > 0 && age >= release || age >= 200) {
                Packets.dig(a.handler, Packets.RELEASE_USE, 0, 0, 0, 255);
                return over(a);
            }
            return null;
        }

        private Map<String, Object> over(Agent a) {
            Map<String, Object> m = a.state();
            m.put("ticks", age);
            return m;
        }

        @Override
        void stop(Agent a) {
            if (begun && a.player.isUsingItem()) Packets.dig(a.handler, Packets.RELEASE_USE, 0, 0, 0, 255);
        }
    }
}
