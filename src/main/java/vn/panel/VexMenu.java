package vn.panel;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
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
            VexBridge.addPlayer(team, owner);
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

    static final List<String> ARMORS = List.of("netherite", "diamond", "iron");
    static final List<String> GEARS = List.of("vương quốc", "túi đồ thủ lĩnh", "ngẫu nhiên", "không đồ");
    private static final List<String> COLOURS = List.of("đội thủ lĩnh", "red", "blue", "green", "yellow");

    /** Lựa chọn khi gọi vương quốc. gear khác bốn giá trị trong GEARS thì là tên kit VexBot. */
    static final class Muster {
        String armor = "netherite", level = "hard", team = "đội thủ lĩnh", gear = "vương quốc";
        UUID leader;
        final Set<String> stay = new HashSet<>();
    }

    private static final Map<UUID, Muster> musters = new HashMap<>();

    private static Muster muster(Player p) {
        return musters.computeIfAbsent(p.getUniqueId(), id -> new Muster());
    }

    /** /kz kingdom <tên> [netherite|diamond|iron] [độ khó] [đội] [myinv|none|tên kit] */
    static void kingdomCommand(Player p, List<String> members, String[] args) {
        Muster m = muster(p);
        for (int i = 2; i < args.length; i++) {
            String word = args[i].toLowerCase(Locale.ROOT);
            if (ARMORS.contains(word)) m.armor = word;
            else if (word.equals("normal")) m.level = "medium";
            else if (LEVELS.contains(word)) m.level = word;
            else if (COLOURS.contains(word)) m.team = word;
            else if (word.equals("myinv")) m.gear = GEARS.get(1);
            else if (word.equals("none")) m.gear = GEARS.get(3);
            else if (word.equals("default")) m.gear = GEARS.get(0);
            else m.gear = args[i];
        }
        summon(p, p, members, m);
    }

    CastScreen kingdomScreen(Player p, ServerPanel.View view, String kingdom, List<String> members) {
        Muster m = muster(p);
        Player chosen = m.leader == null ? null : Bukkit.getPlayer(m.leader);
        Player leader = chosen == null ? p : chosen;
        List<CastScreen.Entry> entries = new ArrayList<>();
        for (String name : members)
            entries.add(new CastScreen.Entry(name, name, m.stay.contains(name) ? "ở nhà" : "", () -> {
                if (!m.stay.remove(name)) m.stay.add(name);
            }));
        CastScreen.Entry head = new CastScreen.Entry(leader.getName(), "Thủ lĩnh", leader == p ? "Bạn" : leader.getName(),
            () -> view.screen = () -> leaderScreen(p, view, kingdom, members));
        List<CastScreen.Option> options = List.of(
            option("Đồ: " + m.gear, "Bộ đồ quân mang", () -> m.gear = next(GEARS, m.gear)),
            option("Giáp: " + m.armor, "Dùng khi đồ là 'vương quốc'", () -> m.armor = next(ARMORS, m.armor)),
            option("Độ khó: " + m.level, "Áp cho cả đội", () -> m.level = next(LEVELS, m.level)),
            option("Đội: " + m.team, "Đội quân sẽ vào", () -> m.team = next(COLOURS, m.team)),
            new CastScreen.Option("▶ Gọi vương quốc", "Gọi " + (members.size() - m.stay.size()) + " bot", true,
                () -> summon(p, leader, members, m)));
        return new CastScreen("Vương quốc " + kingdom, "Bấm vào tên để cho ở nhà. Bấm Thủ lĩnh để giao cho người khác.",
            List.of(new CastScreen.Group("Người dẫn đầu", List.of(head)), new CastScreen.Group("Quân", entries)),
            options, () -> view.screen = null);
    }

    private CastScreen leaderScreen(Player p, ServerPanel.View view, String kingdom, List<String> members) {
        Runnable back = () -> {
            view.find = "";
            view.screen = () -> kingdomScreen(p, view, kingdom, members);
        };
        List<CastScreen.Entry> entries = new ArrayList<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (FakeBot.is(other) || (available() && VexBridge.bot(other.getName()) != null)) continue;
            entries.add(new CastScreen.Entry(other.getName(), other.getName(), "", () -> {
                muster(p).leader = other.getUniqueId();
                back.run();
            }));
        }
        return new CastScreen("Ai làm thủ lĩnh?", "Quân đi theo và không đánh người này.",
            List.of(new CastScreen.Group("Người chơi đang online", entries)), List.of(), back);
    }

    private static CastScreen.Option option(String label, String tooltip, Runnable click) {
        return new CastScreen.Option(label, tooltip, false, click);
    }

    private static String next(List<String> values, String current) {
        return values.get((values.indexOf(current) + 1) % values.size());
    }

    /** Gọi quân cạnh thủ lĩnh, chờ bot ra rồi cho vào đội và phát đồ. */
    static String summon(CommandSender sender, Player leader, List<String> members, Muster m) {
        String old = VexBridge.teamOf(leader.getName());
        String team;
        if (m.team.equals(COLOURS.get(0))) team = joinOwner(sender, leader.getName());
        else {
            team = m.team;
            if (!team.equals(old)) {
                if (old != null) VexBridge.removePlayer(old, leader.getName());
                vex(sender, "teamcreate " + team);
                VexBridge.addPlayer(team, leader.getName());
            }
        }
        List<String> waiting = new ArrayList<>(members);
        waiting.removeIf(m.stay::contains);
        var at = leader.getLocation();
        int place = 0;
        for (String name : waiting) {
            VexBridge.runIn(at.getWorld(), String.format(Locale.US, "spawn %s %.1f %d %.1f", name,
                at.getX() + (place % 5 - 2), at.getBlockY(), at.getZ() + 2 + place / 5), sender instanceof Player);
            place++;
        }
        String armor = m.armor, gear = m.gear, level = m.level;
        int[] tries = {0};
        Bukkit.getScheduler().runTaskTimer(org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(VexMenu.class), task -> {
            for (Iterator<String> it = waiting.iterator(); it.hasNext(); ) {
                String name = it.next();
                Player bot = VexBridge.bot(name);
                if (bot == null) continue;
                VexBridge.addBot(team, name);
                equip(sender, bot, leader, gear, armor);
                it.remove();
            }
            if (!waiting.isEmpty() && ++tries[0] < 30) return;
            task.cancel();
            vex(sender, "teamdifficulty " + team + " preset " + level);
            vex(sender, "teamfollow " + team + " " + leader.getName());
        }, 20L, 10L);
        return team;
    }

    private static void equip(CommandSender sender, Player bot, Player leader, String gear, String armor) {
        var inventory = bot.getInventory();
        if (gear.equals(GEARS.get(0))) {
            String prefix = armor.toUpperCase(Locale.ROOT) + "_";
            inventory.clear();
            inventory.setHelmet(new ItemStack(Material.valueOf(prefix + "HELMET")));
            inventory.setChestplate(new ItemStack(Material.valueOf(prefix + "CHESTPLATE")));
            inventory.setLeggings(new ItemStack(Material.valueOf(prefix + "LEGGINGS")));
            inventory.setBoots(new ItemStack(Material.valueOf(prefix + "BOOTS")));
            inventory.setItem(0, new ItemStack(Material.valueOf(prefix + "SWORD")));
            inventory.setItem(1, new ItemStack(Material.valueOf(prefix + "AXE")));
            inventory.setItem(2, new ItemStack(Material.COOKED_BEEF, 16));
            inventory.setItemInOffHand(new ItemStack(Material.SHIELD));
        } else if (gear.equals(GEARS.get(1))) {
            inventory.setContents(Arrays.stream(leader.getInventory().getContents())
                .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new));
        } else if (gear.equals(GEARS.get(2))) VexBridge.randomGear(bot);
        else if (gear.equals(GEARS.get(3))) inventory.clear();
        else vex(sender, "givekit " + gear + " " + bot.getName());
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

    List<BotModule.SettingEntry> bots(Player p, ServerPanel.View view) {
        Pick pick = pick(p);
        List<BotModule.SettingEntry> list = new ArrayList<>();
        list.add(run(p, "Gọi 1 bot", "spawn"));
        list.add(run(p, "Gọi 5 bot", "mass_spawn 5"));
        list.add(run(p, "Gọi 10 bot đồ ngẫu nhiên", "mass_spawn 10 randomgear"));
        list.add(run(p, "Xoá hết bot", "kill"));
        list.add(new BotModule.SettingEntry("Cần cổng Portal Army", "Cần cổng null của VexBot", null, () -> portalRod(p)));
        list.add(new BotModule.SettingEntry("Null Totem", "Totem Of Null của VexBot", null, () -> nullTotem(p)));
        for (String kingdom : List.of("null", "soulkeepers", "guards"))
            list.add(new BotModule.SettingEntry("Vương quốc " + kingdom, "Chọn thủ lĩnh, đồ, độ khó, đội", null,
                () -> {
                    var scenes = ((ServerPanel) org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(VexMenu.class))
                        .botModule().scenes();
                    view.find = "";
                    view.screen = () -> kingdomScreen(p, view, kingdom, scenes.members(kingdom));
                }));
        list.add(run(p, "Bot đứng yên", "movement freeze"));
        list.add(run(p, "Bot đi tiếp", "movement unfreeze"));
        list.add(cycle("Độ khó", LEVELS, pick.level, v -> pick.level = v));
        list.add(run(p, "Áp độ khó " + pick.level + " cho mọi bot", "difficulty preset " + pick.level));
        list.add(cycle("Kiểu chơi", STYLES, pick.style, v -> pick.style = v));
        list.add(run(p, "Áp kiểu chơi " + pick.style + " cho mọi bot", "playstyle " + pick.style + " all"));
        return list;
    }
}
