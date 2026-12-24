package com.philipxjm.agents.client;

import java.awt.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.gui.GuiScreen;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import journeymap.client.model.Waypoint;
import journeymap.client.waypoint.WaypointStore;

/**
 * The agents' pins as JourneyMap waypoints: on the minimap, the full map and as a beam in the world. They are put in
 * JourneyMap's memory and never in its files ({@code add}, not {@code save}), so none outlives the visit.
 */
final class MapPins {

    private static final class Shown {

        String as;
        Waypoint point;
    }

    private final Map<String, Shown> shown = new HashMap<>();
    /** Pins the player took off in JourneyMap's own waypoint list: not put back this visit. */
    private final Set<String> hidden = new HashSet<>();
    private boolean listOpen;

    /** Called every tick: whether JourneyMap's own waypoint screens are open. */
    void watch(GuiScreen screen) {
        if (screen != null && screen.getClass()
            .getName()
            .startsWith("journeymap.client.ui.waypoint.")) listOpen = true;
    }

    void show(List<JsonObject> pins) {
        WaypointStore store = WaypointStore.instance();
        Set<String> here = new HashSet<>();
        for (JsonObject p : pins) here.add(
            p.get("id")
                .getAsString());
        for (Iterator<Map.Entry<String, Shown>> it = shown.entrySet()
            .iterator(); it.hasNext();) {
            Map.Entry<String, Shown> e = it.next();
            if (here.contains(e.getKey())) continue;
            takeOff(store, e.getValue().point);
            it.remove();
        }
        for (JsonObject p : pins) {
            String id = p.get("id")
                .getAsString(), as = p.toString();
            Shown s = shown.get(id);
            if (s != null && !s.as.equals(as)) {
                // (Told anew by the agent: shown again, even if it was taken off.)
                takeOff(store, s.point);
                hidden.remove(id);
                s = null;
            }
            if (hidden.contains(id)) continue;
            if (s != null) {
                if (on(store, s.point)) continue;
                // Gone from JourneyMap: by the player's hand if its list was open, else it has read its files again
                // (it does as a world is entered), and the pin is put back.
                if (listOpen) {
                    hidden.add(id);
                    continue;
                }
            } else {
                s = new Shown();
                s.as = as;
                s.point = point(p);
                shown.put(id, s);
            }
            store.add(s.point);
        }
        listOpen = false;
    }

    void clear() {
        WaypointStore store = WaypointStore.instance();
        for (Shown s : shown.values()) takeOff(store, s.point);
        shown.clear();
        hidden.clear();
        listOpen = false;
    }

    private static Waypoint point(JsonObject p) {
        JsonArray at = p.getAsJsonArray("at");
        int x = at.get(0)
            .getAsInt(), y = at.get(1)
                .getAsInt(), z = at.get(2)
                    .getAsInt(), dim = p.get("dimension")
                        .getAsInt();
        Waypoint w = new Waypoint(
            p.get("label")
                .getAsString() + " (" + p.get("by")
                    .getAsString() + ")",
            x,
            y,
            z,
            new Color(
                p.get("color")
                    .getAsInt()),
            Waypoint.Type.Normal,
            dim);
        // (JourneyMap keeps Nether places times eight; this does that sum, given the dimension.)
        w.setLocation(x, y, z, dim);
        return w;
    }

    private static boolean on(WaypointStore store, Waypoint w) {
        for (Waypoint o : store.getAll()) if (o.getId()
            .equals(w.getId())) return true;
        return false;
    }

    /** Taken off if it is still the one put there (one the player has edited and saved is theirs). */
    private static void takeOff(WaypointStore store, Waypoint w) {
        for (Waypoint o : store.getAll()) if (o == w) {
            store.remove(w);
            return;
        }
    }
}
