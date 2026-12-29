package vn.panel;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.*;

import static net.kyori.adventure.text.Component.text;

/**
 * Trận mô phỏng: hai đội bot VexBot có thủ lĩnh và viện binh, bạn chọn một phe hoặc đứng xem.
 * Đồ, máu, vị trí của người chơi được ghi ra file trước khi vào trận và trả lại khi trận kết thúc.
 */
final class Simulator implements Listener {
    private static final String[] TEAMS = {"sima", "simb"};
    private static final int MAX_BOTS = 60;
    private static final int SPAWN_DISTANCE = 30;
    private static final List<String> LEVELS = List.of("easy", "medium", "hard", "expert", "perfect");
    private static final List<Integer> SIZES = List.of(50, 100, 150, 200);

    private static Simulator instance;

    private record Kit(List<ItemStack> armor, ItemStack offhand, List<ItemStack> items, double health) {}
    private record Wave(int after, int soldiers) {}
    private record Side(String name, Map<String, String> leaders, int soldiers, List<Wave> waves) {}
    private record Scenario(String id, String name, boolean defend, int defender, int time, Side[] sides) {}

    private static final class Fighter {
        final int side;
        final String kit;
        final int since;
        boolean joined, dead;

        Fighter(int side, String kit, int since) {
            this.side = side;
            this.kit = kit;
            this.since = since;
        }
    }

    private static final class Battle {
        Scenario scenario;
        CommandSender owner;
        UUID player;          // null khi chỉ đứng xem
        String playerName;
        int playerSide = -1;
        World world;
        final Location[] base = new Location[2];
        final Map<String, Fighter> fighters = new LinkedHashMap<>();
        final List<List<Wave>> waves = new ArrayList<>();
        final int[] deaths = new int[2];
        int ticks, soldierNumber, size;
        String level;
        boolean ready, over, playerDown;
        BossBar bar;
        BukkitTask task;
    }

    private final JavaPlugin plugin;
    private final Map<String, Kit> kits = new HashMap<>();
    private final Map<String, Scenario> scenarios = new LinkedHashMap<>();
    private final Set<UUID> restoring = new HashSet<>();
    private Battle battle;
    private String last = "none"; // trạng thái của trận vừa dọn
    private String level = "hard";
    private int size = 100;

    Simulator(JavaPlugin plugin) {
        this.plugin = plugin;
        instance = this;
        reload();
    }

    /** Người chơi và bot đang ở trong trận: các luật SMP, rớt đồ, combat log bỏ qua họ. */
    static boolean involved(Player p) {
        Battle b = instance == null ? null : instance.battle;
        if (instance != null && instance.restoring.contains(p.getUniqueId())) return true;
        return b != null && (p.getUniqueId().equals(b.player) || b.fighters.containsKey(p.getName()));
    }

    // ------------------------------------------------------------------ cấu hình

    void reload() {
        File file = new File(plugin.getDataFolder(), "simulators.yml");
        if (!file.exists()) plugin.saveResource("simulators.yml", false);
        var yaml = YamlConfiguration.loadConfiguration(file);
        kits.clear();
        scenarios.clear();
        ConfigurationSection section = yaml.getConfigurationSection("kits");
        if (section != null) for (String id : section.getKeys(false)) kits.put(id, kit(section.getConfigurationSection(id)));
        section = yaml.getConfigurationSection("scenarios");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            ConfigurationSection s = section.getConfigurationSection(id);
            if (s == null) continue;
            Side a = side(s.getConfigurationSection("a")), b = side(s.getConfigurationSection("b"));
            Set<String> names = new HashSet<>();
            boolean valid = a != null && b != null;
            if (valid) for (Side side : List.of(a, b)) for (String name : side.leaders().keySet())
                valid &= name.matches("[A-Za-z0-9_]{1,16}") && names.add(name.toLowerCase(Locale.ROOT));
            if (!valid) {
                plugin.getLogger().warning("simulators.yml: bỏ qua trận " + id + " (thiếu phe a/b hoặc tên thủ lĩnh sai)");
                continue;
            }
            scenarios.put(id, new Scenario(id, s.getString("name", id), "defend".equalsIgnoreCase(s.getString("mode")),
                "b".equalsIgnoreCase(s.getString("defender")) ? 1 : 0, Math.max(30, s.getInt("time", 300)),
                new Side[]{a, b}));
        }
    }

    private static Side side(ConfigurationSection s) {
        if (s == null) return null;
        Map<String, String> leaders = new LinkedHashMap<>();
        ConfigurationSection l = s.getConfigurationSection("leaders");
        if (l != null) for (String name : l.getKeys(false)) leaders.put(name, l.getString(name, "leader"));
        List<Wave> waves = new ArrayList<>();
        for (Map<?, ?> wave : s.getMapList("reinforcements"))
            if (wave.get("after") instanceof Number after && wave.get("soldiers") instanceof Number count)
                waves.add(new Wave(after.intValue(), count.intValue()));
        return new Side(s.getString("name", "Phe"), leaders, Math.max(0, s.getInt("soldiers")), waves);
    }

    private Kit kit(ConfigurationSection s) {
        List<ItemStack> armor = new ArrayList<>(), items = new ArrayList<>();
        ItemStack offhand = null;
        double health = 0;
        if (s != null) {
            int protection = s.getInt("protection"), sharpness = s.getInt("sharpness");
            for (String spec : s.getStringList("armor")) {
                ItemStack item = item(spec);
                if (item == null) continue;
                if (protection > 0) item.addUnsafeEnchantment(Enchantment.PROTECTION, protection);
                armor.add(item);
            }
            for (String spec : s.getStringList("items")) {
                ItemStack item = item(spec);
                if (item == null) continue;
                String type = item.getType().name();
                if (sharpness > 0 && (type.endsWith("_SWORD") || type.endsWith("_AXE")))
                    item.addUnsafeEnchantment(Enchantment.SHARPNESS, sharpness);
                items.add(item);
            }
            offhand = item(s.getString("offhand", ""));
            health = s.getDouble("health");
        }
        return new Kit(armor, offhand, items, health);
    }

    private ItemStack item(String spec) {
        if (spec == null || spec.isBlank()) return null;
        String[] parts = spec.trim().split("\\s+");
        Material type = Material.matchMaterial(parts[0]);
        if (type == null) {
            plugin.getLogger().warning("simulators.yml: không có vật phẩm " + parts[0]);
            return null;
        }
        int amount = 1;
        if (parts.length > 1 && parts[1].matches("\\d{1,2}")) amount = Math.max(1, Integer.parseInt(parts[1]));
        return new ItemStack(type, Math.min(amount, type.getMaxStackSize()));
    }

    private void wear(Player p, String id) {
        Kit kit = kits.get(id);
        var inventory = p.getInventory();
        inventory.clear();
        if (kit == null) return;
        for (ItemStack piece : kit.armor()) {
            String type = piece.getType().name();
            if (type.endsWith("_HELMET")) inventory.setHelmet(piece.clone());
            else if (type.endsWith("_CHESTPLATE")) inventory.setChestplate(piece.clone());
            else if (type.endsWith("_LEGGINGS")) inventory.setLeggings(piece.clone());
            else if (type.endsWith("_BOOTS")) inventory.setBoots(piece.clone());
        }
        int slot = 0;
        for (ItemStack item : kit.items()) if (slot < 36) inventory.setItem(slot++, item.clone());
        if (kit.offhand() != null) inventory.setItemInOffHand(kit.offhand().clone());
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (kit.health() > 0 && max != null) max.setBaseValue(kit.health());
        if (max != null) p.setHealth(max.getValue());
    }

    // ------------------------------------------------------------------ menu và lệnh

    List<String> scenarioIds() { return new ArrayList<>(scenarios.keySet()); }

    List<BotModule.SettingEntry> entries(Player p) {
        List<BotModule.SettingEntry> list = new ArrayList<>();
        if (!VexMenu.available()) {
            list.add(new BotModule.SettingEntry("Cần cài VexBot", "Trận mô phỏng dùng bot của VexBot", null, () -> {}));
            return list;
        }
        if (battle != null) list.add(new BotModule.SettingEntry("Dừng trận đang chạy", battle.scenario.name(), null,
            () -> stop(p)));
        list.add(new BotModule.SettingEntry("Độ khó bot: " + level, "Bấm để đổi: " + String.join(", ", LEVELS), null,
            () -> level = LEVELS.get((LEVELS.indexOf(level) + 1) % LEVELS.size())));
        list.add(new BotModule.SettingEntry("Quân số: " + size + "%", "Máy yếu thì để 50%", null,
            () -> size = SIZES.get((SIZES.indexOf(size) + 1) % SIZES.size())));
        for (Scenario s : scenarios.values()) {
            String goal = s.defend() ? s.sides()[s.defender()].name() + " cầm cự " + s.time() + " giây"
                : "Diệt sạch phe địch trong " + s.time() + " giây";
            for (int i = 0; i < 2; i++) {
                int side = i;
                list.add(new BotModule.SettingEntry(s.name() + " · chơi " + s.sides()[i].name(), goal, null,
                    () -> { start(p, p, s.id(), side); Screens.close(p); }));
            }
            list.add(new BotModule.SettingEntry(s.name() + " · đứng xem", goal, null,
                () -> { start(p, null, s.id(), -1); Screens.close(p); }));
        }
        return list;
    }

    /** /kz sim &lt;trận&gt; [a|b|xem] | stop | reload */
    void command(Player p, String[] args) {
        String first = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (first.equals("stop")) stop(p);
        else if (first.equals("reload")) {
            reload();
            p.sendMessage(text("Đã đọc lại simulators.yml: " + scenarios.size() + " trận", NamedTextColor.GREEN));
        } else if (scenarios.containsKey(first)) {
            String side = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "a";
            if (side.equals("xem")) start(p, null, first, -1);
            else start(p, p, first, side.equals("b") ? 1 : 0);
        } else p.sendMessage(text("/kz sim <" + String.join("|", scenarios.keySet()) + "> [a|b|xem] · /kz sim stop",
            NamedTextColor.YELLOW));
    }

    // ------------------------------------------------------------------ bắt đầu trận

    boolean start(CommandSender owner, Player player, String id, int playerSide) {
        Scenario s = scenarios.get(id);
        if (s == null || !VexMenu.available()) {
            owner.sendMessage(text(s == null ? "Không có trận " + id : "Trận mô phỏng cần cài VexBot", NamedTextColor.RED));
            return false;
        }
        if (battle != null) {
            owner.sendMessage(text("Đang có trận khác, dùng /kz sim stop trước", NamedTextColor.RED));
            return false;
        }
        if (player != null && (player.isDead() || saveFile(player.getUniqueId()).exists())) {
            owner.sendMessage(text("Chưa vào trận được: hãy hồi sinh hoặc vào lại server để nhận đồ cũ", NamedTextColor.RED));
            return false;
        }
        Battle b = new Battle();
        b.scenario = s;
        b.owner = owner;
        b.size = size;
        b.level = level;
        Location origin = owner instanceof Player o ? o.getLocation() : Bukkit.getWorlds().get(0).getSpawnLocation();
        b.world = origin.getWorld();
        var facing = origin.getDirection().setY(0);
        if (facing.lengthSquared() < 0.01) facing.setX(0).setZ(1);
        facing.normalize();
        int near = playerSide < 0 ? 0 : playerSide;
        // đứng xem thì hai phe nằm phía trước, cách người xem một đoạn
        Location first = origin.clone().add(facing.clone().multiply(player == null ? 6 : 0));
        b.base[near] = first;
        b.base[1 - near] = first.clone().add(facing.clone().multiply(SPAWN_DISTANCE));
        b.base[near].setDirection(facing);
        b.base[1 - near].setDirection(facing.clone().multiply(-1));

        if (player != null) {
            if (!save(player)) {
                owner.sendMessage(text("Không ghi được đồ của bạn ra file nên không bắt đầu trận", NamedTextColor.RED));
                return false;
            }
            b.player = player.getUniqueId();
            b.playerName = player.getName();
            b.playerSide = playerSide;
        }
        battle = b;

        for (String team : TEAMS) run(b, "teamcreate " + team);
        if (player != null) {
            String old = VexBridge.teamOf(player.getName());
            if (old != null) VexBridge.removePlayer(old, player.getName());
            VexBridge.addPlayer(TEAMS[playerSide], player.getName());
            player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
            player.setGameMode(GameMode.SURVIVAL);
            wear(player, "player");
            player.setFoodLevel(20);
            player.setSaturation(20f);
        }
        for (int i = 0; i < 2; i++) {
            Side side = s.sides()[i];
            List<Map.Entry<String, String>> leaders = new ArrayList<>(side.leaders().entrySet());
            // thủ lĩnh đầu tiên của phe người chơi chính là người chơi
            if (i == b.playerSide && !leaders.isEmpty()) leaders.remove(0);
            int number = 0;
            for (var leader : leaders) spawn(b, i, leader.getKey(), leader.getValue(), number++, 0);
            int soldiers = scaled(b, side.soldiers());
            for (int n = 0; n < soldiers; n++) spawnSoldier(b, i, number++, 0);
            b.waves.add(new ArrayList<>(side.waves()));
        }
        b.bar = BossBar.bossBar(text(s.name()), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        if (owner instanceof Player o) {
            o.showBossBar(b.bar);
            o.showTitle(Title.title(text(s.name(), NamedTextColor.GOLD),
                text(b.playerSide < 0 ? "Bạn đang đứng xem" : "Bạn chơi " + s.sides()[b.playerSide].name())));
        }
        b.task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        return true;
    }

    private static int scaled(Battle b, int soldiers) {
        return Math.round(soldiers * b.size / 100f);
    }

    private void spawnSoldier(Battle b, int side, int place, int back) {
        spawn(b, side, (side == 0 ? "Linh_A" : "Linh_B") + (++b.soldierNumber), "soldier", place, back);
    }

    /** Xếp hàng 5 người, hàng sau lùi ra xa phe địch. */
    private void spawn(Battle b, int side, String name, String kit, int place, int back) {
        if (b.fighters.values().stream().filter(f -> !f.dead).count() >= MAX_BOTS) return;
        VexBridge.despawn(name);
        Location base = b.base[side];
        var forward = base.getDirection().setY(0).normalize();
        var sideways = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX());
        Location at = base.clone()
            .add(sideways.multiply((place % 5 - 2) * 2))
            .subtract(forward.multiply(2 + back + (place / 5) * 2));
        int y = safeY(b.world, at.getBlockX(), at.getBlockY(), at.getBlockZ());
        b.fighters.put(name, new Fighter(side, kit, b.ticks));
        run(b, String.format(Locale.US, "spawn %s %.1f %d %.1f", name, at.getBlockX() + 0.5, y, at.getBlockZ() + 0.5));
    }

    private static int safeY(World world, int x, int y, int z) {
        for (int step = 0; step <= 20; step++) {
            int at = y + (step % 2 == 0 ? step / 2 : -(step / 2 + 1));
            if (world.getBlockAt(x, at - 1, z).getType().isSolid() && world.getBlockAt(x, at, z).isPassable()
                    && world.getBlockAt(x, at + 1, z).isPassable()) return at;
        }
        return world.getHighestBlockYAt(x, z) + 1;
    }

    private void run(Battle b, String command) {
        // chạy dưới quyền server, đúng thế giới của trận; có người xem thì không spam chat của op
        VexBridge.runIn(b.world, command, b.owner instanceof Player);
    }

    // ------------------------------------------------------------------ mỗi giây

    private void tick() {
        Battle b = battle;
        if (b == null || b.over) return;
        b.ticks++;
        List<String> arrived = new ArrayList<>();
        int pending = 0;
        for (var entry : b.fighters.entrySet()) {
            Fighter f = entry.getValue();
            if (f.dead) continue;
            Player bot = VexBridge.bot(entry.getKey());
            if (!f.joined) {
                if (bot != null && b.ticks > f.since) {
                    VexBridge.addBot(TEAMS[f.side], entry.getKey());
                    wear(bot, f.kit);
                    f.joined = true;
                    arrived.add(entry.getKey());
                } else if (b.ticks - f.since > 15) {
                    f.dead = true; // VexBot không gọi ra được
                    plugin.getLogger().warning("Trận mô phỏng: không gọi được bot " + entry.getKey());
                } else pending++;
            } else if (bot == null || bot.isDead()) {
                fallen(b, entry.getKey(), f);
            }
        }
        if (!arrived.isEmpty()) command(b);
        if (!b.ready) {
            if (pending > 0) return;
            b.ready = true;
            b.ticks = 0;
            if (b.fighters.values().stream().noneMatch(f -> f.joined)) {
                b.owner.sendMessage(text("VexBot không gọi được bot nào, huỷ trận", NamedTextColor.RED));
                finish(false);
                return;
            }
        }
        for (int i = 0; i < 2; i++) {
            Iterator<Wave> waves = b.waves.get(i).iterator();
            while (waves.hasNext()) {
                Wave wave = waves.next();
                if (b.ticks < wave.after()) continue;
                waves.remove();
                int count = scaled(b, wave.soldiers());
                for (int n = 0; n < count; n++) spawnSoldier(b, i, n, 6);
                announce(b, "Viện binh của " + b.scenario.sides()[i].name() + " đã đến!", NamedTextColor.AQUA);
            }
        }
        judge(b);
    }

    /** Đặt hai phe coi nhau là địch. */
    private void command(Battle b) {
        for (int i = 0; i < 2; i++) {
            run(b, "teamdifficulty " + TEAMS[i] + " preset " + b.level);
            run(b, "teamtargets " + TEAMS[i] + " addteam " + TEAMS[1 - i]);
            run(b, "teamtargets " + TEAMS[i] + " mode teams");
        }
    }

    private int alive(Battle b, int side) {
        int count = (int) b.fighters.values().stream().filter(f -> f.side == side && !f.dead).count();
        if (b.playerSide == side && !b.playerDown) count++;
        return count;
    }

    private void judge(Battle b) {
        Scenario s = b.scenario;
        int a = alive(b, 0), c = alive(b, 1);
        int left = Math.max(0, s.time() - b.ticks);
        b.bar.name(text(s.sides()[0].name() + " " + a + "  ⚔  " + c + " " + s.sides()[1].name()
            + "  ·  " + String.format("%02d:%02d", left / 60, left % 60)));
        b.bar.progress(Math.max(0f, Math.min(1f, left / (float) s.time())));
        boolean aOut = a == 0 && b.waves.get(0).isEmpty(), bOut = c == 0 && b.waves.get(1).isEmpty();
        if (b.playerDown) end(b, 1 - b.playerSide, "Bạn đã gục");
        else if (aOut || bOut) end(b, aOut && bOut ? -1 : aOut ? 1 : 0, "Một phe đã bị diệt");
        else if (left == 0) end(b, s.defend() ? s.defender() : a == c ? -1 : a > c ? 0 : 1, "Hết giờ");
    }

    private void end(Battle b, int winner, String reason) {
        b.over = true;
        String result = winner < 0 ? "Hoà" : b.playerSide < 0 ? b.scenario.sides()[winner].name() + " thắng"
            : winner == b.playerSide ? "Chiến thắng!" : "Thất bại";
        announce(b, result + " · " + reason, winner == b.playerSide ? NamedTextColor.GREEN : NamedTextColor.GOLD);
        if (b.owner instanceof Player o) o.showTitle(Title.title(text(result, NamedTextColor.GOLD), text(reason)));
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (battle == b) finish(false); }, 100L);
    }

    private void announce(Battle b, String message, NamedTextColor color) {
        b.owner.sendMessage(text("[Trận] " + message, color));
    }

    private void fallen(Battle b, String name, Fighter f) {
        if (f.dead) return;
        f.dead = true;
        b.deaths[f.side]++;
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (battle == b) VexBridge.despawn(name); }, 10L);
    }

    void stop(CommandSender sender) {
        if (battle == null) sender.sendMessage(text("Không có trận nào đang chạy", NamedTextColor.YELLOW));
        else {
            finish(false);
            sender.sendMessage(text("Đã dừng trận", NamedTextColor.GREEN));
        }
    }

    /** Dọn bot, giải tán đội và trả đồ. */
    private void finish(boolean shuttingDown) {
        Battle b = battle;
        if (b == null) return;
        last = status();
        if (b.task != null) b.task.cancel();
        if (b.owner instanceof Player o) o.hideBossBar(b.bar);
        for (String name : b.fighters.keySet()) VexBridge.despawn(name);
        Player p = b.player == null ? null : Bukkit.getPlayer(b.player);
        // còn chết thì trả đồ khi hồi sinh
        if (p != null && !p.isDead()) restore(p);
        for (String team : TEAMS) {
            if (shuttingDown) VexBridge.deleteTeam(team);
            else run(b, "teamdelete " + team + " confirm");
        }
        battle = null;
    }

    void disable() { finish(true); }

    /** "tổng số bot / đã vào đội / đã ngã mỗi phe", dùng cho lệnh thử trên console. */
    String status() {
        Battle b = battle;
        if (b == null) return "none";
        long joined = b.fighters.values().stream().filter(f -> f.joined).count();
        return "bots=" + b.fighters.size() + " joined=" + joined + " deaths=" + b.deaths[0] + "/" + b.deaths[1]
            + " ticks=" + b.ticks;
    }

    String lastStatus() { return last; }

    List<String> botNames() { return battle == null ? List.of() : new ArrayList<>(battle.fighters.keySet()); }

    // ------------------------------------------------------------------ lưu và trả đồ

    private File saveFile(UUID id) {
        return new File(plugin.getDataFolder(), "sim-saves/" + id + ".yml");
    }

    private boolean save(Player p) {
        p.closeInventory(); // để đồ đang cầm trên chuột hay trong ô chế tạo quay về túi
        var yaml = new YamlConfiguration();
        yaml.set("items", Base64.getEncoder().encodeToString(
            ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
        yaml.set("health", p.getHealth());
        yaml.set("food", p.getFoodLevel());
        yaml.set("saturation", (double) p.getSaturation());
        yaml.set("gamemode", p.getGameMode().name());
        yaml.set("location", p.getLocation());
        yaml.set("team", VexBridge.teamOf(p.getName()));
        yaml.set("effects", new ArrayList<>(p.getActivePotionEffects()));
        try {
            yaml.save(saveFile(p.getUniqueId()));
            return true;
        } catch (IOException ex) {
            plugin.getLogger().severe("Không ghi được sim-saves: " + ex);
            return false;
        }
    }

    private void restore(Player p) {
        File file = saveFile(p.getUniqueId());
        if (!file.exists()) return;
        var yaml = YamlConfiguration.loadConfiguration(file);
        String items = yaml.getString("items");
        if (items == null) return;
        restoring.add(p.getUniqueId());
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(items)));
        p.getActivePotionEffects().forEach(effect -> p.removePotionEffect(effect.getType()));
        for (Object effect : yaml.getList("effects", List.of()))
            if (effect instanceof PotionEffect potion) p.addPotionEffect(potion);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        double health = yaml.getDouble("health", 20);
        if (max != null) health = Math.min(health, max.getValue());
        p.setHealth(Math.max(1, health));
        p.setFoodLevel(yaml.getInt("food", 20));
        p.setSaturation((float) yaml.getDouble("saturation", 5));
        p.setFireTicks(0);
        try {
            p.setGameMode(GameMode.valueOf(yaml.getString("gamemode", "SURVIVAL")));
        } catch (IllegalArgumentException ignored) {
        }
        Location back = yaml.getLocation("location");
        if (back != null && back.getWorld() != null) p.teleport(back);
        if (VexMenu.available()) {
            for (String team : TEAMS) VexBridge.removePlayer(team, p.getName());
            String old = yaml.getString("team");
            if (old != null) VexBridge.addPlayer(old, p.getName());
        }
        if (!file.delete()) plugin.getLogger().warning("Không xoá được " + file);
        restoring.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------------ sự kiện

    private boolean fighting(Player p) {
        return battle != null && p.getUniqueId().equals(battle.player);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Battle b = battle;
        if (b == null) return;
        Player p = e.getPlayer();
        Fighter f = b.fighters.get(p.getName());
        if (f == null && !p.getUniqueId().equals(b.player)) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.setKeepInventory(true);
        e.setKeepLevel(true);
        if (f != null && f.joined) fallen(b, p.getName(), f);
        if (p.getUniqueId().equals(b.player)) b.playerDown = true;
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!saveFile(p.getUniqueId()).exists()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (fighting(p) && !battle.over && !battle.playerDown) return;
            if (p.isOnline()) restore(p);
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!saveFile(p.getUniqueId()).exists()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !p.isDead() && !fighting(p)) restore(p);
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR) // sau combat log, để không làm rơi đồ thật
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        boolean owner = battle != null && p.equals(battle.owner);
        if (fighting(p) || owner) finish(false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (fighting(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && fighting(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p && fighting(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onUseEntity(PlayerInteractEntityEvent e) {
        if (fighting(e.getPlayer()) && !(e.getRightClicked() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (fighting(e.getPlayer())) e.setCancelled(true);
    }
}
