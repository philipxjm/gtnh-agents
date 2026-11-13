package com.philipxjm.agents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;

/**
 * Orders one after another, as one task: a planner's few lines of a plan (go there, gather that, come back, put it in
 * the chest), run without the planner between, and over again if asked. It ends at the first order that fails (unless
 * that order says "anyway"), and answers with what each answered.
 */
final class Sequence extends Task {

    /** An order made ready to run: a Task, or the answer of an order that was over at once. */
    interface Maker {

        Object make(String order, JsonObject args) throws Exception;
    }

    private static final int KEPT = 40;

    private final List<JsonObject> steps;
    private final int repeat;
    private final Maker maker;
    private final List<Object> answers = new ArrayList<>();
    private int at, round, ran, failed;
    private Task cur;

    Sequence(List<JsonObject> steps, int repeat, Maker maker) {
        super("queue");
        this.steps = steps;
        this.repeat = repeat;
        this.maker = maker;
    }

    private String order() {
        return steps.get(Math.min(at, steps.size() - 1)).get("order")
            .getAsString();
    }

    @Override
    String doing() {
        String d = cur == null ? null : cur.doing();
        return (at + 1) + " of " + steps.size() + (repeat > 1 ? " (round " + (round + 1) + " of " + repeat + ")" : "") + ": " + order() + (d == null || d.isEmpty() ? "" : ": " + d);
    }

    @Override
    Map<String, Object> tick(Agent a) {
        // (Orders that are over at once: no more than a few in a tick.)
        for (int instant = 0; instant < 6; instant++) {
            if (cur == null) {
                if (at >= steps.size()) {
                    at = 0;
                    if (++round >= repeat) return over(true, null);
                }
                Object made;
                try {
                    made = maker.make(order(), steps.get(at));
                } catch (IllegalArgumentException | IllegalStateException e) {
                    made = Agent.no(e.getMessage());
                } catch (Exception e) {
                    AgentLog.error(a.name + " queue: " + order(), e);
                    made = Agent.no(String.valueOf(e));
                }
                if (made instanceof Task) cur = (Task) made;
                else {
                    Map<String, Object> out = step(made);
                    if (out != null) return out;
                    continue;
                }
            }
            Map<String, Object> r;
            try {
                r = cur.tick(a);
                cur.age++;
            } catch (IllegalArgumentException | IllegalStateException e) {
                r = Agent.no(e.getMessage());
            }
            if (r == null) return null;
            cur.stop(a);
            cur = null;
            Map<String, Object> out = step(r);
            if (out != null) return out;
        }
        return null;
    }

    /** An order's answer written down; the whole answer, if that ends it. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> step(Object answer) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("order", order());
        if (repeat > 1) m.put("round", round + 1);
        boolean ok = true;
        if (answer instanceof Map) {
            ok = !Boolean.FALSE.equals(((Map<String, Object>) answer).get("ok"));
            m.putAll((Map<String, Object>) answer);
        } else if (answer != null) m.put("answer", answer);
        answers.add(m);
        if (answers.size() > KEPT) answers.remove(0);
        ran++;
        JsonObject s = steps.get(at);
        boolean anyway = s.has("anyway") && s.get("anyway").getAsBoolean();
        at++;
        if (ok) return null;
        failed++;
        return anyway ? null : over(false, "ended at order " + at + " of " + steps.size() + " (" + m.get("order") + ")" + (repeat > 1 ? " in round " + (round + 1) : "") + ": " + m.get("error"));
    }

    private Map<String, Object> over(boolean ok, String why) {
        Map<String, Object> m = ok ? Agent.yes() : Agent.no(why);
        m.put("ran", ran);
        if (failed > 0) m.put("failed", failed);
        if (repeat > 1) m.put("rounds", Math.min(round + (ok ? 0 : 1), repeat));
        m.put("answers", answers);
        return m;
    }

    @Override
    void stop(Agent a) {
        if (cur != null) cur.stop(a);
        cur = null;
    }
}
