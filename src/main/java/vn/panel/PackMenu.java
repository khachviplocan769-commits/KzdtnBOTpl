package vn.panel;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/** Gửi resource pack và xử lý cú bấm trên panel dạng ảnh. */
final class PackMenu implements Listener {
    private static final UUID PACK_ID = UUID.fromString("7b0c2f0e-5d0a-4d5e-9a57-6b7a1c3e9f21");
    private static final String PREFIX = "ui/";
    /** File pack nằm trong repo, ghim đúng commit nên SHA-1 luôn khớp. */
    private static final String DEFAULT_URL = "https://raw.githubusercontent.com/khachviplocan769-commits/KzdtnBOTpl/5b12ba302757285b52c003dc6095cd5816a911f8/resourcepack/KzdtnUI.zip";

    private record Session(int id, List<Runnable> actions) { }

    private final ServerPanel plugin;
    private final Properties metrics = new Properties();
    private final Set<UUID> loaded = new HashSet<>(), offered = new HashSet<>(), classic = new HashSet<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private int nextSession;

    PackMenu(ServerPanel plugin) {
        this.plugin = plugin;
        try (InputStream in = PackMenu.class.getResourceAsStream("/ui/widths.properties")) {
            metrics.load(Objects.requireNonNull(in, "thiếu ui/widths.properties"));
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    /** true nếu người chơi đang dùng được giao diện có pack; nếu chưa thì gửi pack một lần. */
    boolean ready(Player player) {
        UUID id = player.getUniqueId();
        if (classic.contains(id) || FakeBot.is(player)) return false;
        if (loaded.contains(id) || plugin.getConfig().getBoolean("menu.pack.assume-loaded", false)) return true;
        if (offered.add(id)) send(player);
        return false;
    }

    private void send(Player player) {
        String url = plugin.getConfig().getString("menu.pack.url", "");
        if (url != null && url.equalsIgnoreCase("off")) return;
        boolean own = url == null || url.isBlank();
        if (own) url = DEFAULT_URL;
        String sha1 = own ? "" : plugin.getConfig().getString("menu.pack.sha1", "");
        if (sha1 == null || sha1.isBlank()) sha1 = metrics.getProperty("sha1");
        try {
            player.addResourcePack(PACK_ID, url, HexFormat.of().parseHex(sha1), "Giao diện KzdtnBOTpl", false);
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("Cấu hình menu.pack không hợp lệ: " + ex.getMessage());
        }
    }

    /** /panel pack: gửi lại pack; /panel classic: dùng menu nút bấm. */
    void choose(Player player, boolean usePack) {
        UUID id = player.getUniqueId();
        if (usePack) {
            classic.remove(id);
            offered.add(id);
            send(player);
        } else classic.add(id);
    }

    void show(Player player, PanelLayout.Page page, List<Runnable> actions, int accent, int selected) {
        Session session = new Session(++nextSession, actions);
        sessions.put(player.getUniqueId(), session);
        player.showDialog(build(session.id(), page, accent, selected));
    }

    Dialog build(int session, PanelLayout.Page page, int accent, int selected) {
        TextComponent.Builder body = Component.text().shadowColor(ShadowColor.none());
        for (PanelLayout.Run run : PanelLayout.render(metrics, page, accent, selected)) {
            Component part = Component.text(run.text(), TextColor.color(run.color()))
                .font(Key.key("kzdtn", run.font()));
            if (run.action() != null)
                part = part.clickEvent(ClickEvent.custom(Key.key("kzdtn", PREFIX + session + "/" + run.action()),
                    BinaryTagHolder.binaryTagHolder("{}")));
            if (run.tip() != null && !run.tip().isBlank())
                part = part.hoverEvent(Component.text(run.tip(), NamedTextColor.GRAY));
            body.append(part);
        }
        ActionButton close = ActionButton.create(Component.text("Đóng"), null, 120, DialogAction.customClick(
            (response, audience) -> { if (audience instanceof Player viewer) Screens.close(viewer); },
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()));
        return Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("KzdtnBOTpl"))
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(List.of(DialogBody.plainMessage(body.build(), PanelLayout.WIDTH + 12)))
                .build())
            .type(DialogType.notice(close)));
    }

    /** Hộp nhập từ khóa, vì chữ trên panel không đọc được ô nhập. */
    void askSearch(Player player, String current, Consumer<String> done) {
        DialogAction submit = DialogAction.customClick((response, audience) ->
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    String query = response.getText("q");
                    if (player.isOnline() && player.hasPermission("panel.admin")) done.accept(query == null ? "" : query);
                }),
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build());
        player.showDialog(Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("Tìm chức năng"))
                .pause(false)
                .inputs(List.of(DialogInput.text("q", Component.text("Từ khóa")).width(260).labelVisible(false)
                    .initial(current).maxLength(40).build()))
                .build())
            .type(DialogType.notice(ActionButton.create(Component.text("Tìm"), null, 120, submit)))));
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key key = event.getIdentifier();
        if (!key.namespace().equals("kzdtn") || !key.value().startsWith(PREFIX)) return;
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        Player player = connection.getPlayer();
        String[] parts = key.value().substring(PREFIX.length()).split("/");
        Session session = sessions.get(player.getUniqueId());
        if (parts.length != 2 || session == null || !player.hasPermission("panel.admin")) return;
        try {
            if (Integer.parseInt(parts[0]) != session.id()) return;
            int action = Integer.parseInt(parts[1]);
            if (action >= 0 && action < session.actions().size()) session.actions().get(action).run();
        } catch (NumberFormatException ignored) {
            // Gói tin bị sửa: bỏ qua.
        }
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!PACK_ID.equals(event.getID())) return;
        Player player = event.getPlayer();
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                loaded.add(player.getUniqueId());
                player.sendMessage(Component.text("Đã tải giao diện. Gõ /panel để mở.", NamedTextColor.GREEN));
            }
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> {
                loaded.remove(player.getUniqueId());
                player.sendMessage(Component.text("Chưa dùng được resource pack, /panel hiện menu thường. Thử lại: /panel pack",
                    NamedTextColor.YELLOW));
            }
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        loaded.remove(id);
        offered.remove(id);
        sessions.remove(id);
    }
}
