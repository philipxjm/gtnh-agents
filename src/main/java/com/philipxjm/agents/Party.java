package com.philipxjm.agents;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

/**
 * The quest book's parties (BetterQuesting), whose members share what they get done. Agents belong to the party of the
 * player the config names ({@code agents.party}): each one that is in no party is taken in as if that player had sent
 * an invitation and the agent had accepted it. Without a name in the config an agent joins only where it was invited
 * and told to accept.
 * <p>
 * An agent gets what the book gives anyone who accepts an invitation: its own progress is wiped, the quests the party
 * has done count as done, and their rewards count as claimed.
 * <p>
 * All of it is touched on the server's thread only (the book itself copies the quests on a thread of its own).
 */
final class Party {

    private Party() {}

    /** Ticks between looks, and looks between two checks that nobody in the world has fallen behind. */
    private static final int EVERY = 40, CHECK = 15;

    private static boolean bound;
    private static String failed;
    private static Object manager, invitations, names;
    private static Map<UUID, Object> quests;
    private static Object member, partyName;
    private static Method getParty, partyById, entryId, entryValue, syncQuests, getStatus, setStatus, getMembers, getProperties, getProperty;
    private static Method getInvites, revoke, nameToId, idToName, isOp, updateName, sendParty, sendNames, resetUser, isComplete;

    @SuppressWarnings("unchecked")
    private static boolean bind() {
        if (bound || failed != null) return bound;
        try {
            Class<?> party = Class.forName("betterquesting.api.questing.party.IParty"), status = Class.forName("betterquesting.api.enums.EnumPartyStatus");
            Class<?> parties = Class.forName("betterquesting.questing.party.PartyManager"), entry = Class.forName("betterquesting.api2.storage.DBEntry");
            manager = parties.getField("INSTANCE")
                .get(null);
            getParty = parties.getMethod("getParty", UUID.class);
            partyById = Class.forName("betterquesting.api2.storage.IDatabase")
                .getMethod("getValue", int.class);
            syncQuests = parties.getMethod("SyncPartyQuests", party, UUID.class, boolean.class);
            entryId = entry.getMethod("getID");
            entryValue = entry.getMethod("getValue");
            getStatus = party.getMethod("getStatus", UUID.class);
            setStatus = party.getMethod("setStatus", UUID.class, status);
            getMembers = party.getMethod("getMembers");
            getProperties = party.getMethod("getProperties");
            member = status.getField("MEMBER")
                .get(null);
            partyName = Class.forName("betterquesting.api.properties.NativeProps")
                .getField("NAME")
                .get(null);
            getProperty = Class.forName("betterquesting.api.properties.IPropertyContainer")
                .getMethod("getProperty", Class.forName("betterquesting.api.properties.IPropertyType"));
            Class<?> invites = Class.forName("betterquesting.questing.party.PartyInvitations");
            invitations = invites.getField("INSTANCE")
                .get(null);
            getInvites = invites.getMethod("getPartyInvites", UUID.class);
            revoke = invites.getMethod("revokeInvites", UUID.class, int[].class);
            Class<?> cache = Class.forName("betterquesting.storage.NameCache");
            names = cache.getField("INSTANCE")
                .get(null);
            nameToId = cache.getMethod("getUUID", String.class);
            idToName = cache.getMethod("getName", UUID.class);
            isOp = cache.getMethod("isOP", UUID.class);
            updateName = cache.getMethod("updateName", EntityPlayerMP.class);
            sendParty = Class.forName("betterquesting.network.handlers.NetPartySync")
                .getMethod("quickSync", int.class);
            sendNames = Class.forName("betterquesting.network.handlers.NetNameSync")
                .getMethod("quickSync", EntityPlayerMP.class, int.class);
            Class<?> quest = Class.forName("betterquesting.api.questing.IQuest");
            resetUser = quest.getMethod("resetUser", UUID.class, boolean.class);
            isComplete = quest.getMethod("isComplete", UUID.class);
            quests = (Map<UUID, Object>) Class.forName("betterquesting.questing.QuestDatabase")
                .getField("INSTANCE")
                .get(null);
            bound = true;
        } catch (Throwable t) {
            failed = "the quest book's parties could not be reached here (" + t + ")";
            AgentLog.info(failed);
        }
        return bound;
    }

    // ------------------------------------------------------------------------------------------------ the agents' party

    /** The agents that have been taken into the party once: one that is no longer in it was put out, and stays out. */
    private static final Set<UUID> BROUGHT = new LinkedHashSet<>();
    /** The party they were taken into, as "id owner", and the thing itself (another one by its number is another party). */
    private static String broughtTo = "";
    private static Object held;
    private static int rest, looks;
    private static String said;
    /** Who was behind at the last check. */
    private static Set<UUID> behind = new HashSet<>();

    static void load() {
        BROUGHT.clear();
        broughtTo = "";
        held = null;
        said = null;
        rest = looks = 0;
        behind = new HashSet<>();
        java.io.File f = file();
        if (f == null || !f.isFile()) return;
        try {
            List<String> lines = java.nio.file.Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i)
                    .trim();
                if (i == 0) broughtTo = line;
                else if (!line.isEmpty()) BROUGHT.add(UUID.fromString(line));
            }
        } catch (java.io.IOException | IllegalArgumentException e) {
            AgentLog.error("reading who was in the quest party", e);
        }
    }

    private static java.io.File file() {
        java.io.File dir = net.minecraftforge.common.DimensionManager.getCurrentSaveRootDirectory();
        return dir == null ? null : new java.io.File(dir, "gtnhagents-party.txt");
    }

    private static void save() {
        java.io.File f = file();
        if (f == null) return;
        List<String> lines = new ArrayList<>();
        lines.add(broughtTo);
        for (UUID u : BROUGHT) lines.add(u.toString());
        try {
            java.nio.file.Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            AgentLog.error("writing who was in the quest party", e);
        }
    }

    /** Said once, not at every look. */
    private static void say(String what) {
        if (what.equals(said)) return;
        said = what;
        AgentLog.info("quest party: " + what);
    }

    /** Each tick: now and then, an agent that belongs in the party and is in none is taken in. */
    static void tick() {
        if (AgentsMod.party.isEmpty() || ++rest < EVERY) return;
        rest = 0;
        if (!bind()) return;
        try {
            look();
        } catch (Throwable t) {
            say("not looked after: " + why(t));
        }
    }

    private static void look() throws Exception {
        UUID owner = (UUID) nameToId.invoke(names, AgentsMod.party);
        Object entry = owner == null ? null : getParty.invoke(manager, owner);
        if (entry == null) {
            // (Given up, or not made yet. The next one is a new party, open to all of them.)
            held = null;
            if (!BROUGHT.isEmpty()) {
                BROUGHT.clear();
                save();
            }
            say(owner == null ? "the quest book does not know " + AgentsMod.party + " yet (they have to join the server once)" : AgentsMod.party + " is in no party: make one in the quest book");
            return;
        }
        int id = (Integer) entryId.invoke(entry);
        Object party = entryValue.invoke(entry);
        String to = id + " " + owner;
        if (held != null && held != party || !to.equals(broughtTo)) {
            BROUGHT.clear();
            broughtTo = to;
            save();
        }
        held = party;
        boolean mayInvite = !"MEMBER".equals(String.valueOf(getStatus.invoke(party, owner))) || (Boolean) isOp.invoke(names, owner);
        for (Agent a : Agents.INSTANCE.all()) {
            UUID who = a.player.getUniqueID();
            Object in = getParty.invoke(manager, who);
            if (in != null) {
                if ((Integer) entryId.invoke(in) == id && BROUGHT.add(who)) save();
                continue;
            }
            if (!invited(who).contains(id)) {
                if (BROUGHT.contains(who)) continue;
                if (!mayInvite) {
                    say(AgentsMod.party + " is a plain member of the party and may not invite: the agents need an invitation from its owner");
                    continue;
                }
            }
            enter(a, id, party);
            if (BROUGHT.add(who)) save();
            Inbox.note((String) null, a.name + " joined the quest party \"" + title(party) + "\"");
            // (One at a time: each has the whole book gone through. And no check on top of the book's own copying.)
            looks = 0;
            return;
        }
        if (++looks < CHECK) return;
        looks = 0;
        catchUp(party);
    }

    /**
     * What accepting an invitation does (betterquesting PartyInvitations.acceptInvite), but for one thing: there the
     * quests are brought level for every member with the rewards marked as claimed, which would cost a player who is
     * away the rewards of what the others did meanwhile. Here only the one who joins is brought level so.
     */
    private static void enter(Agent a, int id, Object party) throws Exception {
        UUID who = a.player.getUniqueID();
        // (A client asks for the book as it joins, and is written down by name then. Nobody asks for an agent.)
        updateName.invoke(names, a.player);
        for (Object quest : new ArrayList<>(quests.values())) resetUser.invoke(quest, who, true);
        setStatus.invoke(party, who, member);
        syncQuests.invoke(null, party, who, true);
        revoke.invoke(invitations, who, new int[] { id });
        sendParty.invoke(null, id);
        sendNames.invoke(null, null, id);
        AgentLog.info(a.name + " joined the quest party " + id + " \"" + title(party) + "\"");
    }

    /**
     * What a member began before another joined is not shared, so a quest can end for the one and stay open for the
     * other. The book sets that right whenever a member logs in; agents seldom do, so it is asked to here. Only for who
     * is in the world, and only when still behind at a second check: what is just being finished settles by itself.
     */
    @SuppressWarnings("unchecked")
    private static void catchUp(Object party) throws Exception {
        List<UUID> all = new ArrayList<>((List<UUID>) getMembers.invoke(party)), here = new ArrayList<>();
        boolean agents = false;
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP p = (EntityPlayerMP) o;
            if (!all.contains(p.getUniqueID())) continue;
            here.add(p.getUniqueID());
            agents |= Agents.INSTANCE.is(p);
        }
        Set<UUID> now = new HashSet<>();
        if (agents) for (Object quest : new ArrayList<>(quests.values())) {
            boolean done = false;
            for (UUID u : all) if (done = (Boolean) isComplete.invoke(quest, u)) break;
            if (done) for (UUID u : here) if (!now.contains(u) && !(Boolean) isComplete.invoke(quest, u)) now.add(u);
        }
        for (UUID u : now) if (behind.contains(u)) syncQuests.invoke(null, party, u, false);
        behind = now;
    }

    // ------------------------------------------------------------------------------------------------ told and asked

    @SuppressWarnings("unchecked")
    private static List<Integer> invited(UUID who) throws Exception {
        List<Integer> out = new ArrayList<>();
        for (Map.Entry<Integer, Long> e : (List<Map.Entry<Integer, Long>>) getInvites.invoke(invitations, who)) if (e.getValue() > System.currentTimeMillis()) out.add(e.getKey());
        return out;
    }

    private static String title(Object party) throws Exception {
        return String.valueOf(getProperty.invoke(getProperties.invoke(party), partyName))
            .replaceAll("\u00a7.?", "");
    }

    private static String why(Throwable t) {
        return String.valueOf(t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> brief(int id, Object party) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", title(party));
        List<Object> members = new ArrayList<>();
        for (UUID u : (List<UUID>) getMembers.invoke(party)) members.add(idToName.invoke(names, u) + " (" + String.valueOf(getStatus.invoke(party, u))
            .toLowerCase(java.util.Locale.ROOT) + ")");
        m.put("members", members);
        return m;
    }

    /** The party an agent is in and those it is invited to; with a number, that invitation accepted first. */
    static Map<String, Object> told(Agent a, Integer accept) {
        if (!bind()) return Agent.no(failed);
        try {
            UUID who = a.player.getUniqueID();
            Object in = getParty.invoke(manager, who);
            if (accept != null) {
                if (in != null) return Agent.no(a.name + " is in a party already");
                Object party = invited(who).contains(accept) ? partyById.invoke(manager, accept) : null;
                if (party == null) return Agent.no("no invitation to a party " + accept + ": a member who may invite sends one from the quest book");
                enter(a, accept, party);
                in = getParty.invoke(manager, who);
            }
            Map<String, Object> m = Agent.yes();
            m.put("party", in == null ? "none" : brief((Integer) entryId.invoke(in), entryValue.invoke(in)));
            List<Object> open = new ArrayList<>();
            for (int id : invited(who)) {
                Object party = partyById.invoke(manager, id);
                if (party != null) open.add(brief(id, party));
            }
            m.put("invitations", open);
            if (!AgentsMod.party.isEmpty()) m.put("belongs", "with " + AgentsMod.party + " (config)" + (in == null && said != null ? ": " + said : ""));
            return m;
        } catch (Throwable t) {
            return Agent.no("the quest book's parties could not be read (" + why(t) + ")");
        }
    }
}
