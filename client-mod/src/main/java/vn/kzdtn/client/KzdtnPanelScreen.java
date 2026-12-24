package vn.kzdtn.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class KzdtnPanelScreen extends Screen {
    private static final int BG = 0xF20B0D14;
    private static final int SIDEBAR = 0xFF111521;
    private static final int CARD = 0xFF1B2231;
    private static final int ACCENT = 0xFF9B6CFF;
    private static final String[][] CATEGORIES = {
        {"HOME", "Home"}, {"BOTS", "Bots"}, {"BOT_TEAMS", "Team Bots"},
        {"DIMENSIONS", "Dimensions"}, {"HORNS", "Horns"}, {"STRUCTURES", "Structures"},
        {"ORBITALS", "Orbitals"}, {"COMBAT", "Combat"}, {"ITEMS", "Items"},
        {"WORLD", "World"}, {"PLAYERS", "Players"}, {"STAFF", "Staff"}, {"PLUGINS", "SMP Modes"}
    };

    private static volatile JsonObject latestState;
    private static KzdtnPanelScreen activeScreen;
    private String selectedCategory = "HOME";
    private String filter = "All";
    private String search = "";
    private int page;
    private EditBox searchBox;
    private List<JsonObject> visibleFeatures = List.of();

    public KzdtnPanelScreen() {
        super(Component.literal("KzdtnBOTpl Control Center"));
        activeScreen = this;
    }

    public static void acceptServerState(String json) {
        if ("open".equalsIgnoreCase(json)) {
            if (net.minecraft.client.Minecraft.getInstance().player != null) {
                net.minecraft.client.Minecraft.getInstance().setScreen(new KzdtnPanelScreen());
            }
            return;
        }
        try {
            latestState = JsonParser.parseString(json).getAsJsonObject();
            if (activeScreen != null) activeScreen.applyLatestState();
        } catch (RuntimeException ignored) {
            // Malformed data is ignored; the screen keeps its last valid server snapshot.
        }
    }

    private void applyLatestState() {
        if (minecraft != null && minecraft.screen == this) rebuildWidgets();
    }

    private List<JsonObject> filteredFeatures() {
        List<JsonObject> result = new ArrayList<>();
        if (latestState == null || !latestState.has("features")) return result;
        JsonArray features = latestState.getAsJsonArray("features");
        String needle = search.toLowerCase(Locale.ROOT).trim();
        for (int i = 0; i < features.size(); i++) {
            JsonObject feature = features.get(i).getAsJsonObject();
            String category = feature.get("category").getAsString();
            if (!"HOME".equals(selectedCategory) && !selectedCategory.equals(category)) continue;
            boolean enabled = feature.get("enabled").getAsBoolean();
            boolean starred = feature.get("starred").getAsBoolean();
            if ("On".equals(filter) && !enabled) continue;
            if ("Off".equals(filter) && enabled) continue;
            if ("Starred".equals(filter) && !starred) continue;
            String searchable = feature.get("title").getAsString() + " "
                + feature.get("description").getAsString() + " " + category;
            if (!needle.isEmpty() && !searchable.toLowerCase(Locale.ROOT).contains(needle)) continue;
            result.add(feature);
        }
        return result;
    }

    @Override
    protected void init() {
        clearWidgets();
        int sidebarWidth = Math.max(142, Math.min(176, width / 5));
        int top = 68;
        for (String[] category : CATEGORIES) {
            String id = category[0];
            String label = category[1];
            addRenderableWidget(Button.builder(Component.literal(
                (selectedCategory.equals(id) ? "◆ " : "   ") + label
            ), button -> {
                selectedCategory = id;
                page = 0;
                rebuildWidgets();
            }).bounds(12, top, sidebarWidth - 24, 22).build());
            top += 25;
        }

        int contentX = sidebarWidth + 24;
        int filterWidth = 48;
        int filtersWidth = filterWidth * 4 + 6 * 3;
        int searchWidth = Math.max(100, width - contentX - filtersWidth - 54);
        searchBox = addRenderableWidget(new EditBox(font, contentX, 24, searchWidth, 24,
            Component.literal("Search features...")));
        searchBox.setValue(search);
        searchBox.setResponder(value -> search = value);

        String[] filters = {"All", "On", "Off", "Starred"};
        int fx = contentX + searchWidth + 6;
        for (String value : filters) {
            String next = value;
            addRenderableWidget(Button.builder(Component.literal(next), button -> {
                filter = next;
                page = 0;
                rebuildWidgets();
            }).bounds(fx, 24, filterWidth, 24).build());
            fx += filterWidth + 2;
        }
        addRenderableWidget(Button.builder(Component.literal("×"), button -> onClose())
            .bounds(width - 30, 4, 24, 18).build());

        visibleFeatures = filteredFeatures();
        int pageSize = 6;
        int pages = Math.max(1, (visibleFeatures.size() + pageSize - 1) / pageSize);
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * pageSize;
        int end = Math.min(visibleFeatures.size(), start + pageSize);
        int contentWidth = width - contentX - 22;
        int gap = 12;
        int columns = contentWidth >= 720 ? 2 : 1;
        int cardWidth = (contentWidth - gap * (columns - 1)) / columns;
        int cardHeight = 112;
        boolean controlPage = selectedCategory.equals("BOTS") || selectedCategory.equals("BOT_TEAMS") || selectedCategory.equals("HORNS") || selectedCategory.equals("ORBITALS");
        int cardTop = selectedCategory.equals("HORNS") ? 188 : selectedCategory.equals("ORBITALS") ? 190 : (controlPage ? 174 : 104);
        if (selectedCategory.equals("BOTS")) {
            addRenderableWidget(Button.builder(Component.literal("＋ Spawn 1 bot"), button -> KzdtnClient.send("botspawn"))
                .bounds(contentX, 104, 130, 22).build());
        } else if (selectedCategory.equals("BOT_TEAMS")) {
            String[] keys = {"shape", "radius", "spacing", "horn"};
            JsonObject settings = latestState == null ? new JsonObject() : latestState.getAsJsonObject("formationSettings");
            int buttonWidth = Math.max(72, (contentWidth - 12 * 4) / 5);
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                String value = settings != null && settings.has(key) ? settings.get(key).getAsString() : "—";
                addRenderableWidget(Button.builder(Component.literal(key + ": " + value),
                    button -> KzdtnClient.send("formation|" + key))
                    .bounds(contentX + i * (buttonWidth + 12), 104, buttonWidth, 22).build());
            }
            addRenderableWidget(Button.builder(Component.literal("Gather team"),
                button -> KzdtnClient.send("gather"))
                .bounds(contentX + 4 * (buttonWidth + 12), 104, buttonWidth, 22).build());
        } else if (selectedCategory.equals("ORBITALS")) {
            JsonObject settings = latestState == null ? new JsonObject() : latestState.getAsJsonObject("orbitalSettings");
            String[][] controls = {
                {"tnt", "TNT", "tntCount"}, {"rings", "Rings", "ringCount"},
                {"speed", "TNT/tick", "spawnPerTick"}, {"nuke", "Nuke", "nukePattern"},
                {"stab", "Stab", "stabPattern"}
            };
            int buttonWidth = Math.max(86, (contentWidth - 12 * 2) / 3);
            for (int i = 0; i < controls.length; i++) {
                String[] control = controls[i];
                String value = settings != null && settings.has(control[2]) ? settings.get(control[2]).getAsString() : "—";
                int col = i % 3, row = i / 3;
                addRenderableWidget(Button.builder(Component.literal(control[1] + ": " + value),
                    button -> KzdtnClient.send("orbitalsetting|" + control[0]))
                    .bounds(contentX + col * (buttonWidth + 12), 104 + row * 26, buttonWidth, 22).build());
            }
            String[] weapons = {"nuke", "stab", "wither", "dog"};
            int weaponWidth = Math.max(82, (contentWidth - 12 * 3) / 4);
            for (int i = 0; i < weapons.length; i++) {
                String weapon = weapons[i];
                addRenderableWidget(Button.builder(Component.literal("Get " + weapon),
                    button -> KzdtnClient.send("orbitalgive|" + weapon))
                    .bounds(contentX + i * (weaponWidth + 12), 158, weaponWidth, 22).build());
            }
        } else if (selectedCategory.equals("HORNS")) {
            String[] keys = {"army-per-wave","waves","max-army","wave-delay-ticks","ghast-rider-percent",
                "portal-height","spawn-spread","mini-portals","portal-particles","portal-sounds"};
            JsonObject settings = latestState == null ? new JsonObject() : latestState.getAsJsonObject("hornSettings");
            int buttonWidth = Math.max(76, (contentWidth - 12 * 4) / 5);
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                String value = settings != null && settings.has(key) ? settings.get(key).getAsString() : "—";
                int col = i % 5, row = i / 5;
                addRenderableWidget(Button.builder(Component.literal(key + ": " + value),
                    button -> KzdtnClient.send("hornsetting|" + key))
                    .bounds(contentX + col * (buttonWidth + 12), 104 + row * 26, buttonWidth, 22).build());
            }
            int buttonWidth2 = Math.max(76, (contentWidth - 12 * 2) / 3);
            for (int type = 1; type <= 3; type++) {
                final int selectedType = type;
                addRenderableWidget(Button.builder(Component.literal("Summon Horn " + type),
                    button -> KzdtnClient.send("summon|" + selectedType))
                    .bounds(contentX + (type - 1) * (buttonWidth2 + 12), 158, buttonWidth2, 22).build());
            }
        }

        for (int i = start; i < end; i++) {
            JsonObject feature = visibleFeatures.get(i);
            String id = feature.get("id").getAsString();
            int local = i - start;
            int left = contentX + (local % columns) * (cardWidth + gap);
            int y = cardTop + (local / columns) * (cardHeight + 12);
            int actionWidth = Math.max(66, Math.min(104, (cardWidth - 30) / 3));
            int actionY = y + 80;
            addRenderableWidget(Button.builder(Component.literal(
                feature.get("enabled").getAsBoolean() ? "● ON" : "○ OFF"
            ), button -> KzdtnClient.send("toggle|" + id))
                .bounds(left + 12, actionY, actionWidth, 22).build());

            JsonArray values = feature.getAsJsonArray("values");
            if (values != null && !values.isEmpty()) {
                String unit = feature.get("unit").getAsString();
                String valueLabel = "⚙ " + feature.get("value").getAsInt() + (unit.isEmpty() ? "" : " " + unit);
                addRenderableWidget(Button.builder(Component.literal(valueLabel),
                    button -> KzdtnClient.send("value|" + id))
                    .bounds(left + 18 + actionWidth, actionY, actionWidth, 22).build());
            }
            addRenderableWidget(Button.builder(Component.literal(
                feature.get("starred").getAsBoolean() ? "★ Saved" : "☆ Star"
            ), button -> KzdtnClient.send("favorite|" + id))
                .bounds(left + 24 + actionWidth * 2, actionY, actionWidth, 22).build());
        }

        addRenderableWidget(Button.builder(Component.literal("◀"), button -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(width - 112, height - 34, 42, 22).build());
        addRenderableWidget(Button.builder(Component.literal("▶"), button -> {
            page = Math.min(pages - 1, page + 1);
            rebuildWidgets();
        }).bounds(width - 64, height - 34, 42, 22).build());
        addRenderableWidget(Button.builder(Component.literal("Apply search"), button -> {
            page = 0;
            rebuildWidgets();
        }).bounds(contentX, 54, 100, 22).build());
        addRenderableWidget(Button.builder(Component.literal("↻ Sync"), button -> KzdtnClient.send("sync"))
            .bounds(contentX + 108, 54, 72, 22).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, BG);
        int sidebarWidth = Math.max(142, Math.min(176, width / 5));
        graphics.fill(0, 0, sidebarWidth, height, SIDEBAR);
        graphics.fill(sidebarWidth, 0, sidebarWidth + 2, height, ACCENT);
        graphics.drawString(font, "KZDTN", 16, 18, 0xFFFFFFFF, true);
        graphics.drawString(font, "CONTROL CENTER", 16, 34, 0xFFAAA6B8, false);

        int contentX = sidebarWidth + 24;
        String categoryName = "Home";
        for (String[] category : CATEGORIES) if (category[0].equals(selectedCategory)) categoryName = category[1];
        graphics.drawString(font, categoryName.toUpperCase(Locale.ROOT), contentX, 76, 0xFFFFFFFF, true);

        if (latestState == null) {
            graphics.drawString(font, "Waiting for KzdtnBOTpl Paper server...", contentX, 132, 0xFFFFC56B, false);
            graphics.drawString(font, "Install the Paper plugin and join with this Fabric mod.", contentX, 150, 0xFFAAA6B8, false);
        } else {
            double tps = latestState.has("tps") ? latestState.get("tps").getAsDouble() : 0.0;
            int online = latestState.has("onlinePlayers") ? latestState.get("onlinePlayers").getAsInt() : 0;
            int enabled = latestState.has("enabledCount") ? latestState.get("enabledCount").getAsInt() : 0;
            int bots = latestState.has("botCount") ? latestState.get("botCount").getAsInt() : 0;
            graphics.drawString(font, String.format(Locale.ROOT, "TPS %.1f     ONLINE %d     MODULES %d     BOTS %d/200",
                tps, online, enabled, bots), contentX, 90, 0xFFBBA2FF, false);

            int contentWidth = width - contentX - 22;
            int gap = 12;
            int columns = contentWidth >= 720 ? 2 : 1;
            int cardWidth = (contentWidth - gap * (columns - 1)) / columns;
            int cardHeight = 112;
            int cardTop = selectedCategory.equals("HORNS") ? 188 : selectedCategory.equals("ORBITALS") ? 190 : ((selectedCategory.equals("BOTS") || selectedCategory.equals("BOT_TEAMS")) ? 174 : 104);
            int pageSize = 6;
            int start = page * pageSize;
            int end = Math.min(visibleFeatures.size(), start + pageSize);
            for (int i = start; i < end; i++) {
                JsonObject feature = visibleFeatures.get(i);
                int local = i - start;
                int left = contentX + (local % columns) * (cardWidth + gap);
                int y = cardTop + (local / columns) * (cardHeight + 12);
                graphics.fill(left, y, left + cardWidth, y + cardHeight, CARD);
                graphics.fill(left, y, left + 3, y + cardHeight,
                    feature.get("enabled").getAsBoolean() ? 0xFF58D68D : ACCENT);
                graphics.drawString(font, feature.get("title").getAsString(), left + 12, y + 12, 0xFFFFFFFF, true);
                String description = feature.get("description").getAsString();
                if (description.length() > 58) description = description.substring(0, 55) + "...";
                graphics.drawString(font, description, left + 12, y + 32, 0xFFB8B9C5, false);
                graphics.drawString(font, feature.get("category").getAsString(), left + 12, y + 54, 0xFF8F91A1, false);
            }
            graphics.drawString(font, "PAGE " + (page + 1) + " / " +
                Math.max(1, (visibleFeatures.size() + pageSize - 1) / pageSize),
                contentX, height - 26, 0xFF888B9A, false);
            if (visibleFeatures.isEmpty()) {
                graphics.drawString(font, "No features match this filter.", contentX, 132, 0xFFAAA6B8, false);
            }
        }
        super.render(graphics, mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        if (activeScreen == this) activeScreen = null;
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
