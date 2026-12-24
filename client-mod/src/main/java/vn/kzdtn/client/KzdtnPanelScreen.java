package vn.kzdtn.client;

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
    private static final int PANEL = 0xFF141824;
    private static final int CARD = 0xFF1C2231;
    private static final int ACCENT = 0xFF9B6CFF;
    private static final String[] CATEGORIES = {
        "Home", "Bots", "Team Bots", "Dimensions", "Horns", "Structures",
        "Orbitals", "Combat", "Items", "World", "Players", "Staff", "Plugins"
    };
    private String selectedCategory = "Home";
    private String filter = "All";
    private String search = "";
    private EditBox searchBox;
    private final List<Button> categoryButtons = new ArrayList<>();

    public KzdtnPanelScreen() {
        super(Component.literal("KzdtnBOTpl Control Center"));
    }

    @Override
    protected void init() {
        categoryButtons.clear();
        int sidebarWidth = Math.max(142, Math.min(190, this.width / 5));
        int top = 74;
        for (String category : CATEGORIES) {
            Button button = Button.builder(Component.literal(category), b -> {
                selectedCategory = category;
                rebuildWidgets();
            }).bounds(18, top, sidebarWidth - 30, 22).build();
            categoryButtons.add(addRenderableWidget(button));
            top += 27;
        }

        searchBox = addRenderableWidget(new EditBox(font, sidebarWidth + 28, 28,
            Math.max(180, width - sidebarWidth - 250), 24, Component.literal("Search features...")));
        searchBox.setValue(search);
        searchBox.setResponder(value -> search = value);

        String[] filters = {"All", "On", "Off", "Starred"};
        int x = width - 210;
        for (String value : filters) {
            final String next = value;
            addRenderableWidget(Button.builder(Component.literal(value), b -> {
                filter = next;
                rebuildWidgets();
            }).bounds(x, 28, 48, 22).build());
            x += 50;
        }

        addRenderableWidget(Button.builder(Component.literal("×"), b -> onClose())
            .bounds(width - 32, 4, 24, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, BG);
        int sidebarWidth = Math.max(142, Math.min(190, width / 5));
        graphics.fill(0, 0, sidebarWidth, height, PANEL);
        graphics.fill(sidebarWidth, 0, sidebarWidth + 2, height, ACCENT);
        graphics.drawString(font, "KZDTN", 18, 18, 0xFFFFFFFF, true);
        graphics.drawString(font, "CONTROL CENTER", 18, 34, 0xFFAAA6B8, false);
        graphics.drawString(font, selectedCategory.toUpperCase(Locale.ROOT), sidebarWidth + 28, 66, 0xFFFFFFFF, true);
        graphics.drawString(font, "Manage server modules and gameplay rules", sidebarWidth + 28, 82, 0xFFAAA6B8, false);

        int contentX = sidebarWidth + 28;
        int contentWidth = width - contentX - 24;
        int y = 108;
        int cardHeight = 76;
        int gap = 10;
        int columns = contentWidth >= 760 ? 2 : 1;
        int cardWidth = (contentWidth - (columns - 1) * gap) / columns;

        // Placeholder cards are intentionally labelled as disconnected until the Paper bridge is active.
        String[][] cards = {
            {"Bot Manager", "Spawn, remove and inspect fake players", "SERVER LINK REQUIRED"},
            {"Bot Teams", "Manage formations and team assignments", "SERVER LINK REQUIRED"},
            {"Horn Controls", "Configure horn modes and Nether waves", "SERVER LINK REQUIRED"},
            {"Orbital Systems", "Configure orbital abilities and cooldowns", "SERVER LINK REQUIRED"},
            {"Combat Rules", "Adjust PvP rules, damage and cooldowns", "SERVER LINK REQUIRED"},
            {"World Settings", "Manage world protections and rules", "SERVER LINK REQUIRED"}
        };
        int visible = Math.min(cards.length, columns * 3);
        for (int i = 0; i < visible; i++) {
            int col = i % columns;
            int row = i / columns;
            int left = contentX + col * (cardWidth + gap);
            int top = y + row * (cardHeight + gap);
            graphics.fill(left, top, left + cardWidth, top + cardHeight, CARD);
            graphics.fill(left, top, left + 3, top + cardHeight, ACCENT);
            graphics.drawString(font, cards[i][0], left + 14, top + 12, 0xFFFFFFFF, true);
            graphics.drawString(font, cards[i][1], left + 14, top + 30, 0xFFB8B9C5, false);
            graphics.drawString(font, cards[i][2], left + 14, top + 52, 0xFFFFC56B, false);
        }
        graphics.drawString(font, "F8  •  HOMEBASE PANEL  •  CLIENT PREVIEW", contentX, height - 18, 0xFF777B8B, false);
        super.render(graphics, mouseX, mouseY, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
