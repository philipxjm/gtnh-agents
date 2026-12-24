package com.philipxjm.agents;

import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.IProgressUpdate;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.Teleporter;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManagerHell;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.network.ForgeMessage;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.FMLEmbeddedChannel;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.FMLOutboundHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.handshake.NetworkDispatcher;
import cpw.mods.fml.relauncher.Side;

/**
 * The lab's dimension: nothing but air under a noon that does not pass, with no weather but what a test asks for and
 * no creatures. The server alone knows it for what it is. A client is told of it as one more surface world, which every
 * client has, so nobody needs this mod to go and look.
 */
public final class LabWorld {

    private LabWorld() {}

    /** Whether the dimension is there (the config asks for it and its number was free). */
    static boolean on;

    static void register() {
        on = false;
        if (!AgentsMod.lab) return;
        int id = AgentsMod.labDimension;
        if (DimensionManager.isDimensionRegistered(id) || !DimensionManager.registerProviderType(id, Provider.class, true)) {
            AgentLog.info("no lab: dimension " + id + " is another mod's (set lab.dimension in the config)");
            return;
        }
        DimensionManager.registerDimension(id, id);
        on = true;
    }

    static void unregister() {
        if (!on) return;
        on = false;
        DimensionManager.unregisterDimension(AgentsMod.labDimension);
        DimensionManager.unregisterProviderType(AgentsMod.labDimension);
    }

    static WorldServer get() {
        if (!on) throw new IllegalStateException("there is no lab on this server (lab.enabled in the config; logs/gtnhagents.log says if its dimension was taken)");
        WorldServer w = DimensionManager.getWorld(AgentsMod.labDimension);
        if (w == null) {
            DimensionManager.initDimension(AgentsMod.labDimension);
            w = DimensionManager.getWorld(AgentsMod.labDimension);
        }
        if (w == null) throw new IllegalStateException("the lab's dimension did not load");
        return w;
    }

    static boolean is(World w) {
        return on && w != null && w.provider instanceof Provider;
    }

    /** Before a client is told where its player is: the lab's number, as a surface world. */
    public static final class Client {

        @SubscribeEvent
        public void onConnection(FMLNetworkEvent.ServerConnectionFromClientEvent event) {
            if (!on || event.isLocal) return;
            NetworkDispatcher to = NetworkDispatcher.get(event.manager);
            if (to == null) return;
            try {
                FMLEmbeddedChannel ch = NetworkRegistry.INSTANCE.getChannel("FORGE", Side.SERVER);
                ch.attr(FMLOutboundHandler.FML_MESSAGETARGET).set(FMLOutboundHandler.OutboundTarget.DISPATCHER);
                ch.attr(FMLOutboundHandler.FML_MESSAGETARGETARGS).set(to);
                ch.writeOutbound(new ForgeMessage.DimensionRegisterMessage(AgentsMod.labDimension, 0));
            } catch (Throwable e) {
                AgentLog.error("telling a client of the lab", e);
            }
        }
    }

    /** Puts who comes where they are meant to stand, and builds no portal for it. */
    static final class To extends Teleporter {

        private final double x, y, z;

        To(WorldServer w, double x, double y, double z) {
            super(w);
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public void placeInPortal(Entity e, double px, double py, double pz, float yaw) {
            e.setLocationAndAngles(x, y, z, e.rotationYaw, 0F);
            e.motionX = e.motionY = e.motionZ = 0D;
            e.fallDistance = 0F;
        }

        @Override
        public boolean placeInExistingPortal(Entity e, double px, double py, double pz, float yaw) {
            placeInPortal(e, px, py, pz, yaw);
            return true;
        }

        @Override
        public boolean makePortal(Entity e) {
            return true;
        }

        @Override
        public void removeStalePortalLocations(long time) {}
    }

    static void send(EntityPlayerMP p, WorldServer w, double x, double y, double z) {
        if (p.worldObj != w) p.mcServer.getConfigurationManager().transferPlayerToDimension(p, w.provider.dimensionId, new To(w, x, y, z));
        p.playerNetServerHandler.setPlayerLocation(x, y, z, p.rotationYaw, p.rotationPitch);
    }

    public static final class Provider extends WorldProvider {

        /** Set by the tests under way: rain falls on the whole lab, there is no having it on one plot. */
        boolean rain;

        @Override
        protected void registerWorldChunkManager() {
            worldChunkMgr = new WorldChunkManagerHell(BiomeGenBase.plains, 0.4F);
        }

        @Override
        public IChunkProvider createChunkGenerator() {
            return new Nothing(worldObj);
        }

        @Override
        public String getDimensionName() {
            return "Agents' Lab";
        }

        @Override
        public boolean canRespawnHere() {
            return false;
        }

        @Override
        public int getRespawnDimension(EntityPlayerMP player) {
            return 0;
        }

        @Override
        public boolean canCoordinateBeSpawn(int x, int z) {
            return false;
        }

        @Override
        public float calculateCelestialAngle(long time, float partial) {
            return 0F;
        }

        @Override
        public void updateWeather() {
            worldObj.prevRainingStrength = worldObj.rainingStrength;
            worldObj.prevThunderingStrength = worldObj.thunderingStrength = 0F;
            worldObj.rainingStrength = rain ? 1F : 0F;
        }
    }

    /** Chunks of air, marked as peopled already so that no mod's ores or ruins are put in them. */
    private static final class Nothing implements IChunkProvider {

        private final World world;

        Nothing(World world) {
            this.world = world;
        }

        @Override
        public boolean chunkExists(int x, int z) {
            return true;
        }

        @Override
        public Chunk provideChunk(int x, int z) {
            Chunk c = new Chunk(world, new Block[32768], x, z);
            c.generateSkylightMap();
            c.isTerrainPopulated = true;
            c.isLightPopulated = true;
            return c;
        }

        @Override
        public Chunk loadChunk(int x, int z) {
            return provideChunk(x, z);
        }

        @Override
        public void populate(IChunkProvider p, int x, int z) {}

        @Override
        public boolean saveChunks(boolean all, IProgressUpdate progress) {
            return true;
        }

        @Override
        public boolean unloadQueuedChunks() {
            return false;
        }

        @Override
        public boolean canSave() {
            return true;
        }

        @Override
        public String makeString() {
            return "Lab";
        }

        @Override
        public List<BiomeGenBase.SpawnListEntry> getPossibleCreatures(EnumCreatureType type, int x, int y, int z) {
            return Collections.emptyList();
        }

        @Override
        public ChunkPosition func_147416_a(World w, String what, int x, int y, int z) {
            return null;
        }

        @Override
        public int getLoadedChunkCount() {
            return 0;
        }

        @Override
        public void recreateStructures(int x, int z) {}

        @Override
        public void saveExtraData() {}
    }
}
