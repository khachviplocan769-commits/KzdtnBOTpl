package vn.panel;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.*;

/** Khi server có cài VexBot: tab Bots chỉ gửi lệnh /vexbot thay người bấm. */
final class VexMenu {
    private static final List<String> LEVELS = List.of("easy", "medium", "hard", "expert", "perfect");
    private static final List<String> STYLES = List.of("default", "safe", "aggressive", "adaptive", "defensive", "balanced");

    private static final class Pick {
        String level = "hard", style = "default";
    }

    private static final Map<UUID, Pick> picks = new HashMap<>();

    /** Team của người chơi: team đang ở, chưa có thì là team riêng mang tên họ. */
    private static String teamName(String player) {
        String own = VexBridge.teamOf(player);
        return own != null ? own : "doi_" + player.toLowerCase(Locale.ROOT);
    }

    /** Đảm bảo chủ nằm trong team trước khi gọi bot, để bot không đánh chủ. */
    private static String joinOwner(CommandSender sender, String owner) {
        String team = teamName(owner);
        if (VexBridge.teamOf(owner) == null) {
            vex(sender, "teamcreate " + team);
            // "teamjoin" chỉ nhận bot; người chơi phải thêm bằng addplayer
            vex(sender, "teamcreate " + team + " addplayer " + owner);
        }
        return team;
    }

    static String hornTeam(Player p) {
        String own = VexBridge.teamOf(p.getName());
        if (own != null) return own;
        return p.hasPermission("panel.admin") ? teamName(p.getName()) : null;
    }

    private static final Set<String> gathered = new HashSet<>();

    /** Kèn tập hợp: lần đầu gọi cả team tới chỗ bạn, lần nữa thì giải tán. */
    static void gather(Player p) {
        String team = hornTeam(p);
        if (team == null) return;
        var at = p.getLocation();
        if (gathered.remove(team)) vex(p, "teamgoto " + team + " stop");
        else {
            gathered.add(team);
            vex(p, "teamgoto " + team + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ());
        }
    }

    static boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("VexBot");
    }

    private static void vex(CommandSender sender, String command) { VexBridge.run(sender, command); }

    private static void later(long ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(VexMenu.class), task, ticks);
    }

    /** Quân null (cổng, totem, cần cổng) của VexBot vào "null config team", nên đặt nó là team của chủ. */
    static String nullTeam(CommandSender sender, String owner) {
        String team = joinOwner(sender, owner);
        vex(sender, "null config team " + team);
        return team;
    }

    static void portalRod(Player p) {
        nullTeam(p, p.getName());
        vex(p, "null nullportalrod 10");
    }

    static void nullTotem(Player p) {
        nullTeam(p, p.getName());
        vex(p, "null totemofnull");
    }

    /** Mở cổng của VexBot tại chỗ ngắm cho quân chui ra. */
    static void portalArmy(Player p, org.bukkit.Location at, int count) {
        portalArmy(p, p.getName(), at, count);
    }

    static String portalArmy(CommandSender sender, String owner, org.bukkit.Location at, int count) {
        String team = nullTeam(sender, owner);
        vex(sender, "null portalspawn " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + " " + count);
        return team;
    }

    static void kingdom(Player p, List<String> members, String kit) {
        String team = joinOwner(p, p.getName());
        for (String name : members) vex(p, "spawn " + name);
        later(40L, () -> {
            for (String name : members) vex(p, "teamjoin " + team + " " + name);
            vex(p, kit == null ? "teamrandomgear " + team : "teamgivekit " + team + " " + kit);
            vex(p, "teamfollow " + team + " " + p.getName());
        });
    }

    private static Pick pick(Player p) {
        return picks.computeIfAbsent(p.getUniqueId(), id -> new Pick());
    }

    private static BotModule.SettingEntry run(Player p, String label, String command) {
        return new BotModule.SettingEntry(label, "/vexbot " + command, null, () -> VexBridge.run(p, command));
    }

    private static BotModule.SettingEntry cycle(String label, List<String> values, String current,
                                                java.util.function.Consumer<String> set) {
        return new BotModule.SettingEntry(label + ": " + current, "Bấm để đổi: " + String.join(", ", values), null,
            () -> set.accept(values.get((values.indexOf(current) + 1) % values.size())));
    }

    List<BotModule.SettingEntry> bots(Player p) {
        Pick pick = pick(p);
        List<BotModule.SettingEntry> list = new ArrayList<>();
        list.add(run(p, "Gọi 1 bot", "spawn"));
        list.add(run(p, "Gọi 5 bot", "mass_spawn 5"));
        list.add(run(p, "Gọi 10 bot đồ ngẫu nhiên", "mass_spawn 10 randomgear"));
        list.add(run(p, "Xoá hết bot", "kill"));
        list.add(new BotModule.SettingEntry("Cần cổng Portal Army", "Cần cổng null của VexBot", null, () -> portalRod(p)));
        list.add(new BotModule.SettingEntry("Null Totem", "Totem Of Null của VexBot", null, () -> nullTotem(p)));
        for (String kingdom : List.of("null", "soulkeepers", "guards"))
            list.add(new BotModule.SettingEntry("Gọi vương quốc " + kingdom, "Bạn là thủ lĩnh", null,
                () -> p.performCommand("kz kingdom " + kingdom)));
        list.add(run(p, "Bot đứng yên", "movement freeze"));
        list.add(run(p, "Bot đi tiếp", "movement unfreeze"));
        list.add(cycle("Độ khó", LEVELS, pick.level, v -> pick.level = v));
        list.add(run(p, "Áp độ khó " + pick.level + " cho mọi bot", "difficulty preset " + pick.level));
        list.add(cycle("Kiểu chơi", STYLES, pick.style, v -> pick.style = v));
        list.add(run(p, "Áp kiểu chơi " + pick.style + " cho mọi bot", "playstyle " + pick.style + " all"));
        return list;
    }
}
