package com.philipxjm.agents.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.MathHelper;

import org.lwjgl.input.Mouse;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.philipxjm.agents.Wire;

/** The agents' board: the swarm's jobs on one page, the places they pinned on the other. */
public final class BoardScreen extends GuiScreen {

    private static final int ROW = 24, JOBS = 0, PINS = 1, REMOVE = 2;
    private static final String[] ORDER = { "blocked", "taken", "open", "done", "dropped" };
    private static final int[] COLORS = { 0xFF5555, 0xFFCC33, 0x66AAFF, 0x55DD55, 0x888888 };

    /** The page last looked at, kept from one opening to the next. */
    private static int page = JOBS;

    private int left, right, top, bottom, detail, scroll;
    private String chosen;
    private GuiButton remove;

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        int w = Math.min(width - 20, 420);
        left = (width - w) / 2;
        right = left + w;
        top = 44;
        detail = height - 92;
        bottom = detail - 6;
        buttonList.clear();
        buttonList.add(new GuiButton(JOBS, left, 20, 100, 20, "Jobs"));
        buttonList.add(new GuiButton(PINS, left + 104, 20, 100, 20, "Pins"));
        buttonList.add(remove = new GuiButton(REMOVE, right - 84, height - 28, 80, 20, "Remove pin"));
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == REMOVE) {
            JsonObject o = new JsonObject();
            o.addProperty("unpin", chosen);
            if (chosen != null) Wire.toServer(o);
            return;
        }
        page = b.id;
        chosen = null;
        scroll = 0;
    }

    /** What the page lists: jobs by how they stand, the latest first of each; pins the nearest first. */
    private List<JsonObject> rows() {
        List<JsonObject> all = page == JOBS ? PlayerGame.jobs : PlayerGame.pins;
        if (all == null) return Collections.emptyList();
        List<JsonObject> out = new ArrayList<>(all);
        if (page == JOBS) out.sort((a, b) -> {
            int d = standing(a) - standing(b);
            return d != 0 ? d : Long.compare(
                b.get("updated")
                    .getAsLong(),
                a.get("updated")
                    .getAsLong());
        });
        else out.sort((a, b) -> Double.compare(away(a), away(b)));
        return out;
    }

    private static int standing(JsonObject job) {
        String s = text(job, "status");
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].equals(s)) return i;
        return ORDER.length - 1;
    }

    /** Blocks to a pin over the ground; past all others in another dimension. */
    private double away(JsonObject pin) {
        if (pin.get("dimension")
            .getAsInt() != mc.thePlayer.dimension) return Double.MAX_VALUE;
        JsonArray at = pin.getAsJsonArray("at");
        double dx = at.get(0)
            .getAsInt() + 0.5D - mc.thePlayer.posX, dz = at.get(2)
                .getAsInt() + 0.5D - mc.thePlayer.posZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private String whither(JsonObject pin) {
        double d = away(pin);
        if (d == Double.MAX_VALUE) return "in dimension " + text(pin, "dimension");
        JsonArray at = pin.getAsJsonArray("at");
        double angle = Math.toDegrees(
            Math.atan2(
                at.get(0)
                    .getAsInt() + 0.5D - mc.thePlayer.posX,
                mc.thePlayer.posZ - at.get(2)
                    .getAsInt() - 0.5D));
        String[] to = { "north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest" };
        return Math.round(d) + " blocks " + to[MathHelper.floor_double(angle / 45D + 0.5D) & 7];
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partial) {
        drawDefaultBackground();
        List<JsonObject> rows = rows();
        int fit = Math.max(1, (bottom - top) / ROW);
        scroll = Math.max(0, Math.min(scroll, rows.size() - fit));
        JsonObject picked = null;
        for (JsonObject o : rows) if (text(o, "id").equals(chosen)) picked = o;
        remove.visible = page == PINS && picked != null;
        ((GuiButton) buttonList.get(0)).displayString = "Jobs (" + (PlayerGame.jobs == null ? 0 : PlayerGame.jobs.size()) + ")";
        ((GuiButton) buttonList.get(1)).displayString = "Pins (" + (PlayerGame.pins == null ? 0 : PlayerGame.pins.size()) + ")";
        ((GuiButton) buttonList.get(0)).enabled = page != JOBS;
        ((GuiButton) buttonList.get(1)).enabled = page != PINS;

        drawCenteredString(fontRendererObj, "GTNH Agents", width / 2, 7, 0xFFFFFF);
        drawRect(left, top - 2, right, bottom, 0xA0000000);
        drawRect(left, detail, right, height - 6, 0xA0000000);
        if (rows.isEmpty()) drawCenteredString(
            fontRendererObj,
            PlayerGame.pins == null ? "This server has not sent a board (is GTNH Agents on it?)" : page == JOBS ? "No jobs on the board yet" : "Nothing pinned yet",
            width / 2,
            (top + bottom) / 2 - 4,
            0xAAAAAA);
        for (int i = 0; i < fit && i + scroll < rows.size(); i++) row(rows.get(i + scroll), top + i * ROW);
        if (rows.size() > fit) {
            int h = bottom - top, bar = Math.max(8, h * fit / rows.size());
            int y = top + (h - bar) * scroll / (rows.size() - fit);
            drawRect(right - 3, y, right, y + bar, 0xFF888888);
        }
        if (picked != null) details(picked);
        else if (!rows.isEmpty()) fontRendererObj.drawString("Click a line to read all of it.", left + 6, detail + 6, 0x888888);
        super.drawScreen(mouseX, mouseY, partial);
    }

    private void row(JsonObject o, int y) {
        if (text(o, "id").equals(chosen)) drawRect(left, y - 1, right - 4, y + ROW - 2, 0x60FFFFFF);
        int wide = right - left - 14;
        if (page == JOBS) {
            String s = text(o, "status");
            fontRendererObj.drawString(s, left + 6, y + 2, COLORS[standing(o)]);
            fontRendererObj.drawString(cut(text(o, "goal"), wide - 48), left + 54, y + 2, 0xFFFFFF);
            String who = o.has("who") ? text(o, "who") : "nobody yet";
            fontRendererObj.drawString(cut(who + (o.has("note") ? ": " + text(o, "note") : ""), wide - 48), left + 54, y + 12, 0xAAAAAA);
        } else {
            drawRect(left + 6, y + 3, left + 13, y + 10, 0xFF000000 | o.get("color")
                .getAsInt());
            fontRendererObj.drawString(cut(text(o, "label"), wide - 12), left + 18, y + 2, 0xFFFFFF);
            fontRendererObj.drawString(cut(whither(o) + ", by " + text(o, "by"), wide - 12), left + 18, y + 12, 0xAAAAAA);
        }
    }

    private void details(JsonObject o) {
        List<String> lines = new ArrayList<>();
        if (page == JOBS) {
            lines.add(text(o, "id") + ": " + text(o, "goal"));
            if (o.has("done")) lines.add("Done when: " + text(o, "done"));
            if (o.has("items")) lines.add("Items kept for it: " + text(o, "items"));
            if (o.has("at")) lines.add("At " + place(o.getAsJsonArray("at"), 0) + dimension(o));
            if (o.has("area")) lines.add("Area kept for it: " + place(o.getAsJsonArray("area"), 0) + " to " + place(o.getAsJsonArray("area"), 3) + dimension(o));
            if (o.has("note")) lines.add("Note: " + text(o, "note"));
        } else {
            lines.add(text(o, "label") + " at " + place(o.getAsJsonArray("at"), 0) + dimension(o));
            if (o.has("note")) lines.add(text(o, "note"));
        }
        int y = detail + 5;
        for (String line : lines) for (Object part : fontRendererObj.listFormattedStringToWidth(line, right - left - 12)) {
            // (Clear of the button on the page of pins.)
            if (y > height - (page == PINS ? 38 : 16)) return;
            fontRendererObj.drawString((String) part, left + 6, y, 0xDDDDDD);
            y += 10;
        }
    }

    private static String place(JsonArray a, int from) {
        return a.get(from)
            .getAsInt() + " "
            + a.get(from + 1)
                .getAsInt()
            + " "
            + a.get(from + 2)
                .getAsInt();
    }

    private static String dimension(JsonObject o) {
        return o.has("dimension") && o.get("dimension")
            .getAsInt() != 0 ? " in dimension " + text(o, "dimension") : "";
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key)
            .getAsString() : "";
    }

    private String cut(String s, int wide) {
        return fontRendererObj.getStringWidth(s) <= wide ? s : fontRendererObj.trimStringToWidth(s, wide - 6) + "...";
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        super.mouseClicked(x, y, button);
        if (button != 0 || x < left || x >= right || y < top || y >= bottom) return;
        List<JsonObject> rows = rows();
        int i = (y - top) / ROW + scroll;
        if ((y - top) / ROW < Math.max(1, (bottom - top) / ROW) && i < rows.size()) chosen = text(rows.get(i), "id");
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int turn = Mouse.getEventDWheel();
        if (turn != 0) scroll -= Integer.signum(turn) * 2;
    }

    @Override
    protected void keyTyped(char c, int key) {
        // (The key that opened it closes it.)
        if (key == PlayerGame.KEY.getKeyCode()) mc.displayGuiScreen(null);
        else super.keyTyped(c, key);
    }
}
