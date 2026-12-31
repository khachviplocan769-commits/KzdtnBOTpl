package vn.panel;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Menu kiểu bảng điều khiển bằng Dialog API (không rương).
 * Có resource pack thì dùng panel dạng ảnh ({@link PanelLayout}); không thì lưới nút 5 cột.
 */
final class DialogMenu {
    private static final int SIDE = 112, MAIN = 236, SMALL = 20, TOGGLE = 46;
    private static final int LINES = 7;
    private static final String[] FILTERS = {"Tất cả", "Đang bật", "Đang tắt", "Yêu thích"};

    /** Thứ tự thanh bên; 7 mục đầu là trang một. */
    private static final ServerPanel.Cat[] NAV = {
        ServerPanel.Cat.HOME, ServerPanel.Cat.CHARACTERS, ServerPanel.Cat.COMBAT, ServerPanel.Cat.ITEMS, ServerPanel.Cat.WORLD,
        ServerPanel.Cat.PLAYERS, ServerPanel.Cat.STAFF, ServerPanel.Cat.PLUGINS,
        ServerPanel.Cat.BOTS, ServerPanel.Cat.SIMULATOR, ServerPanel.Cat.ORBITALS,
        ServerPanel.Cat.STRUCTURES
    };

    private final ServerPanel plugin;
    private boolean screenOpened; // chỉ dùng trên luồng chính

    final PackMenu pack;

    DialogMenu(ServerPanel plugin) {
        this.plugin = plugin;
        pack = new PackMenu(plugin);
    }

    void show(Player player, ServerPanel.View view) {
        if (view.screen == null && view.cat == ServerPanel.Cat.CHARACTERS && view.search.isEmpty() && view.pick.isEmpty()
                && VexMenu.available() && !plugin.simulator().scenarioIds().isEmpty()) {
            view.screen = () -> plugin.simulator().characterScreen(player, view);
        }
        if (view.screen != null) {
            player.showDialog(cast(player, view, view.screen.get()));
            return;
        }
        if (!pack.ready(player)) {
            player.showDialog(build(player, view));
            return;
        }
        List<Runnable> actions = new ArrayList<>();
        PanelLayout.Page page = page(player, view, actions);
        pack.show(player, page, actions, accent().value(), selectedColor());
    }

    private int selectedColor() {
        return accent().value() == 0x9D7CFF ? 0x272143 : 0x2E2816;
    }

    private PanelLayout.Page page(Player player, ServerPanel.View view, List<Runnable> actions) {
        List<ServerPanel.Row> rows = plugin.rows(player, view);
        int pages = Math.max(1, (rows.size() + PanelLayout.ROWS - 1) / PanelLayout.ROWS);
        view.page = Math.max(0, Math.min(view.page, pages - 1));
        Set<String> favorites = plugin.favorites(player);

        List<PanelLayout.Nav> nav = new ArrayList<>();
        for (ServerPanel.Cat cat : NAV) {
            int count = (int) Arrays.stream(ServerPanel.Feature.values()).filter(f -> f.cat == cat).count();
            nav.add(new PanelLayout.Nav(iconName(cat), cat == ServerPanel.Cat.PLUGINS ? "SMP" : cat.title, count,
                cat == view.cat && view.search.isEmpty(), act(actions, player, view, () -> go(view, cat))));
        }

        List<PanelLayout.Item> items = new ArrayList<>();
        for (int i = view.page * PanelLayout.ROWS; i < rows.size() && items.size() < PanelLayout.ROWS; i++) {
            ServerPanel.Row row = rows.get(i);
            ServerPanel.Feature feature = row.feature();
            String name = PlainTextComponentSerializer.plainText().serialize(row.name());
            if (feature == null) {
                items.add(new PanelLayout.Item(view.pick.isEmpty() ? iconName(view.cat) : "players", name, row.info(),
                    act(actions, player, view, () -> run(player, view, row)), row.info(), row.state(),
                    null, null, null, null));
                continue;
            }
            boolean cycles = feature.values != null && feature.values.length > 0;
            items.add(new PanelLayout.Item(iconName(feature.cat), name, row.info(),
                act(actions, player, view, () -> plugin.toggle(feature)), row.info(), plugin.on(feature),
                favorites.contains(feature.name()),
                act(actions, player, view, () -> plugin.toggleFavorite(player, feature)),
                cycles ? act(actions, player, view, () -> plugin.cycleValue(feature)) : null,
                cycles ? "Đang là " + plugin.value(feature) + " " + feature.unit + ". Bấm để đổi." : "Không có cài đặt"));
        }

        String title = !view.pick.isEmpty() ? "Chọn người chơi" : !view.search.isEmpty() ? "Tìm kiếm" : view.cat.title;
        String subtitle = "KzdtnBOTpl · " + subtitle(view, rows) + " · TPS "
            + String.format(Locale.US, "%.1f", Math.min(20.0, plugin.getServer().getTPS()[0]));

        String home = act(actions, player, view, () -> go(view, ServerPanel.Cat.HOME));
        String find = act(actions, player, view, () -> {
            screenOpened = true;
            pack.askSearch(player, view.search, query -> {
                search(view, query);
                show(player, view);
            });
        });
        String close = act(actions, player, view, () -> {
            screenOpened = true;
            Screens.close(player);
        });
        return new PanelLayout.Page(title, subtitle, view.search, nav, items,
            "Trang " + (view.page + 1) + "/" + pages, "Lọc: " + FILTERS[view.filter], home, find, close,
            act(actions, player, view, () -> view.page--),
            act(actions, player, view, () -> view.page++),
            act(actions, player, view, () -> {
                view.filter = (view.filter + 1) % FILTERS.length;
                view.page = 0;
                view.pick = "";
            }));
    }

    /** Đăng ký một hành động bấm, trả về mã của nó; chạy xong thì vẽ lại panel. */
    private String act(List<Runnable> actions, Player player, ServerPanel.View view, Runnable action) {
        actions.add(() -> {
            screenOpened = false;
            action.run();
            if (!screenOpened) show(player, view);
        });
        return Integer.toString(actions.size() - 1);
    }

    private static String iconName(ServerPanel.Cat cat) {
        // resource pack chưa có icon riêng cho Trận mô phỏng
        if (cat == ServerPanel.Cat.CHARACTERS) return "players";
        return cat == ServerPanel.Cat.SIMULATOR ? "combat" : cat.name().toLowerCase(Locale.ROOT);
    }

    /** Dựng thử mọi trang; dùng cho kiểm tra tự động. */
    void selfTest(Player player) {
        for (ServerPanel.Cat cat : ServerPanel.Cat.values()) {
            ServerPanel.View view = new ServerPanel.View();
            view.cat = cat;
            show(player, view);
            pack.build(0, page(player, view, new ArrayList<>()), accent().value(), selectedColor());
        }
        // hai màn hình chọn nhân vật
        ServerPanel.View view = new ServerPanel.View();
        view.cat = ServerPanel.Cat.SIMULATOR;
        for (String id : plugin.simulator().scenarioIds()) {
            view.screen = () -> plugin.simulator().castScreen(player, view, id);
            show(player, view);
        }
        // mục Nhân vật ở thanh bên
        view.cat = ServerPanel.Cat.CHARACTERS;
        for (String id : plugin.simulator().scenarioIds()) {
            view.scenario = id;
            view.screen = () -> plugin.simulator().characterScreen(player, view);
            show(player, view);
        }
        view.screen = () -> new VexMenu().kingdomScreen(player, view, "null", List.of("Null_A", "Null_B"));
        show(player, view);
        Screens.close(player);
    }

    private Dialog build(Player player, ServerPanel.View view) {
        TextColor accent = accent();
        List<ServerPanel.Row> rows = plugin.rows(player, view);
        int pages = Math.max(1, (rows.size() + LINES - 1) / LINES);
        view.page = Math.max(0, Math.min(view.page, pages - 1));
        Set<String> favorites = plugin.favorites(player);

        List<ActionButton> grid = new ArrayList<>();

        // Hàng đầu: logo, tiêu đề, quay lại, đóng.
        String heading = !view.pick.isEmpty() ? "Chọn người chơi" : !view.search.isEmpty() ? "Tìm: " + view.search : view.cat.title;
        Component logo = Component.empty().append(icon("items", "item/nether_star"))
            .append(plain(" KzdtnBOTpl", accent).decorate(TextDecoration.BOLD));
        grid.add(button(Align.row(SIDE, logo, Component.empty()), "Về trang chủ", SIDE, player, view,
            v -> go(view, ServerPanel.Cat.HOME)));
        grid.add(label(plain(heading, NamedTextColor.WHITE).decorate(TextDecoration.BOLD), subtitle(view, rows), MAIN));
        grid.add(button(plain("⌕", accent), "Tìm theo chữ trong ô phía trên", SMALL, player, view, v -> search(view, v)));
        grid.add(button(plain("↩", accent), "Quay lại trang chủ", SMALL, player, view, v -> go(view, ServerPanel.Cat.HOME)));
        grid.add(closeButton(player));

        // Bảy hàng nội dung, song song với bảy mục thanh bên.
        int navPages = (NAV.length + LINES - 1) / LINES;
        view.tabPage = Math.floorMod(view.tabPage, navPages);
        for (int line = 0; line < LINES; line++) {
            grid.add(navButton(player, view, view.tabPage * LINES + line));
            int index = view.page * LINES + line;
            if (index < rows.size()) addRow(grid, player, view, rows.get(index), favorites);
            else addEmpty(grid);
        }

        // Hàng cuối: đổi nhóm danh mục, bộ lọc, chuyển trang.
        grid.add(button(plain("▼ Mục " + (view.tabPage + 1) + "/" + navPages, NamedTextColor.GRAY), "Xem thêm danh mục",
            SIDE, player, view, v -> view.tabPage++));
        grid.add(button(plain("Trang " + (view.page + 1) + "/" + pages + "   ·   Lọc: " + FILTERS[view.filter], NamedTextColor.GRAY),
            "Đổi bộ lọc: Tất cả / Đang bật / Đang tắt / Yêu thích", MAIN, player, view, v -> {
                view.filter = (view.filter + 1) % FILTERS.length;
                view.page = 0;
                view.pick = "";
            }));
        grid.add(button(plain("‹", accent), "Trang trước", SMALL, player, view, v -> view.page--));
        grid.add(button(plain("›", accent), "Trang sau", SMALL, player, view, v -> view.page++));
        grid.add(label(Component.empty(), null, TOGGLE));

        Component title = plain("KzdtnBOTpl · TPS " + String.format(Locale.US, "%.1f", Math.min(20.0, plugin.getServer().getTPS()[0])), accent);
        DialogInput searchBox = DialogInput.text("q", plain("Tìm chức năng", NamedTextColor.GRAY))
            .width(260).labelVisible(false).initial(view.search).maxLength(40).build();
        return Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .inputs(List.of(searchBox))
                .build())
            .type(DialogType.multiAction(grid).columns(5).build()));
    }

    /** Ba cột: thanh bên, rồi hai cột nhân vật. */
    private Dialog cast(Player player, ServerPanel.View view, CastScreen screen) {
        TextColor accent = accent();
        int width = 170;
        List<ActionButton> cells = new ArrayList<>();
        for (CastScreen.Group group : screen.groups()) {
            List<CastScreen.Entry> found = group.entries().stream()
                .filter(e -> e.label().toLowerCase(Locale.ROOT).contains(view.find)).toList();
            if (found.isEmpty()) continue;
            if (cells.size() % 2 != 0) cells.add(label(Component.empty(), null, width));
            cells.add(label(Align.row(width, plain(group.name(), NamedTextColor.GRAY), Component.empty()), null, width));
            cells.add(label(Component.empty(), null, width));
            for (CastScreen.Entry entry : found) {
                Component left = Component.empty()
                    .append(entry.head() == null ? icon("items", "item/emerald")
                        : Sprites.head(entry.head()).color(NamedTextColor.WHITE))
                    .append(plain(" " + entry.label(), NamedTextColor.WHITE));
                Component right = plain(shorten(entry.note(), Math.max(6, Math.min(12, 22 - entry.label().length()))), accent)
                    .append(plain(entry.head() == null ? "" : "  ›", NamedTextColor.GRAY));
                cells.add(button(Align.row(width, left, right), entry.label(), width, player, view,
                    v -> entry.click().run()));
            }
        }
        if (cells.size() % 2 != 0) cells.add(label(Component.empty(), null, width));
        for (CastScreen.Option option : screen.options())
            cells.add(button(plain(option.label(), accent), option.tooltip(), width, player, view, v -> {
                if (option.closes()) {
                    Screens.close(player);
                    screenOpened = true;
                }
                option.click().run();
            }));
        if (cells.size() % 2 != 0) cells.add(label(Component.empty(), null, width));

        List<ActionButton> grid = new ArrayList<>();
        Component logo = Component.empty().append(icon("items", "item/nether_star"))
            .append(plain(" KzdtnBOTpl", accent).decorate(TextDecoration.BOLD));
        grid.add(button(Align.row(SIDE, logo, Component.empty()), "Về trang chủ", SIDE, player, view,
            v -> go(view, ServerPanel.Cat.HOME)));
        grid.add(button(plain("⌕ Tìm tên", accent), "Lọc theo chữ trong ô phía trên", width, player, view,
            v -> view.find = v.trim().toLowerCase(Locale.ROOT)));
        grid.add(closeButton(player));
        int lines = Math.max(cells.size() / 2, NAV.length);
        for (int line = 0; line < lines; line++) {
            grid.add(navButton(player, view, line));
            for (int column = 0; column < 2; column++) {
                int index = line * 2 + column;
                grid.add(index < cells.size() ? cells.get(index) : label(Component.empty(), null, width));
            }
        }
        // ✕ ở góc trên như ảnh, nên nút quay lại xuống cuối bảng
        grid.add(label(Component.empty(), null, SIDE));
        grid.add(button(plain("↩ Quay lại", accent), "Quay lại", width, player, view, v -> screen.back().run()));
        grid.add(label(Component.empty(), null, width));
        DialogInput searchBox = DialogInput.text("q", plain("Tìm tên", NamedTextColor.GRAY))
            .width(260).labelVisible(false).initial(view.find).maxLength(16).build();
        return Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(plain(screen.title(), accent))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(List.of(io.papermc.paper.registry.data.dialog.body.DialogBody.plainMessage(
                    plain(screen.hint(), NamedTextColor.GRAY))))
                .inputs(List.of(searchBox))
                .build())
            .type(DialogType.multiAction(grid).columns(3).build()));
    }

    private String subtitle(ServerPanel.View view, List<ServerPanel.Row> rows) {
        long features = rows.stream().filter(r -> r.feature() != null).count();
        long active = rows.stream().filter(r -> r.feature() != null && plugin.on(r.feature())).count();
        if (view.cat == ServerPanel.Cat.HOME && view.search.isEmpty() && view.filter == 0) {
            long all = Arrays.stream(ServerPanel.Feature.values()).filter(f -> !f.hidden() && plugin.on(f)).count();
            long total = Arrays.stream(ServerPanel.Feature.values()).filter(f -> !f.hidden()).count();
            return all + "/" + total + " chức năng đang bật";
        }
        return features + " chức năng, " + active + " đang bật";
    }

    private ActionButton navButton(Player player, ServerPanel.View view, int index) {
        if (index >= NAV.length) return label(Component.empty(), null, SIDE);
        ServerPanel.Cat cat = NAV[index];
        boolean selected = cat == view.cat && view.search.isEmpty();
        long count = cat == ServerPanel.Cat.SIMULATOR ? plugin.simulator().scenarioIds().size()
            : cat == ServerPanel.Cat.CHARACTERS ? plugin.simulator().characterCount(view)
            : Arrays.stream(ServerPanel.Feature.values()).filter(f -> f.cat == cat).count();
        // mục không được chọn chừa một khoảng rộng bằng vạch đánh dấu để các biểu tượng thẳng hàng
        Component mark = selected ? plain("▌", accent()) : plain(" ", accent()).decorate(TextDecoration.BOLD);
        Component left = Component.empty().append(mark).append(categoryIcon(cat))
            .append(plain(" " + cat.title, selected ? accent() : NamedTextColor.WHITE));
        Component right = count > 0 ? plain(Long.toString(count), NamedTextColor.DARK_GRAY) : Component.empty();
        return button(Align.row(SIDE, left, right), "Mở mục " + cat.title, SIDE, player, view, v -> go(view, cat));
    }

    private void addRow(List<ActionButton> grid, Player player, ServerPanel.View view,
                        ServerPanel.Row row, Set<String> favorites) {
        ServerPanel.Feature feature = row.feature();
        String name = PlainTextComponentSerializer.plainText().serialize(row.name());
        Component label = Component.empty()
            .append(feature == null ? icon("items", "item/paper") : icon(feature.icon))
            .append(plain(" " + name, NamedTextColor.WHITE))
            .append(plain("  " + shorten(row.info(), Math.max(0, 32 - name.length())), NamedTextColor.DARK_GRAY));
        Component arrow = feature == null && row.state() == null ? plain("›", NamedTextColor.GRAY) : Component.empty();
        Component main = Align.row(MAIN, label, arrow);

        if (feature == null && row.state() != null) {
            boolean active = row.state();
            grid.add(button(main, row.info(), MAIN, player, view, v -> run(player, view, row)));
            grid.add(label(Component.empty(), null, SMALL));
            grid.add(label(Component.empty(), null, SMALL));
            grid.add(button(switchText(active), active ? "Đang bật. Bấm để tắt." : "Đang tắt. Bấm để bật.",
                TOGGLE, player, view, v -> run(player, view, row)));
            return;
        }
        if (feature == null) {
            grid.add(button(main, row.info(), MAIN, player, view, v -> run(player, view, row)));
            grid.add(label(Component.empty(), null, SMALL));
            grid.add(label(Component.empty(), null, SMALL));
            grid.add(button(plain("›", NamedTextColor.GRAY), row.info(), TOGGLE, player, view, v -> run(player, view, row)));
            return;
        }

        boolean on = plugin.on(feature);
        boolean starred = favorites.contains(feature.name());
        grid.add(button(main, row.info(), MAIN, player, view, v -> plugin.toggle(feature)));
        grid.add(button(plain(starred ? "★" : "☆", starred ? accent() : NamedTextColor.GRAY),
            starred ? "Bỏ yêu thích" : "Thêm vào yêu thích", SMALL, player, view, v -> plugin.toggleFavorite(player, feature)));
        if (feature.values != null && feature.values.length > 0) {
            grid.add(button(plain("⚙", NamedTextColor.WHITE),
                "Đang là " + plugin.value(feature) + " " + feature.unit + ". Bấm để đổi.",
                SMALL, player, view, v -> plugin.cycleValue(feature)));
        } else {
            grid.add(label(plain("⚙", NamedTextColor.DARK_GRAY), "Không có cài đặt", SMALL));
        }
        grid.add(button(switchText(on),
            on ? "Đang bật. Bấm để tắt." : "Đang tắt. Bấm để bật.", TOGGLE, player, view, v -> plugin.toggle(feature)));
    }

    private Component switchText(boolean on) {
        return on ? plain("○━⬤", accent()) : plain("⬤━○", NamedTextColor.DARK_GRAY);
    }

    private void addEmpty(List<ActionButton> grid) {
        grid.add(label(Component.empty(), null, MAIN));
        grid.add(label(Component.empty(), null, SMALL));
        grid.add(label(Component.empty(), null, SMALL));
        grid.add(label(Component.empty(), null, TOGGLE));
    }

    private void run(Player player, ServerPanel.View view, ServerPanel.Row row) {
        boolean opensScreen = view.pick.equals("inv")
            || view.cat == ServerPanel.Cat.STRUCTURES;
        if (opensScreen) {
            Screens.close(player);
            screenOpened = true;
        }
        if (row.open() != null) row.open().run();
    }

    private void go(ServerPanel.View view, ServerPanel.Cat cat) {
        view.cat = cat;
        view.screen = null;
        view.find = "";
        view.page = 0;
        view.filter = 0;
        view.search = "";
        view.pick = "";
    }

    private void search(ServerPanel.View view, String query) {
        view.screen = null;
        view.search = query.trim().toLowerCase(Locale.ROOT);
        view.page = 0;
        view.pick = "";
    }

    /** Nút có hành động; sau khi chạy sẽ vẽ lại menu nếu màn hình khác chưa được mở. */
    private ActionButton button(Component text, String tooltip, int width, Player player,
                                ServerPanel.View view, Consumer<String> action) {
        DialogAction click = DialogAction.customClick((response, audience) -> plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || !player.hasPermission("panel.admin")) return;
            String query = response.getText("q");
            screenOpened = false;
            action.accept(query == null ? "" : query);
            // Vừa mở túi đồ hoặc sách thì không vẽ đè menu lên.
            if (!screenOpened) show(player, view);
        }), ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
        return ActionButton.create(text, tooltip == null || tooltip.isBlank() ? null : plain(tooltip, NamedTextColor.GRAY), width, click);
    }

    private ActionButton label(Component text, String tooltip, int width) {
        // ô trống chỉ để giữ chỗ trong lưới: thu còn 1px cho khỏi hiện thành hộp xám
        int shown = text.equals(Component.empty()) ? 1 : width;
        return ActionButton.create(text, tooltip == null ? null : plain(tooltip, NamedTextColor.GRAY), shown, null);
    }

    private ActionButton closeButton(Player player) {
        DialogAction click = DialogAction.customClick((response, audience) -> Screens.close(player),
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
        return ActionButton.create(plain("✕", NamedTextColor.RED), plain("Đóng", NamedTextColor.GRAY), TOGGLE, click);
    }

    private TextColor accent() {
        return plugin.getConfig().getString("menu.theme", "yellow").equalsIgnoreCase("purple")
            ? TextColor.color(0x9D7CFF) : TextColor.color(0xFFD43B);
    }

    private static Component plain(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    private static String shorten(String text, int max) {
        if (text == null || max < 6) return "";
        return text.length() <= max ? text : text.substring(0, max - 1).stripTrailing() + "…";
    }

    private static Component icon(String atlas, String sprite) {
        return Sprites.of(atlas, sprite)
            .color(NamedTextColor.WHITE);
    }

    private static Component categoryIcon(ServerPanel.Cat cat) {
        return switch (cat) {
            case HOME -> icon("items", "item/oak_door");
            case COMBAT -> icon("items", "item/iron_sword");
            case ITEMS -> icon("items", "item/golden_apple");
            case WORLD -> icon("blocks", "block/grass_block_side");
            case PLAYERS -> icon("items", "item/name_tag");
            case STAFF -> icon("items", "item/spyglass");
            case PLUGINS -> icon("items", "item/nether_star");
            case ORBITALS -> icon("items", "item/fishing_rod");
            case HORNS -> icon("items", "item/goat_horn");
            case BOTS -> icon("items", "item/iron_helmet");
            case CHARACTERS -> icon("items", "item/armor_stand");
            case SIMULATOR -> icon("items", "item/crossbow_standby");
            case STRUCTURES -> icon("blocks", "block/stone_bricks");
        };
    }

    /** Sprite của vật phẩm; những loại không có ảnh phẳng cùng tên được thay bằng ảnh gần nhất. */
    private static Component icon(Material material) {
        return switch (material) {
            case IRON_DOOR -> icon("items", "item/iron_door");
            case SHIELD -> icon("items", "item/iron_chestplate");
            case CLOCK -> icon("items", "item/clock_00");
            case COMPASS -> icon("items", "item/compass_00");
            case MAP -> icon("items", "item/map");
            case CHEST, ENDER_CHEST -> icon("items", "item/bundle");
            case PLAYER_HEAD -> icon("items", "item/name_tag");
            case SHULKER_BOX -> icon("items", "item/shulker_shell");
            case ENCHANTING_TABLE -> icon("items", "item/enchanted_book");
            case ENCHANTED_GOLDEN_APPLE -> icon("items", "item/golden_apple");
            case CROSSBOW -> icon("items", "item/crossbow_standby");
            case CREEPER_HEAD -> icon("items", "item/gunpowder");
            case RED_BED -> icon("blocks", "block/red_wool");
            case CRAFTING_TABLE -> icon("blocks", "block/crafting_table_front");
            case ANVIL -> icon("blocks", "block/anvil");
            case TNT -> icon("blocks", "block/tnt_side");
            case FARMLAND -> icon("blocks", "block/farmland_moist");
            case SUNFLOWER -> icon("blocks", "block/sunflower_front");
            case NETHERRACK -> icon("blocks", "block/netherrack");
            case END_STONE -> icon("blocks", "block/end_stone");
            case FURNACE -> icon("blocks", "block/furnace_front");
            case REDSTONE_TORCH -> icon("blocks", "block/redstone_torch");
            case BEDROCK -> icon("blocks", "block/bedrock");
            case BRICKS -> icon("blocks", "block/bricks");
            case IRON_BARS -> icon("blocks", "block/iron_bars");
            default -> icon("items", "item/" + material.getKey().getKey());
        };
    }
}
