package vn.panel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.nio.file.Files;
import java.util.*;

/** Khi server có cài VexBot: các tab Bots, Bot Settings, Team Bots chỉ gửi lệnh /vexbot thay người bấm. */
final class VexMenu {
    private static final List<String> TEAMS = List.of("red", "blue", "green", "yellow");
    private static final List<String> LEVELS = List.of("easy", "medium", "hard", "expert", "perfect");
    private static final List<String> STYLES = List.of("default", "safe", "aggressive", "adaptive", "defensive", "balanced");
    private static final List<String> MODES = List.of("none", "all", "specific", "teams");

    private static final class Pick {
        String team = "red", enemy = "blue", level = "hard", style = "default", mode = "all";
    }

    private static final Map<UUID, Pick> picks = new HashMap<>();

    /** Team dùng cho tù và: team đang ở, nếu không thì team đang chọn trong menu. */
    static String hornTeam(Player p) {
        String own = VexBridge.teamOf(p.getName());
        if (own != null) return own;
        return p.hasPermission("panel.admin") ? picks.computeIfAbsent(p.getUniqueId(), id -> new Pick()).team : null;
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

    private static void vex(Player p, String command) { p.performCommand("vexbot " + command); }

    private static void later(long ticks, Runnable task) {
        Bukkit.getScheduler().runTaskLater(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(VexMenu.class), task, ticks);
    }

    /** VexBot dùng "null team" cho totem, cần cổng và cổng ra quân. */
    private static void nullTeam(Player p, String team) {
        vex(p, "teamcreate " + team);
        vex(p, "null config team " + team);
    }

    static void portalRod(Player p) {
        nullTeam(p, "null");
        vex(p, "null nullportalrod 10");
    }

    static void nullTotem(Player p) {
        nullTeam(p, "null");
        vex(p, "null totemofnull");
    }

    /** Mở cổng của VexBot tại chỗ ngắm cho quân chui ra. */
    static void portalArmy(Player p, org.bukkit.Location at, String team, int count) {
        nullTeam(p, team);
        vex(p, "null portalspawn " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ() + " " + count);
    }

    static void kingdom(Player p, String kingdom, List<String> members, String kit) {
        vex(p, "teamcreate " + kingdom);
        vex(p, "teamjoin " + kingdom + " " + p.getName());
        for (String name : members) vex(p, "spawn " + name);
        later(40L, () -> {
            for (String name : members) vex(p, "teamjoin " + kingdom + " " + name);
            vex(p, kit == null ? "teamrandomgear " + kingdom : "teamgivekit " + kingdom + " " + kit);
            vex(p, "teamfollow " + kingdom + " " + p.getName());
        });
    }

    private static Pick pick(Player p) {
        return picks.computeIfAbsent(p.getUniqueId(), id -> new Pick());
    }

    private static BotModule.SettingEntry run(Player p, String label, String command) {
        return new BotModule.SettingEntry(label, "/vexbot " + command, null, () -> p.performCommand("vexbot " + command));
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

    List<BotModule.SettingEntry> settings(Player p) {
        List<BotModule.SettingEntry> list = new ArrayList<>();
        list.add(run(p, "Mở bảng cài đặt đầy đủ của VexBot", "settings"));
        JsonObject global = readGlobal();
        String[][] switches = {
            {"autoTarget", "autotarget", "Tự tìm mục tiêu"}, {"targetPlayers", "targetplayers", "Đánh người chơi"},
            {"targetBots", "targetbots", "Đánh bot khác"}, {"targetMobs", "targetmobs", "Đánh quái"},
            {"revengeMode", "revengemode", "Trả đũa khi bị đánh"}, {"retreat", "retreat", "Lùi lại hồi máu"},
            {"usePotions", "usepotions", "Dùng thuốc"}, {"equipArmor", "equiparmor", "Tự mặc giáp tốt hơn"},
            {"useCarting", "carting", "TNT minecart"}, {"wanderWhenIdle", "wander", "Đi dạo khi rảnh"},
            {"ignoreCreative", "ignorecreative", "Bỏ qua người Creative"}};
        for (String[] s : switches) {
            Boolean on = global != null && global.has(s[0]) && global.get(s[0]).isJsonPrimitive()
                ? global.get(s[0]).getAsBoolean() : null;
            if (on == null) {
                list.add(run(p, s[2] + ": bật", "settings " + s[1] + " on"));
                list.add(run(p, s[2] + ": tắt", "settings " + s[1] + " off"));
            } else {
                String command = "settings " + s[1] + (on ? " off" : " on");
                list.add(new BotModule.SettingEntry(s[2], "/vexbot " + command, on, () -> p.performCommand("vexbot " + command)));
            }
        }
        for (String mode : List.of("off", "on", "smart"))
            list.add(run(p, "Sprint-jump: " + mode, "settings bunnyhop " + mode));
        return list;
    }

    /** VexBot tự lưu cài đặt ra vexbot_settings.json; đọc để hiện đúng bật/tắt. */
    private static JsonObject readGlobal() {
        Plugin vex = Bukkit.getPluginManager().getPlugin("VexBot");
        List<File> places = new ArrayList<>();
        if (vex != null) places.add(new File(vex.getDataFolder(), "vexbot_settings.json"));
        places.add(new File("vexbot_settings.json"));
        places.add(new File("config/vexbot_settings.json"));
        for (File file : places) {
            if (!file.isFile()) continue;
            try {
                return JsonParser.parseString(Files.readString(file.toPath())).getAsJsonObject().getAsJsonObject("global");
            } catch (Exception ignored) { } // file đang ghi dở thì hiện hai nút bật/tắt
        }
        return null;
    }

    List<BotModule.SettingEntry> teams(Player p) {
        Pick pick = pick(p);
        String team = pick.team;
        List<BotModule.SettingEntry> list = new ArrayList<>();
        list.add(cycle("Team đang chọn", TEAMS, team, v -> pick.team = v));
        list.add(run(p, "Tạo team " + team, "teamcreate " + team));
        list.add(run(p, "Tôi vào team " + team, "teamjoin " + team + " " + p.getName()));
        list.add(new BotModule.SettingEntry("Gọi 1 bot vào team " + team, "/vexbot spawn + teamjoin", null, () -> spawn(p, team, 1)));
        list.add(new BotModule.SettingEntry("Gọi 5 bot vào team " + team, "/vexbot spawn + teamjoin", null, () -> spawn(p, team, 5)));
        list.add(run(p, "Danh sách thành viên", "teammembers " + team + " list"));
        list.add(run(p, "Cả team đi theo tôi", "teamfollow " + team + " " + p.getName()));
        list.add(run(p, "Thôi đi theo", "teamfollow " + team + " stop"));
        var at = p.getLocation();
        list.add(run(p, "Cả team tới chỗ tôi đứng",
            "teamgoto " + team + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ()));
        list.add(run(p, "Dừng di chuyển", "teamgoto " + team + " stop"));
        list.add(cycle("Chế độ mục tiêu", MODES, pick.mode, v -> pick.mode = v));
        list.add(run(p, "Áp mục tiêu " + pick.mode, "teamtargets " + team + " mode " + pick.mode));
        list.add(cycle("Team địch", TEAMS, pick.enemy, v -> pick.enemy = v));
        list.add(run(p, "Đánh team " + pick.enemy, "teamtargets " + team + " addteam " + pick.enemy));
        list.add(run(p, "Bỏ hết team địch", "teamtargets " + team + " clearteams"));
        list.add(cycle("Độ khó team", LEVELS, pick.level, v -> pick.level = v));
        list.add(run(p, "Áp độ khó " + pick.level, "teamdifficulty " + team + " preset " + pick.level));
        list.add(cycle("Kiểu chơi team", STYLES, pick.style, v -> pick.style = v));
        list.add(run(p, "Áp kiểu chơi " + pick.style, "teamplaystyle " + team + " " + pick.style));
        list.add(run(p, "Phát đồ ngẫu nhiên", "teamrandomgear " + team));
        list.add(run(p, "Cài đặt riêng của team (VexBot)", "teamsettings " + team));
        list.add(run(p, "Xoá team " + team, "teamdelete " + team + " confirm"));
        return list;
    }

    /** VexBot không có lệnh gọi thẳng vào team theo tên, nên gọi bot rồi 1 giây sau cho vào team. */
    private void spawn(Player p, String team, int count) {
        var plugin = org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(VexMenu.class);
        for (int i = 0; i < count; i++) {
            String name = team + "_" + (1000 + new Random().nextInt(9000));
            p.performCommand("vexbot spawn " + name);
            Bukkit.getScheduler().runTaskLater(plugin, () -> p.performCommand("vexbot teamjoin " + team + " " + name), 20L);
        }
    }
}
