package com.philipxjm.agents;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

/**
 * GTNH Agents: players without an account or a client. An agent is a plain {@code EntityPlayerMP} whose connection
 * leads nowhere; the mod plays the part of its client, on the server, and holds it to what a client is held to (it
 * walks by the game's own physics, digs for as long as the block takes, reaches as far as a player's arm). Server
 * side only; clients without it can still join.
 */
@Mod(modid = AgentsMod.MODID, name = "GTNH Agents", version = Tags.VERSION, acceptableRemoteVersions = "*")
public class AgentsMod {

    public static final String MODID = "gtnhagents";

    static String bindHost = "127.0.0.1";
    static int port = 25620;
    static boolean httpEnabled = true;
    static String token = "";
    static int maxAgents = 8;

    private Control http;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Configuration cfg = new Configuration(new File(event.getModConfigurationDirectory(), "gtnhagents.cfg"));
        httpEnabled = cfg.getBoolean("enabled", "control", true, "Serve the control API (a planner outside the game talks to it).");
        bindHost = cfg.getString("host", "control", "127.0.0.1", "Address the control API listens on (keep it local: whoever reaches it commands the agents).");
        port = cfg.getInt("port", "control", 25620, 1, 65535, "Port of the control API.");
        token = cfg.getString("token", "control", "", "A secret every request must carry (Authorization: Bearer <token>). Empty: none asked for; set one if the port can be reached by anyone but the planner.");
        maxAgents = cfg.getInt("max", "agents", 8, 0, 64, "How many agents may be in the world at once.");
        if (cfg.hasChanged()) cfg.save();
        FMLCommonHandler.instance()
            .bus()
            .register(Agents.INSTANCE);
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        AgentLog.open();
        Agents.INSTANCE.serverStarted();
        if (!httpEnabled) return;
        try {
            http = new Control(bindHost, port, token);
            AgentLog.info("control API on " + bindHost + ":" + port + " (MCP at /mcp" + (token.trim().isEmpty() ? "" : ", token asked for") + ")");
        } catch (Exception e) {
            AgentLog.error("control API failed to start", e);
        }
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        if (http != null) http.stop();
        http = null;
        Agents.INSTANCE.serverStopping();
    }
}
