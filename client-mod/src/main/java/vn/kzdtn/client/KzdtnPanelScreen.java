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
    private static final int BG = 0xF2090B10;
    private static final int HEADER = 0xFF10131A;
    private static final int CARD = 0xFF191D26;
    private static final int CARD_ALT = 0xFF202530;
    private static final int ACCENT = 0xFFFFD43B;
    private static final int TEXT = 0xFFF4F5F7;
    private static final int MUTED = 0xFF9BA3B2;
    private static final String[][] CATEGORIES = {
        {"HOME", "Home"}, {"ORBITALS", "Orbitals"}, {"BOTS", "Bots"},
        {"BOT_TEAMS", "Team Bots"}, {"DIMENSIONS", "Dimensions"}, {"HORNS", "Horns"},
        {"STRUCTURES", "Structures"}, {"COMBAT", "Combat"}, {"ITEMS", "Items"},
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
    private List<JsonObject> visibleStructures = List.of();
    private int structuresTop;
    private int navBottom;
    private int contentX = 16;
    private int contentWidth;
    private int panelX, panelY, panelWidth, panelHeight, sidebarWidth;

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
            // Ignore malformed packets and retain the last valid snapshot.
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

    private void addAction(String label, int x, int y, int w, int h, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), button -> action.run())
            .bounds(x, y, Math.max(34, w), h).build());
    }

    @Override
    protected void init() {
        clearWidgets();
        panelWidth = Math.min(900, width - 32);
        panelHeight = Math.min(620, height - 32);
        panelX = (width - panelWidth) / 2;
        panelY = (height - panelHeight) / 2;
        sidebarWidth = 142;
        contentX = panelX + sidebarWidth + 16;
        contentWidth = Math.max(180, panelWidth - sidebarWidth - 32);
        navBottom = panelY + 82;

        int closeWidth = 24;
        int filtersWidth = Math.min(204, Math.max(164, contentWidth / 3));
        int filterButtonWidth = Math.max(38, (filtersWidth - 12) / 4);
        int searchWidth = Math.max(72, contentWidth - filtersWidth - closeWidth - 10);
        searchBox = addRenderableWidget(new EditBox(font, contentX, panelY + 40, searchWidth, 22,
            Component.literal("Search modules...")));
        searchBox.setValue(search);
        searchBox.setResponder(value -> search = value);

        int fx = contentX + searchWidth + 6;
        String[] filters = {"All", "On", "Off", "Starred"};
        for (String value : filters) {
            String next = value;
            addAction(next, fx, panelY + 40, filterButtonWidth, 22, () -> {
                filter = next;
                page = 0;
                rebuildWidgets();
            });
            fx += filterButtonWidth + 3;
        }
        addAction("×", width - 28, 4, 22, 18, this::onClose);

        int tabY = panelY + 66;
        for (int i = 0; i < CATEGORIES.length; i++) {
            String id = CATEGORIES[i][0];
            String label = id.equals("HORNS") ? "Nether Horn" : CATEGORIES[i][1];
            int y = tabY + i * 25;
            if (y + 22 > panelY + panelHeight - 34) break;
            String caption = selectedCategory.equals(id) ? "◆ " + label : label;
            addAction(caption, panelX + 9, y, sidebarWidth - 18, 22, () -> {
                selectedCategory = id;
                page = 0;
                rebuildWidgets();
            });
        }

        visibleFeatures = filteredFeatures();
        int pageSize = 4;
        int pages = Math.max(1, (visibleFeatures.size() + pageSize - 1) / pageSize);
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * pageSize;
        int end = Math.min(visibleFeatures.size(), start + pageSize);

        int controlsY = navBottom + (selectedCategory.equals("HORNS") ? 68 : 47);
        int cardsTop = navBottom + 82;
        if (selectedCategory.equals("BOTS")) {
            String[] keys = {"count","level","gear","follow","bow","autoTarget",
                "targetPlayers","targetBots","targetMobs","retreat","team"};
            JsonObject settings = latestState == null || !latestState.has("botSettings")
                ? new JsonObject() : latestState.getAsJsonObject("botSettings");
            int buttonWidth = Math.max(54, (contentWidth - 3 * 6) / 4);
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                String value = settings.has(key) ? settings.get(key).getAsString() : "—";
                int col = i % 4, row = i / 4;
                addAction(key + ": " + value, contentX + col * (buttonWidth + 6),
                    controlsY + row * 25, buttonWidth, 22,
                    () -> KzdtnClient.send("botsetting|" + key));
            }
            addAction("＋ Spawn selected", contentX, controlsY + 78, 126, 22,
                () -> KzdtnClient.send("botspawn"));
            addAction("Clear my bots", contentX + 132, controlsY + 78, 126, 22,
                () -> KzdtnClient.send("botclear"));
            cardsTop = controlsY + 116;
        } else if (selectedCategory.equals("BOT_TEAMS")) {
            String[] keys = {"team", "shape", "radius", "spacing", "horn"};
            JsonObject formation = latestState == null || !latestState.has("formationSettings")
                ? new JsonObject() : latestState.getAsJsonObject("formationSettings");
            JsonObject botSettings = latestState == null || !latestState.has("botSettings")
                ? new JsonObject() : latestState.getAsJsonObject("botSettings");
            int buttonWidth = Math.max(58, (contentWidth - 4 * 6) / 5);
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                JsonObject source = key.equals("team") ? botSettings : formation;
                String value = source.has(key) ? source.get(key).getAsString() : "—";
                addAction(key + ": " + value, contentX + i * (buttonWidth + 6), controlsY,
                    buttonWidth, 22, () -> KzdtnClient.send(
                        key.equals("team") ? "botsetting|team" : "formation|" + key));
            }
            addAction("Gather team", contentX, controlsY + 27, 126, 22,
                () -> KzdtnClient.send("gather"));
            cardsTop = controlsY + 65;
        } else if (selectedCategory.equals("ORBITALS")) {
            JsonObject settings = latestState == null || !latestState.has("orbitalSettings")
                ? new JsonObject() : latestState.getAsJsonObject("orbitalSettings");
            String[][] controls = {
                {"tnt", "TNT", "tntCount"}, {"rings", "Rings", "ringCount"},
                {"speed", "TNT/tick", "spawnPerTick"}, {"nuke", "Nuke", "nukePattern"},
                {"stab", "Stab", "stabPattern"}
            };
            int buttonWidth = Math.max(60, (contentWidth - 12) / 3);
            for (int i = 0; i < controls.length; i++) {
                String[] control = controls[i];
                String value = settings.has(control[2]) ? settings.get(control[2]).getAsString() : "—";
                int col = i % 3, row = i / 3;
                addAction(control[1] + ": " + value, contentX + col * (buttonWidth + 6),
                    controlsY + row * 25, buttonWidth, 22,
                    () -> KzdtnClient.send("orbitalsetting|" + control[0]));
            }
            String[] weapons = {"nuke", "stab", "wither", "dog"};
            int weaponWidth = Math.max(54, (contentWidth - 18) / 4);
            for (int i = 0; i < weapons.length; i++) {
                String weapon = weapons[i];
                addAction("Get " + weapon, contentX + i * (weaponWidth + 6), controlsY + 53,
                    weaponWidth, 22, () -> KzdtnClient.send("orbitalgive|" + weapon));
            }
            cardsTop = controlsY + 88;
        } else if (selectedCategory.equals("STRUCTURES")) {
            visibleStructures = new ArrayList<>();
            if (latestState != null && latestState.has("structures")) {
                JsonArray structures = latestState.getAsJsonArray("structures");
                for (int i = 0; i < structures.size(); i++) {
                    visibleStructures.add(structures.get(i).getAsJsonObject());
                }
            }
            structuresTop = controlsY;
            int rowHeight = 40;
            for (int i = 0; i < visibleStructures.size(); i++) {
                JsonObject structure = visibleStructures.get(i);
                String id = structure.get("id").getAsString();
                int rowY = structuresTop + i * rowHeight;
                addAction("Set here", contentX + contentWidth - 126, rowY + 7, 58, 22,
                    () -> KzdtnClient.send("structure|set|" + id));
                addAction("Teleport", contentX + contentWidth - 64, rowY + 7, 58, 22,
                    () -> KzdtnClient.send("structure|tp|" + id));
            }
            cardsTop = controlsY + visibleStructures.size() * rowHeight + 10;
        } else if (selectedCategory.equals("HORNS")) {
            String[] keys = {"army-per-wave", "waves", "max-army", "wave-delay-ticks",
                "ghast-rider-percent", "portal-height", "spawn-spread", "mini-portals",
                "portal-particles", "portal-sounds"};
            JsonObject settings = latestState == null || !latestState.has("hornSettings")
                ? new JsonObject() : latestState.getAsJsonObject("hornSettings");
            int buttonWidth = Math.max(48, (contentWidth - 18) / 4);
            for (int i = 0; i < keys.length; i++) {
                String key = keys[i];
                String value = settings.has(key) ? settings.get(key).getAsString() : "—";
                int col = i % 4, row = i / 4;
                addAction(key + ": " + value, contentX + col * (buttonWidth + 6),
                    controlsY + row * 25, buttonWidth, 22,
                    () -> KzdtnClient.send("hornsetting|" + key));
            }
            int summonY = controlsY + 78;
            int summonWidth = Math.max(60, (contentWidth - 12) / 3);
            String[] summonLabels = {"Mini Portal Army", "Sky Portal Army", "Combined Nether Army"};
            for (int type = 1; type <= 3; type++) {
                final int selectedType = type;
                addAction(summonLabels[type - 1], contentX + (type - 1) * (summonWidth + 6),
                    summonY, summonWidth, 24, () -> KzdtnClient.send("summon|" + selectedType));
            }
            cardsTop = controlsY + 112;
        }

        int gap = 10;
        int columnsCards = contentWidth >= 680 ? 2 : 1;
        int cardWidth = (contentWidth - gap * (columnsCards - 1)) / columnsCards;
        for (int i = start; i < end; i++) {
            JsonObject feature = visibleFeatures.get(i);
            String id = feature.get("id").getAsString();
            int local = i - start;
            int left = contentX + (local % columnsCards) * (cardWidth + gap);
            int y = cardsTop + (local / columnsCards) * 102;
            int actionWidth = Math.max(42, (cardWidth - 36) / 3);
            int actionY = y + 68;
            addAction(feature.get("enabled").getAsBoolean() ? "● ON" : "○ OFF",
                left + 10, actionY, actionWidth, 20,
                () -> KzdtnClient.send("toggle|" + id));

            JsonArray values = feature.getAsJsonArray("values");
            if (values != null && !values.isEmpty()) {
                String unit = feature.get("unit").getAsString();
                String valueLabel = "⚙ " + feature.get("value").getAsInt()
                    + (unit.isEmpty() ? "" : " " + unit);
                addAction(valueLabel, left + 18 + actionWidth, actionY, actionWidth, 20,
                    () -> KzdtnClient.send("value|" + id));
            }
            addAction(feature.get("starred").getAsBoolean() ? "★ Saved" : "☆ Star",
                left + 26 + actionWidth * 2, actionY, actionWidth, 20,
                () -> KzdtnClient.send("favorite|" + id));
        }

        addAction("◀", panelX + panelWidth - 112, panelY + panelHeight - 27, 34, 19, () -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        });
        addAction("▶", panelX + panelWidth - 73, panelY + panelHeight - 27, 34, 19, () -> {
            page = Math.min(pages - 1, page + 1);
            rebuildWidgets();
        });
        addAction("↻ Sync", panelX + panelWidth - 160, panelY + panelHeight - 27, 78, 19, () -> KzdtnClient.send("sync"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0x99000000);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, BG);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 34, HEADER);
        graphics.fill(panelX, panelY + 33, panelX + panelWidth, panelY + 35, ACCENT);
        graphics.fill(panelX, panelY + 35, panelX + sidebarWidth, panelY + panelHeight, 0xFF0D1016);
        graphics.fill(panelX + sidebarWidth, panelY + 35, panelX + sidebarWidth + 1, panelY + panelHeight, 0xFF343B48);
        graphics.drawString(font, "KZDTN BOTPL", panelX + 12, panelY + 8, ACCENT, true);
        graphics.drawString(font, "CONTROL CENTER", panelX + 118, panelY + 9, MUTED, false);

        String categoryName = "Home";
        for (String[] category : CATEGORIES) {
            if (category[0].equals(selectedCategory)) categoryName = category[0].equals("HORNS") ? "Nether Horn" : category[1];
        }
        graphics.drawString(font, categoryName.toUpperCase(Locale.ROOT),
            contentX, panelY + 9, TEXT, true);

        if (latestState == null) {
            graphics.drawString(font, "Waiting for KzdtnBOTpl Paper server...",
                contentX, navBottom + 42, ACCENT, false);
            graphics.drawString(font, "Install the Paper plugin and Fabric client mod, then reconnect.",
                contentX, navBottom + 60, MUTED, false);
        } else {
            double tps = latestState.has("tps") ? latestState.get("tps").getAsDouble() : 0.0;
            int online = latestState.has("onlinePlayers") ? latestState.get("onlinePlayers").getAsInt() : 0;
            int enabled = latestState.has("enabledCount") ? latestState.get("enabledCount").getAsInt() : 0;
            int bots = latestState.has("botCount") ? latestState.get("botCount").getAsInt() : 0;
            graphics.drawString(font, String.format(Locale.ROOT,
                "TPS %.1f     ONLINE %d     MODULES %d     BOTS %d/200",
                tps, online, enabled, bots), contentX, navBottom + 25, ACCENT, false);

            if (selectedCategory.equals("STRUCTURES")) {
                int rowHeight = 40;
                for (int i = 0; i < visibleStructures.size(); i++) {
                    JsonObject structure = visibleStructures.get(i);
                    int y = structuresTop + i * rowHeight;
                    graphics.fill(contentX, y, contentX + contentWidth, y + 36, CARD);
                    graphics.fill(contentX, y, contentX + 3, y + 36, ACCENT);
                    graphics.drawString(font, structure.get("name").getAsString(),
                        contentX + 10, y + 5, TEXT, true);
                    String location = structure.get("configured").getAsBoolean()
                        ? structure.get("world").getAsString() + "  "
                            + structure.get("x").getAsString() + " "
                            + structure.get("y").getAsString() + " "
                            + structure.get("z").getAsString()
                        : "Chưa đặt vị trí — dùng Set here khi đứng tại công trình";
                    if (location.length() > 76) location = location.substring(0, 73) + "...";
                    graphics.drawString(font, location, contentX + 10, y + 20, MUTED, false);
                }
                if (visibleStructures.isEmpty()) {
                    graphics.drawString(font, "Không nhận được danh sách công trình. Nhấn Sync để tải lại.",
                        contentX, structuresTop + 12, MUTED, false);
                }
            }

            int gap = 10;
            int columns = contentWidth >= 680 ? 2 : 1;
            int cardWidth = (contentWidth - gap * (columns - 1)) / columns;
            int cardsTop = navBottom + 82;
            if (selectedCategory.equals("BOTS")) cardsTop = navBottom + 159;
            if (selectedCategory.equals("BOT_TEAMS")) cardsTop = navBottom + 108;
            if (selectedCategory.equals("ORBITALS")) cardsTop = navBottom + 132;
            if (selectedCategory.equals("HORNS")) cardsTop = navBottom + 198;

            int pageSize = 4;
            int start = page * pageSize;
            int end = Math.min(visibleFeatures.size(), start + pageSize);
            for (int i = start; i < end; i++) {
                JsonObject feature = visibleFeatures.get(i);
                int local = i - start;
                int left = contentX + (local % columns) * (cardWidth + gap);
                int y = cardsTop + (local / columns) * 102;
                graphics.fill(left, y, left + cardWidth, y + 92, CARD);
                graphics.fill(left, y, left + 3, y + 92,
                    feature.get("enabled").getAsBoolean() ? ACCENT : 0xFF687080);
                graphics.drawString(font, feature.get("title").getAsString(),
                    left + 11, y + 9, TEXT, true);
                String description = feature.get("description").getAsString();
                if (description.length() > 66) description = description.substring(0, 63) + "...";
                graphics.drawString(font, description, left + 11, y + 28, MUTED, false);
                graphics.drawString(font, feature.get("category").getAsString().toUpperCase(Locale.ROOT),
                    left + 11, y + 47, 0xFF777F8D, false);
                graphics.fill(left + 10, y + 62, left + cardWidth - 10, y + 63, CARD_ALT);
            }
            graphics.drawString(font, "PAGE " + (page + 1) + " / "
                + Math.max(1, (visibleFeatures.size() + pageSize - 1) / pageSize),
                contentX, panelY + panelHeight - 21, MUTED, false);
            if (visibleFeatures.isEmpty()) {
                graphics.drawString(font, "No modules match this filter.",
                    contentX, navBottom + 58, MUTED, false);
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
