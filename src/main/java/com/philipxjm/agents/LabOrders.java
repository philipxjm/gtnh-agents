package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** The lab's orders, as the control API and a planner have them. None of them needs an agent, and none costs anything. */
final class LabOrders {

    private LabOrders() {}

    interface Order {

        Object run(JsonObject q) throws Exception;
    }

    static final Map<String, Order> ALL = new LinkedHashMap<>();

    private static <T> T now(Callable<T> job) throws Exception {
        return Agents.call(job, 60);
    }

    private static String str(JsonObject q, String key) {
        return q.has(key) && q.get(key).isJsonPrimitive() ? q.get(key).getAsString() : null;
    }

    static {
        ALL.put("lab", q -> now(() -> {
            LabWorld.get();
            List<Object> out = new ArrayList<>();
            for (Lab.Plot p : Lab.INSTANCE.all()) out.add(p.json());
            Map<String, Object> m = Agent.yes();
            m.put("dimension", AgentsMod.labDimension);
            m.put("size", new int[] { Lab.SIZE, Lab.HIGH, Lab.SIZE });
            m.put("plots", out);
            m.put("saved", Lab.saved());
            return m;
        }));
        ALL.put("lab_reset", q -> now(() -> {
            String by = LabFigure.by(q);
            Map<String, Object> m = Agent.yes();
            Lab.Plot p = Lab.INSTANCE.reset(str(q, "plot"), str(q, "to"));
            LabFigure.at(p, by);
            m.putAll(p.json());
            return m;
        }));
        ALL.put("lab_remove", q -> now(() -> {
            Lab.INSTANCE.remove(str(q, "plot"));
            return Agent.yes();
        }));
        ALL.put("lab_do", LabOrders::act);
        ALL.put("lab_see", q -> now(() -> {
            Lab.Plot p = Lab.INSTANCE.get(str(q, "plot"));
            Lab.INSTANCE.wake(p);
            if (q.has("by")) LabFigure.at(p, LabFigure.by(q));
            WorldServer w = LabWorld.get();
            if (q.has("at")) return LabHands.look(w, p, p.cell(q, "at"), true);
            return q.has("all") && q.get("all").getAsBoolean() ? LabHands.all(w, p) : LabSave.blueprint(w, p);
        }));
        ALL.put("lab_save", q -> now(() -> {
            Lab.Plot p = Lab.INSTANCE.free(str(q, "plot"));
            String as = str(q, "as") == null ? p.name : str(q, "as");
            Map<String, Object> m = Agent.yes();
            m.put("saved", as);
            m.put("blocks", Lab.store(p, as));
            return m;
        }));
        ALL.put("lab_test", LabOrders::test);
        ALL.put("lab_stop", q -> now(() -> {
            Lab.Plot p = Lab.INSTANCE.get(str(q, "plot"));
            if (!p.running()) throw new IllegalStateException("no test is running on " + p.name);
            p.test.end("stopped");
            return p.test.answer;
        }));
    }

    /** Waits, on the asker's thread, until the server has lived so many ticks more. */
    private static void pass(int ticks) throws InterruptedException {
        long to = Lab.ticks + ticks, giveUp = System.currentTimeMillis() + 30000L;
        while (Lab.ticks < to && System.currentTimeMillis() < giveUp) Thread.sleep(20);
    }

    private static Object act(JsonObject q) throws Exception {
        if (!q.has("do") || !q.get("do").isJsonArray()) throw new IllegalArgumentException("do: a list of actions");
        JsonArray all = q.getAsJsonArray("do");
        List<JsonObject> acts = new ArrayList<>();
        for (JsonElement e : all) {
            if (!e.isJsonObject()) throw new IllegalArgumentException("do: each action is an object");
            JsonObject o = e.getAsJsonObject();
            LabHands.word(o);
            if (o.has("rain")) throw new IllegalArgumentException("rain is for a test's steps");
            acts.add(o);
        }
        String by = LabFigure.by(q);
        if (acts.isEmpty()) throw new IllegalArgumentException("do: nothing in it");
        Lab.Plot plot = now(() -> {
            Lab.Plot p = Lab.INSTANCE.get(str(q, "plot"));
            boolean was = p.awake();
            Lab.INSTANCE.free(p.name);
            LabFigure.did(p, by, acts);
            return was ? p : null;
        });
        // (A plot just woken, or a machine just placed, takes nothing in for its first ticks.)
        boolean fresh = plot == null;
        List<Object> failed = new ArrayList<>(), did = new ArrayList<>();
        int ok = 0, i = 0;
        // Pipes hold to their neighbours once all of those stand: what "connect" says beside a "place" is done after.
        List<JsonObject> holds = new ArrayList<>();
        while (i < acts.size()) {
            boolean placing = acts.get(i).has("place");
            if (!placing) {
                if (fresh) pass(10);
                fresh = false;
            }
            int from = i;
            while (i < acts.size() && acts.get(i).has("place") == placing) i++;
            if (placing) fresh = true;
            ok += some(q, acts.subList(from, i), from, did, failed, holds);
            if (placing && !holds.isEmpty()) {
                pass(10);
                fresh = false;
                some(q, holds, from, did, failed, null);
                holds.clear();
            }
        }
        Map<String, Object> m = failed.isEmpty() ? Agent.yes() : Agent.no(failed.size() + " of " + acts.size() + " could not be done");
        m.put("done", ok);
        if (!did.isEmpty()) m.put("did", did);
        if (!failed.isEmpty()) m.put("failed", failed.size() > 20 ? new ArrayList<>(failed.subList(0, 20)) : failed);
        return m;
    }

    private static int some(JsonObject q, List<JsonObject> acts, int from, List<Object> did, List<Object> failed, List<JsonObject> holds) throws Exception {
        return now(() -> {
            Lab.Plot p = Lab.INSTANCE.free(str(q, "plot"));
            int ok = 0, i = from - 1;
            for (JsonObject o : acts) {
                i++;
                boolean both = o.has("place") && o.has("connect");
                JsonObject one = o;
                if (both) {
                    one = new JsonObject();
                    JsonObject hold = new JsonObject();
                    for (Map.Entry<String, JsonElement> e : o.entrySet()) if (!e.getKey().equals("connect")) one.add(e.getKey(), e.getValue());
                    hold.add("connect", o.get("connect"));
                    hold.add("at", o.get("at"));
                    if (o.getAsJsonArray("connect").size() > 0) holds.add(hold);
                }
                Map<String, Object> t = new LinkedHashMap<>();
                t.put(holds == null ? "connecting" : "action", holds == null ? o.get("at") : (Object) i);
                try {
                    long n = LabHands.act(p, one);
                    ok++;
                    long asked = LabHands.asked(one);
                    if (asked >= 0) {
                        t.put("asked", asked);
                        t.put("wentIn", n);
                        did.add(t);
                    } else if (one.has("layout")) {
                        t.put("laidOut", n);
                        did.add(t);
                    } else if (one.has("take") || one.has("use")) {
                        t.put(one.has("take") ? "tookOut" : "answered", one.has("take") ? (Object) n : n > 0);
                        did.add(t);
                    }
                } catch (RuntimeException e) {
                    t.put("error", e.getMessage() == null ? e.toString() : e.getMessage());
                    failed.add(t);
                }
            }
            return ok;
        });
    }

    private static Object test(JsonObject q) throws Exception {
        LabTest t = now(() -> {
            Lab.Plot p = Lab.INSTANCE.get(str(q, "plot"));
            if (!q.has("expect") && !q.has("steps")) {
                if (p.test == null) throw new IllegalArgumentException("no test has been run on " + p.name + " since the server started: give 'expect'");
                return p.test;
            }
            String by = LabFigure.by(q);
            Lab.INSTANCE.free(p.name);
            LabTest n = new LabTest(p, q);
            String from = str(q, "from");
            if (from != null) {
                Lab.INSTANCE.reset(p.name, from);
            }
            p.test = n;
            LabFigure.at(p, by);
            Lab.INSTANCE.light(p, Lab.Light.RUNNING, "");
            return n;
        });
        double wait = q.has("wait") ? q.get("wait").getAsDouble() : 3600D;
        try {
            return t.done.get((long) (Math.max(0D, Math.min(3600D, wait)) * 1000D), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            Map<String, Object> m = Agent.yes();
            m.put("running", t.plot.name);
            m.put("tick", t.age);
            m.put("of", t.ticks);
            m.put("note", "not over yet: 'lab_test' with only the plot goes on waiting for it, 'lab_stop' ends it");
            return m;
        }
    }

    static void tools() {
        String plot = "plot:string!:the plot's name", by = "by:string:who does this (your agent's name, 16 letters at most): a figure of that name is seen at the work by players who visit", cells = " Cells are [x, y, z] from the plot's corner: x east and z south 0 to 31, y 0 (on the floor) to 63.";
        Tools.tool("lab", "The lab: a world of its own to try builds in, where everything is free and at once and nothing is anybody's. Lists its plots with their lights (idle, "
            + "running, passed, failed) and the builds saved. No agent is needed or let in; what leaves the lab is a blueprint and its list of materials ('lab_see'), never items.");
        Tools.tool("lab_reset", "An empty plot by this name: made if there is none, cleared if there is. With 'to', a saved build is put on it as it was saved, with what its machines held.",
            "plot:string!:a name for the plot, 1 to 24 letters, digits, _ or -", "to:string:the saved build to put on it", by);
        Tools.tool("lab_remove", "Give a plot up: all on it is gone (saved builds are kept).", plot);
        Tools.tool("lab_do", "Do things on a plot, in order, for nothing." + cells + " Each action is an object with one of these words. "
            + "{\"place\": \"id@damage\", \"at\"}: a block by its item (as 'items' tells it; \"air\" takes away), with \"to\" a whole box, \"facing\" for a GregTech machine's front and \"output\" for the side it gives out by, "
            + "\"connect\": [sides] for its pipes and cables (which hold to nothing else), \"meta\" for the way another block is turned, \"side\" the face it hangs on. "
            + "{\"connect\": [sides], \"at\"} and {\"face\": side, \"at\"} and {\"output\": side, \"at\"}: the same for what stands. "
            + "{\"use\": \"id@damage\" or \"hand\", \"at\", \"side\", \"sneak\", \"hit\": [x, y, z]}: a right click (a cover, a wrench, a lever). "
            + "{\"put\": \"id@damage\", \"count\", \"at\"}: items into a machine or chest, to where it takes them, or by \"side\", or into \"slot\" whatever it is (so a hand fills what takes nothing by its sides, as a Bricked Blast Furnace). "
            + "{\"fluid\": name, \"count\": mB, \"at\"}. {\"eu\": volts, \"amps\", \"at\", \"side\"}: power for one tick, as from a cable (too high a voltage blows a machine up). "
            + "{\"take\": kind as for 'find', \"count\", \"slot\", \"at\"}: items out, and gone. {\"layout\": 1, \"at\"}: the whole multiblock about its controller (stood there and faced first), by the mod's own plan; "
            + "its number is the size or tier where there are several. Hatches are placed after, in place of casings. What reaches out of its plot (ender chests, wireless hatches and covers, quantum links, teleporters) is refused. Sides are up, down, north, south, east, west.", plot, "do:array!:the actions", by);
        Tools.tool("lab_see", "What is on a plot: nothing on a plot is hidden. With 'at', one block, what it holds, a GregTech machine's own numbers, and all else it keeps ('keeps', as the game saves it); with 'all', "
            + "every block on the plot that holds or does something, and what lies loose; with neither, the blueprint of the whole (its blocks in the "
            + "words 'lab_do' places them by) and what materials it takes." + cells, plot, "at:xyz:one cell", "all:boolean:every machine, chest and pipe at once, with what is in it", by);
        Tools.tool("lab_save", "Keep a plot's build as it stands, under a name, for 'lab_reset' and 'lab_test'.", plot, "as:string:the name (the plot's unless given); one kept so before is replaced");
        Tools.tool("lab_test", "Run a test on a plot: its lamp goes yellow, then green or red. In 'ticks' ticks (20 a second) the 'steps' are done, each an action as in 'lab_do' (or "
            + "{\"rain\": true}, which rains on every plot) with \"tick\" (when, 0 unless given), \"every\" (again each so many ticks) and \"until\" (the last tick): so steam is fed by "
            + "{\"fluid\": \"steam\", \"count\": 30, \"at\": [..], \"every\": 1}, cut by an \"until\", and a pipe broken by {\"place\": \"air\", \"at\": [..], \"tick\": 600}. "
            + "At the end each of 'expect' must be so: {\"item\": kind as for 'find'} or {\"fluid\": name} counted at \"at\" or on the whole plot, {\"field\": a number 'lab_see' tells "
            + "(mMachine, isActive), \"at\"}, or {\"block\": kind, \"at\"}, with \"min\" and \"max\" (min 1 with neither; true counts as 1). A build that exploded or lost a block fails. "
            + "The answer tells what was found, since which tick, and how much of each feed went in. With only 'plot': wait for the test there, or the last one's answer.", plot,
            "ticks:integer:how long (1200 unless given)", "steps:array:what is done meanwhile", "expect:array:what must be so at the end",
            "from:string:a saved build to put on the plot first, so that a test run again begins the same", "loss:boolean:blocks may be lost and things blow up", by,
            "wait:number:seconds to wait for it before answering that it is still running (45 unless given)");
        Tools.tool("lab_stop", "End the test on a plot, not passed.", plot);
    }

    /** What a player may ask of the lab in the game. */
    static final class Command extends net.minecraft.command.CommandBase {

        @Override
        public String getCommandName() {
            return "lab";
        }

        @Override
        public String getCommandUsage(net.minecraft.command.ICommandSender s) {
            return "/lab [list | go <plot or agent> [player] | back [player] | stop <plot>]";
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 2;
        }

        @Override
        public void processCommand(net.minecraft.command.ICommandSender s, String[] a) {
            String what = a.length == 0 ? "list" : a[0];
            try {
                switch (what) {
                    case "list":
                        LabWorld.get();
                        if (Lab.INSTANCE.all().isEmpty()) say(s, "no plots yet");
                        for (Lab.Plot p : Lab.INSTANCE.all()) say(s, p.name + ": " + p.light.name().toLowerCase(java.util.Locale.ROOT) + (p.said.isEmpty() ? "" : " (" + p.said + ")") + (LabFigure.on(p).isEmpty() ? "" : ", " + String.join(", ", LabFigure.on(p)) + " there"));
                        return;
                    case "go":
                        Lab.Plot to = LabFigure.where(a.length > 1 ? a[1] : null);
                        Lab.INSTANCE.visit(a.length > 2 ? getPlayer(s, a[2]) : player(s), to != null ? to : Lab.INSTANCE.get(a.length > 1 ? a[1] : null));
                        return;
                    case "back":
                        Lab.back(a.length > 1 ? getPlayer(s, a[1]) : player(s));
                        return;
                    case "stop": {
                        Lab.Plot p = Lab.INSTANCE.get(a.length > 1 ? a[1] : null);
                        if (p.running()) p.test.end("stopped");
                        return;
                    }
                    default:
                        throw new net.minecraft.command.WrongUsageException(getCommandUsage(s));
                }
            } catch (IllegalArgumentException | IllegalStateException e) {
                say(s, e.getMessage());
            }
        }

        private static EntityPlayerMP player(net.minecraft.command.ICommandSender s) {
            return getCommandSenderAsPlayer(s);
        }

        private static void say(net.minecraft.command.ICommandSender s, String text) {
            s.addChatMessage(new net.minecraft.util.ChatComponentText(text));
        }
    }
}
