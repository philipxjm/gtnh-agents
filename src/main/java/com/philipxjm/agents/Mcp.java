package com.philipxjm.agents;

import java.io.IOException;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;

/**
 * The control API as a Model Context Protocol server, so a planner (Claude Code) takes the agents' orders as its tools:
 * JSON-RPC 2.0 over HTTP POST at /mcp, each answer plain JSON in the response (no stream is offered, no session kept).
 * The tools are the orders of {@link Control}, described in {@link Tools}.
 */
final class Mcp {

    private Mcp() {}

    /** Protocol versions spoken, newest first. (What is used of them is the same in each.) */
    private static final String[] VERSIONS = { "2025-06-18", "2025-03-26", "2024-11-05" };
    private static final int PARSE = -32700, INVALID = -32600, NO_METHOD = -32601, BAD_PARAMS = -32602;

    static void serve(HttpExchange ex, Control control) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) {
            // (A GET asks for a stream of the server's own messages: there are none.)
            ex.getResponseHeaders()
                .set("Allow", "POST");
            Control.send(ex, 405, null);
            return;
        }
        JsonElement in;
        try {
            in = new JsonParser().parse(Control.body(ex));
        } catch (RuntimeException e) {
            Control.send(ex, 400, error(null, PARSE, "not JSON: " + e.getMessage()).toString());
            return;
        }
        if (in.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement one : in.getAsJsonArray()) {
                JsonObject r = one.isJsonObject() ? message(one.getAsJsonObject(), control) : error(null, INVALID, "not a message");
                if (r != null) out.add(r);
            }
            Control.send(ex, out.size() == 0 ? 202 : 200, out.size() == 0 ? null : out.toString());
        } else if (in.isJsonObject()) {
            JsonObject r = message(in.getAsJsonObject(), control);
            Control.send(ex, r == null ? 202 : 200, r == null ? null : r.toString());
        } else Control.send(ex, 400, error(null, INVALID, "not a message").toString());
    }

    /** One message answered; null for what wants no answer (a notification, an answer to something of ours). */
    private static JsonObject message(JsonObject m, Control control) {
        JsonElement id = m.get("id");
        if (!m.has("method") || id == null || id.isJsonNull()) return null;
        String method = m.get("method")
            .getAsString();
        JsonObject params = m.has("params") && m.get("params")
            .isJsonObject() ? m.getAsJsonObject("params") : new JsonObject();
        JsonObject result = new JsonObject();
        switch (method) {
            case "initialize": {
                String asked = params.has("protocolVersion") ? params.get("protocolVersion")
                    .getAsString() : "";
                String version = VERSIONS[0];
                for (String v : VERSIONS) if (v.equals(asked)) version = v;
                result.addProperty("protocolVersion", version);
                JsonObject caps = new JsonObject(), tools = new JsonObject(), info = new JsonObject();
                tools.addProperty("listChanged", false);
                caps.add("tools", tools);
                result.add("capabilities", caps);
                info.addProperty("name", "gtnh-agents");
                info.addProperty("title", "GTNH Agents");
                info.addProperty("version", Tags.VERSION);
                result.add("serverInfo", info);
                result.addProperty("instructions", Tools.INSTRUCTIONS);
                break;
            }
            case "ping":
                break;
            case "tools/list": {
                JsonArray list = new JsonArray();
                for (Tools.Tool t : Tools.ALL.values()) if (control.has(t.name)) list.add(t.json());
                result.add("tools", list);
                break;
            }
            case "tools/call": {
                String name = params.has("name") ? params.get("name")
                    .getAsString() : "";
                if (!Tools.ALL.containsKey(name) || !control.has(name)) return error(id, BAD_PARAMS, "no such tool: " + name);
                JsonObject args = params.has("arguments") && params.get("arguments")
                    .isJsonObject() ? params.getAsJsonObject("arguments") : new JsonObject();
                // No planner hangs on a long walk: after this long an order answers that it is still running.
                if (!args.has("wait")) args.addProperty("wait", 45);
                Object out;
                boolean bad;
                try {
                    out = control.call(name, args);
                    bad = out instanceof Map && Boolean.FALSE.equals(((Map<?, ?>) out).get("ok"));
                } catch (IllegalArgumentException | IllegalStateException e) {
                    out = Agent.no(e.getMessage());
                    bad = true;
                } catch (Throwable e) {
                    AgentLog.error("mcp " + name, e);
                    out = Agent.no(String.valueOf(e));
                    bad = true;
                }
                JsonArray content = new JsonArray();
                JsonObject text = new JsonObject();
                text.addProperty("type", "text");
                text.addProperty("text", Control.json(out));
                content.add(text);
                result.add("content", content);
                result.addProperty("isError", bad);
                break;
            }
            default:
                return error(id, NO_METHOD, "no such method: " + method);
        }
        JsonObject r = new JsonObject();
        r.addProperty("jsonrpc", "2.0");
        r.add("id", id);
        r.add("result", result);
        return r;
    }

    private static JsonObject error(JsonElement id, int code, String words) {
        JsonObject r = new JsonObject(), e = new JsonObject();
        r.addProperty("jsonrpc", "2.0");
        r.add("id", id == null ? com.google.gson.JsonNull.INSTANCE : id);
        e.addProperty("code", code);
        e.addProperty("message", words);
        r.add("error", e);
        return r;
    }
}
