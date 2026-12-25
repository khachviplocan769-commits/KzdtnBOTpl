package vn.panel;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.bukkit.entity.minecart.ExplosiveMinecart;

import java.util.*;

final class BotModule implements Listener, CommandExecutor, TabCompleter {

    private final JavaPlugin plugin;
    private final KitManager kits;
    private final NamePoolManager namePool;
    private final Map<UUID, String> lastEditedKit = new HashMap<>();

    BotModule(JavaPlugin plugin) {
        this.plugin = plugin;
        this.kits = new KitManager(plugin);
        this.namePool = new NamePoolManager(plugin);
        registerBuiltInTeams();
        loadTeamData();
    }

    private Server getServer() { return plugin.getServer(); }

    static final class Team {
        static final Team RED = new Team("red", NamedTextColor.RED, Color.RED, Material.RED_WOOL);
        static final Team BLUE = new Team("blue", NamedTextColor.BLUE, Color.BLUE, Material.BLUE_WOOL);
        static final Team GREEN = new Team("green", NamedTextColor.GREEN, Color.LIME, Material.LIME_WOOL);
        static final Team YELLOW = new Team("yellow", NamedTextColor.YELLOW, Color.YELLOW, Material.YELLOW_WOOL);
        final String name; final NamedTextColor text; final Color dye; final Material wool;
        Team(String name, NamedTextColor text, Color dye, Material wool) {
            this.name = name; this.text = text; this.dye = dye; this.wool = wool;
        }
        @Override public String toString() { return name; }
    }

    // cooldown: tick giữa 2 đòn; crit: tỉ lệ nhảy chém; miss: đánh trượt; reaction: tick phản xạ
    enum Level {
        EASY(20, 0.1, 0, 0.35, 12, 0f), NORMAL(14, 0.3, 2, 0.15, 6, 0.6f),
        HARD(13, 0.7, 4, 0.05, 3, 0.9f), PERFECT(13, 1.0, 6, 0.0, 0, 1f);
        final int cooldown; final double crit; final int apples; final double miss; final int reaction; final float strafe;
        Level(int c, double cr, int a, double m, int r, float s) {
            cooldown = c; crit = cr; apples = a; miss = m; reaction = r; strafe = s;
        }
    }

    enum CombatMode { SWORD, MACE, SPEAR, ELY, PEARL, CART }
    enum TeamRole { ASSAULT, SUPPORT, GUARD }
    enum Technique { STUN_SLAM, SPEAR_REACH, MACE_SWAP, JUMP_RESET, ELY_MACE, ELY_SPEAR, CART_CROSSBOW, CART_BOW, SPEAR_SWAP }

    enum Gear {
        IRON(Material.IRON_SWORD), DIAMOND(Material.DIAMOND_SWORD), NETHERITE(Material.NETHERITE_SWORD);
        final Material sword;
        Gear(Material s) { sword = s; }
        Material armor(String part) { return Material.valueOf(name() + "_" + part); }
    }

    static final class Settings {
        int count;
        Team botTeam;
        Level level;
        Gear gear;
        boolean follow;
        boolean bow;
        CombatMode mode;
        Level techLevel;

        Settings(JavaPlugin plugin) {
            var config = plugin.getConfig();
            count = Math.max(1, Math.min(10, config.getInt("bot.count", 3)));
            botTeam = Team.BLUE;
            level = enumValue(Level.class, config.getString("bot.level"), Level.PERFECT);
            gear = enumValue(Gear.class, config.getString("bot.gear"), Gear.DIAMOND);
            follow = config.getBoolean("bot.follow", true);
            bow = config.getBoolean("bot.bow", config.getBoolean("bot.useBows", true));
            mode = enumValue(CombatMode.class, config.getString("bot.mode"), CombatMode.SWORD);
            techLevel = enumValue(Level.class, config.getString("bot.techLevel"), Level.NORMAL);
        }

        private static <E extends Enum<E>> E enumValue(Class<E> type, String raw, E fallback) {
            if (raw == null) return fallback;
            try { return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ex) { return fallback; }
        }
    }

    private record NavPos(int x, int y, int z) {}
    private record NavNode(NavPos pos, double cost, double score, NavNode parent) {}

    static final class Bot {
        FakeBot fake; Player mob; UUID owner; Team team; TeamRole role = TeamRole.ASSAULT; Level level;
        int cooldown, apples, eating, shootDelay, guard, seen, draw, strafe = 1;
        UUID revenge;
        Vector push;
        UUID threat;
        UUID followTarget;
        UUID lookTarget;
        Location moveTarget;
        Location formationTarget;
        boolean bow;
        Material sword;
        Gear gear;
        CombatMode mode = CombatMode.SWORD;
        Level techLevel = Level.NORMAL;
        final EnumSet<Technique> techniques = EnumSet.noneOf(Technique.class);
        int pearlCooldown, cartCooldown, macePhase, jumpResetTicks;
        int jumpCooldown, projectileDodgeCooldown;
        int comboWindow, comboHits, wTapTicks, counterWindow;
        UUID comboTarget, counterTarget;
        int totemSwapTicks;
        ItemStack savedOffhand;
        boolean totemSwapActive;
        Location navGoal;
        Location navWaypoint;
        int navRepathCooldown;
        boolean critPending;
        int thinkOffset;
        boolean maceEnabled, spearEnabled, cartEnabled, elyEnabled, elyMaceEnabled, elySpearEnabled;
        ItemStack head, shirt;
        boolean netherUnit;
        boolean hornInvisible;
        Location hornScatterTarget;
            }

    private static final int MAX_BOTS = 200;
    private final Map<UUID, Bot> bots = new HashMap<>();
    // Team focus: các bot cùng đội ưu tiên hội quân đánh chung một mục tiêu hợp lệ.
    private final Map<Team, UUID> teamFocusTargets = new HashMap<>();
    // Quân Nether cũng dùng chung giới hạn 200 bot toàn server.
    private final Map<UUID, Mob> netherArmy = new HashMap<>();
    private final Map<UUID, UUID> netherArmyOwners = new HashMap<>();
    // Ghast được tạo riêng để chở fake-player bot; key là UUID của bot.
    private final Map<UUID, Ghast> netherGhastMounts = new HashMap<>();
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<String, Team> teamRegistry = new LinkedHashMap<>();
    private final Map<UUID, Settings> settings = new HashMap<>();
    private final Random random = new Random();
    // Cache entity lists per world; scanning every entity for every bot every tick is expensive.
    private final Map<UUID, List<LivingEntity>> nearbyEntitySnapshots = new HashMap<>();
    private long botTick;
    private long entitySnapshotTick = Long.MIN_VALUE;
    private int serial;
    private boolean friendlyFire = false;
    private boolean movementFrozen = false;
    private UUID bossPlayer;
    private UUID bossTarget;
    private boolean protectBoss = true;
    // không có = bình thường, true = mặc giáp, false = cởi giáp và tàng hình
    private final Map<Team, Boolean> hornState = new HashMap<>();

    void enable() {
        getServer().getPluginManager().registerEvents(this, plugin);
        getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void disable() {
        bots.values().forEach(b -> b.fake.remove());
        bots.clear();
        netherArmy.values().forEach(Entity::remove);
        netherArmy.clear();
        netherArmyOwners.clear();
        netherGhastMounts.values().forEach(Entity::remove);
        netherGhastMounts.clear();
    }

    int panelActiveBotCount() { return activeBotCount(); }

    String panelSetting(Player owner, String key) {
        Settings settingsForPlayer = settings.computeIfAbsent(owner.getUniqueId(), ignored -> new Settings(plugin));
        return switch (key) {
            case "count" -> String.valueOf(settingsForPlayer.count);
            case "team" -> teams.getOrDefault(owner.getUniqueId(), settingsForPlayer.botTeam).name;
            case "level" -> settingsForPlayer.level.name();
            case "gear" -> settingsForPlayer.gear.name();
            case "follow" -> String.valueOf(settingsForPlayer.follow);
            case "bow" -> String.valueOf(settingsForPlayer.bow);
            case "autoTarget", "targetPlayers", "targetBots", "targetMobs", "retreat" ->
                String.valueOf(plugin.getConfig().getBoolean("bot." + key));
            default -> "N/A";
        };
    }

    String cyclePanelSetting(Player owner, String key) {
        Settings settingsForPlayer = settings.computeIfAbsent(owner.getUniqueId(), ignored -> new Settings(plugin));
        switch (key) {
            case "count" -> settingsForPlayer.count = settingsForPlayer.count % 10 + 1;
            case "team" -> {
                Team current = teams.getOrDefault(owner.getUniqueId(), settingsForPlayer.botTeam);
                Team selected = nextTeam(current);
                settingsForPlayer.botTeam = selected;
                teams.put(owner.getUniqueId(), selected);
                saveTeamData();
            }
            case "level" -> settingsForPlayer.level = next(settingsForPlayer.level);
            case "gear" -> settingsForPlayer.gear = next(settingsForPlayer.gear);
            case "follow" -> settingsForPlayer.follow = !settingsForPlayer.follow;
            case "bow" -> settingsForPlayer.bow = !settingsForPlayer.bow;
            case "autoTarget", "targetPlayers", "targetBots", "targetMobs", "retreat" -> {
                plugin.getConfig().set("bot." + key, !plugin.getConfig().getBoolean("bot." + key));
                plugin.saveConfig();
            }
            default -> { return "N/A"; }
        }
        return panelSetting(owner, key);
    }

    void panelSpawn(Player owner) {
        Settings selected = settings.computeIfAbsent(owner.getUniqueId(), ignored -> new Settings(plugin));
        summon(owner, selected);
    }

    void panelClear(Player owner) {
        UUID ownerId = owner.getUniqueId();
        for (Bot bot : new ArrayList<>(bots.values())) {
            if (ownerId.equals(bot.owner) && !bot.netherUnit) delete(bot);
        }
        clearNetherArmy(ownerId);
        owner.sendMessage("§eĐã thu hồi toàn bộ bot và quân Nether do bạn triệu hồi.");
    }

    private int activeBotCount() {
        netherArmy.entrySet().removeIf(entry -> {
            if (entry.getValue().isValid() && !entry.getValue().isDead()) return false;
            netherArmyOwners.remove(entry.getKey());
            return true;
        });
        return bots.size() + netherArmy.size();
    }

    boolean isOwnedEntity(UUID ownerId, Entity entity) {
        if (ownerId == null || entity == null) return false;
        if (entity instanceof Player player && ownerId.equals(player.getUniqueId())) return true;
        UUID armyOwner = netherArmyOwners.get(entity.getUniqueId());
        if (ownerId.equals(armyOwner)) return true;
        return bots.values().stream().anyMatch(bot -> ownerId.equals(bot.owner)
            && bot.mob != null && bot.mob.getUniqueId().equals(entity.getUniqueId()));
    }

    void summonNetherArmy(Player owner) { summonNetherArmy(owner, 3); }

    private static final List<String> FORMATION_SHAPES = List.of("CIRCLE", "TRIANGLE", "RECTANGLE", "WALL", "ARROW", "STAR");

    String formationSetting(String key) {
        String path = "bot.formation." + key;
        return switch (key) {
            case "shape" -> plugin.getConfig().getString(path, "CIRCLE");
            case "radius" -> String.valueOf(plugin.getConfig().getDouble(path, 8.0));
            case "spacing" -> String.valueOf(plugin.getConfig().getDouble(path, 2.0));
            case "horn" -> plugin.getConfig().getString(path, "FORMATION_HORN");
            default -> "N/A";
        };
    }

    String cycleFormationSetting(String key) {
        String path = "bot.formation." + key;
        switch (key) {
            case "shape" -> {
                String current = plugin.getConfig().getString(path, "CIRCLE");
                int index = FORMATION_SHAPES.indexOf(current == null ? "CIRCLE" : current.toUpperCase(Locale.ROOT));
                plugin.getConfig().set(path, FORMATION_SHAPES.get((index + 1 + FORMATION_SHAPES.size()) % FORMATION_SHAPES.size()));
            }
            case "radius" -> cycleDouble(path, new double[]{4, 6, 8, 10, 12, 16}, 8.0);
            case "spacing" -> cycleDouble(path, new double[]{1.5, 2.0, 2.5, 3.0, 4.0}, 2.0);
            case "horn" -> {
                String current = plugin.getConfig().getString(path, "FORMATION_HORN");
                plugin.getConfig().set(path, "GOAT_HORN".equalsIgnoreCase(current) ? "FORMATION_HORN" : "GOAT_HORN");
            }
            default -> { return "N/A"; }
        }
        plugin.saveConfig();
        return formationSetting(key);
    }

    private void cycleDouble(String path, double[] values, double fallback) {
        double current = plugin.getConfig().getDouble(path, fallback);
        int index = 0;
        for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - current) < 0.001) index = i;
        plugin.getConfig().set(path, values[(index + 1) % values.length]);
    }

    boolean useGoatHornForFormation() {
        return "GOAT_HORN".equalsIgnoreCase(plugin.getConfig().getString("bot.formation.horn", "FORMATION_HORN"));
    }

    void gatherTeam(Player caller) {
        Team team = teamOf(caller);
        if (team == null) team = settings.computeIfAbsent(caller.getUniqueId(), ignored -> new Settings(plugin)).botTeam;
        final Team selectedTeam = team;
        List<Bot> members = bots.values().stream()
            .filter(bot -> bot.team == selectedTeam && bot.mob.isValid() && !bot.mob.isDead()
                && bot.mob.getWorld().equals(caller.getWorld())
                && !netherGhastMounts.containsKey(bot.mob.getUniqueId()))
            .sorted(Comparator.comparing(bot -> bot.mob.getUniqueId()))
            .toList();
        if (members.isEmpty()) {
            caller.sendActionBar(text("Đội " + selectedTeam.name + " không có bot ở thế giới này.", NamedTextColor.RED));
            return;
        }
        if (members.stream().allMatch(bot -> bot.formationTarget != null)) {
            members.forEach(bot -> bot.formationTarget = null);
            caller.sendActionBar(text("Đội " + selectedTeam.name + " đã giải tán đội hình.", selectedTeam.text));
            return;
        }
        Location center = caller.getLocation().clone();
        Vector forward = center.getDirection().setY(0);
        if (forward.lengthSquared() < 0.001) forward = new Vector(0, 0, 1);
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        String shape = formationSetting("shape").toUpperCase(Locale.ROOT);
        double radius = Math.max(2.0, Math.min(24.0, plugin.getConfig().getDouble("bot.formation.radius", 8.0)));
        double spacing = Math.max(1.0, Math.min(6.0, plugin.getConfig().getDouble("bot.formation.spacing", 2.0)));
        for (int i = 0; i < members.size(); i++) {
            Vector offset = formationOffset(shape, i, members.size(), radius, spacing);
            Location target = center.clone().add(right.clone().multiply(offset.getX()))
                .add(forward.clone().multiply(offset.getZ()));
            int blockX = target.getBlockX(), blockZ = target.getBlockZ();
            if (target.getWorld().isChunkLoaded(blockX >> 4, blockZ >> 4)) {
                target.setY(target.getWorld().getHighestBlockYAt(blockX, blockZ) + 1);
                if (!target.getBlock().isPassable() || !target.clone().add(0, 1, 0).getBlock().isPassable()) {
                    target.setY(center.getY());
                }
            } else target.setY(center.getY());
            Bot bot = members.get(i);
            bot.followTarget = null;
            bot.moveTarget = null;
            bot.formationTarget = target;
            bot.lookTarget = null;
        }
        caller.sendActionBar(text("Đội " + selectedTeam.name + " đang tập hợp: " + shape + " · " + members.size() + " bot",
            team.text));
    }

    private Vector formationOffset(String shape, int index, int count, double radius, double spacing) {
        double x = 0, z = 0;
        switch (shape) {
            case "TRIANGLE" -> {
                int row = 0, position = index;
                while (position >= row + 1) { position -= row + 1; row++; }
                x = (position - row / 2.0) * spacing;
                z = -row * spacing;
            }
            case "RECTANGLE" -> {
                int columns = Math.max(1, (int) Math.ceil(Math.sqrt(count)));
                int rows = (count + columns - 1) / columns;
                x = (index % columns - (columns - 1) / 2.0) * spacing;
                z = (index / columns - (rows - 1) / 2.0) * spacing;
            }
            case "WALL" -> x = (index - (count - 1) / 2.0) * spacing;
            case "ARROW" -> {
                if (index == 0) z = -radius;
                else {
                    int rank = (index + 1) / 2;
                    x = (index % 2 == 1 ? -1 : 1) * rank * spacing;
                    z = -radius + rank * spacing * 0.85;
                }
            }
            case "STAR" -> {
                double angle = -Math.PI / 2 + (Math.PI * 2 * index / count);
                double sector = (angle + Math.PI / 2) / (Math.PI / 5);
                double fraction = sector - Math.floor(sector);
                double inner = radius * 0.46;
                double outer = radius;
                double r = (Math.floor(sector) % 2 == 0)
                    ? outer + (inner - outer) * fraction
                    : inner + (outer - inner) * fraction;
                x = Math.cos(angle) * r;
                z = Math.sin(angle) * r;
            }
            default -> {
                double angle = -Math.PI / 2 + Math.PI * 2 * index / Math.max(1, count);
                x = Math.cos(angle) * radius;
                z = Math.sin(angle) * radius;
            }
        }
        return new Vector(x, 0, z);
    }

    private String netherKitPath(Player owner) {
        return "unstable.horn.nether-kit." + owner.getUniqueId();
    }

    String netherKitSetting(Player owner) {
        String selected = plugin.getConfig().getString(netherKitPath(owner), "DEFAULT");
        if (selected == null || selected.equalsIgnoreCase("DEFAULT") || !kits.names().contains(selected))
            return "Mặc định theo vai trò";
        return selected;
    }

    String cycleNetherKit(Player owner) {
        List<String> choices = new ArrayList<>();
        choices.add("DEFAULT");
        choices.addAll(kits.names());
        if (choices.size() == 1) return "Chưa có kit trong Kz_kits";
        String path = netherKitPath(owner);
        String current = plugin.getConfig().getString(path, "DEFAULT");
        int index = 0;
        for (int i = 0; i < choices.size(); i++)
            if (choices.get(i).equalsIgnoreCase(current == null ? "DEFAULT" : current)) { index = i; break; }
        String next = choices.get((index + 1) % choices.size());
        plugin.getConfig().set(path, next);
        plugin.saveConfig();
        return netherKitSetting(owner);
    }

    private Material findKitSword(Player player) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item != null && !item.getType().isAir() && item.getType().name().endsWith("_SWORD"))
                return item.getType();
        }
        return null;
    }

    String hornSetting(String key) {
        String path = "unstable.horn." + key;
        return switch (key) {
            case "army-per-wave" -> String.valueOf(Math.max(1, Math.min(10, plugin.getConfig().getInt(path, 10))));
            case "waves" -> String.valueOf(Math.max(1, Math.min(6, plugin.getConfig().getInt(path, 3))));
            case "max-army" -> String.valueOf(Math.max(1, Math.min(60, plugin.getConfig().getInt(path, 30))));
            case "wave-delay-ticks" -> String.valueOf(Math.max(20, Math.min(600, plugin.getConfig().getInt(path, 40))) / 20.0).replaceAll("\\.0$", "") + "s";
            case "ghast-rider-percent" -> plugin.getConfig().getInt(path, 20) + "%";
            case "portal-height" -> plugin.getConfig().getInt(path, 10) + " block";
            case "spawn-spread" -> String.valueOf(plugin.getConfig().getDouble(path, 0.72));
            case "mini-portals", "portal-particles", "portal-sounds" -> plugin.getConfig().getBoolean(path, true) ? "BẬT" : "TẮT";
            default -> "N/A";
        };
    }

    String cycleHornSetting(String key) {
        String path = "unstable.horn." + key;
        switch (key) {
            case "army-per-wave" -> cycleInt(path, new int[]{3, 5, 8, 10}, 10);
            case "waves" -> cycleInt(path, new int[]{1, 2, 3, 4, 5, 6}, 3);
            case "max-army" -> cycleInt(path, new int[]{10, 20, 30, 40, 50, 60}, 30);
            case "wave-delay-ticks" -> cycleInt(path, new int[]{20, 40, 60, 100, 200, 400}, 40);
            case "ghast-rider-percent" -> cycleInt(path, new int[]{0, 10, 20, 30, 40, 50, 75, 100}, 20);
            case "portal-height" -> cycleInt(path, new int[]{5, 8, 10, 15, 20, 25, 30}, 10);
            case "spawn-spread" -> {
                double[] values = {0.45, 0.72, 1.0, 1.25, 1.5, 2.0};
                double current = plugin.getConfig().getDouble(path, 0.72);
                int index = 0;
                for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - current) < 0.001) index = i;
                plugin.getConfig().set(path, values[(index + 1) % values.length]);
            }
            case "mini-portals", "portal-particles", "portal-sounds" ->
                plugin.getConfig().set(path, !plugin.getConfig().getBoolean(path, true));
            default -> { return "N/A"; }
        }
        plugin.saveConfig();
        return hornSetting(key);
    }

    private void cycleInt(String path, int[] values, int fallback) {
        int current = plugin.getConfig().getInt(path, fallback);
        int index = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) index = i;
        plugin.getConfig().set(path, values[(index + 1) % values.length]);
    }

    // 1: mỗi bot có cổng Nether riêng và bước ra; 2: cổng lớn trên cao + Ghast cưỡi; 3: kết hợp cả hai.
    void summonNetherArmy(Player owner, int hornType) {
        summonNetherArmy(owner, hornType, null, 0);
    }

    void summonNetherArmy(Player owner, int hornType, Location aimedBlock) {
        summonNetherArmy(owner, hornType, aimedBlock, 0);
    }

    // Null Rod gọi đúng 16 quân tinh nhuệ, vẫn dùng chung giới hạn 200 bot toàn server.
    void summonNullArmy(Player owner) {
        summonNetherArmy(owner, 3, null, 16);
    }

    private void summonNetherArmy(Player owner, int hornType, Location aimedBlock, int requestedArmy) {
        final int selectedHorn = Math.max(1, Math.min(3, hornType));
        if (MAX_BOTS - activeBotCount() <= 0) {
            owner.sendMessage("§cĐã đạt giới hạn 200 bot toàn server. Không thể gọi thêm quân Nether.");
            return;
        }
        final World portalWorld = owner.getWorld();
        Location portalBase = aimedBlock != null && aimedBlock.getWorld() != null && aimedBlock.getWorld().equals(portalWorld)
            ? aimedBlock.getBlock().getLocation().add(0.5, 1.0, 0.5)
            : owner.getLocation().getBlock().getLocation().add(owner.getLocation().getDirection().setY(0).normalize().multiply(3));
        Vector forward = portalBase.toVector().subtract(owner.getLocation().toVector()).setY(0);
        if (forward.lengthSquared() < 0.01) forward = owner.getLocation().getDirection().setY(0);
        if (forward.lengthSquared() < 0.01) forward = new Vector(0, 0, 1);
        forward.normalize();
        if (Math.abs(forward.getX()) >= Math.abs(forward.getZ())) forward.setX(Math.signum(forward.getX())).setZ(0);
        else forward.setX(0).setZ(Math.signum(forward.getZ()));
        final Vector portalForward = forward.clone();
        final Vector right = new Vector(-portalForward.getZ(), 0, portalForward.getX());
        final int portalHeight = Math.max(5, Math.min(30, plugin.getConfig().getInt("unstable.horn.portal-height", 10)));
        final boolean miniPortalEffects = plugin.getConfig().getBoolean("unstable.horn.mini-portals", true);
        final boolean portalParticles = plugin.getConfig().getBoolean("unstable.horn.portal-particles", true);
        final boolean portalSounds = plugin.getConfig().getBoolean("unstable.horn.portal-sounds", true);
        final boolean miniPortals = (selectedHorn == 1 || selectedHorn == 3) && miniPortalEffects;
        final boolean skyPortal = selectedHorn == 2 || selectedHorn == 3;
        if (skyPortal && !canBuildPortalFrame(portalBase.clone().add(0, portalHeight, 0), right, -1, 4, 0, 7)) {
            owner.sendMessage("§cKhông thể mở cổng Nether lớn: vị trí vượt biên thế giới, giới hạn chiều cao hoặc chunk chưa được tải.");
            return;
        }
        final Location portalCenter = skyPortal
            ? buildLargeNetherPortal(portalBase.clone().add(0, portalHeight, 0), right, portalParticles, portalSounds)
            : portalBase.clone().add(0, 1, 0);
        final int armyPerWave = Math.max(1, Math.min(10, plugin.getConfig().getInt("unstable.horn.army-per-wave", 10)));
        final int waves = requestedArmy > 0
            ? Math.max(1, Math.min(6, (requestedArmy + armyPerWave - 1) / armyPerWave))
            : Math.max(1, Math.min(6, plugin.getConfig().getInt("unstable.horn.waves", 3)));
        final int maxArmy = requestedArmy > 0 ? Math.max(1, Math.min(60, requestedArmy))
            : Math.max(1, Math.min(60, plugin.getConfig().getInt("unstable.horn.max-army", 30)));
        final int plannedArmy = Math.min(Math.min(maxArmy, waves * armyPerWave), MAX_BOTS - activeBotCount());
        final int riderPercent = Math.max(0, Math.min(100, plugin.getConfig().getInt("unstable.horn.ghast-rider-percent", 20)));
        final int[] ridersRemaining = {skyPortal ? (int) Math.ceil(plannedArmy * riderPercent / 100.0) : 0};
        final int[] armyRemaining = {plannedArmy};
        final double spawnSpread = Math.max(0.25, Math.min(3.0, plugin.getConfig().getDouble("unstable.horn.spawn-spread", 0.72)));
        String hornName = selectedHorn == 1 ? "Mini Portal Horn"
            : selectedHorn == 2 ? "Sky Portal Horn" : "Nether War Horn";
        owner.sendMessage("§6" + hornName + " kích hoạt! §5"
            + (skyPortal ? "Cổng Nether lớn mở ở độ cao " + portalHeight + " block. " : "")
            + (miniPortals ? "Mỗi bot sẽ mở một mini portal riêng. " : "")
            + (ridersRemaining[0] > 0 ? "§d" + riderPercent + "% quân số sẽ cưỡi Ghast. " : "")
            + "§eQuân tràn ra theo " + waves + " đợt (" + plannedArmy + " quân tối đa).");

        new org.bukkit.scheduler.BukkitRunnable() {
            private int waveNumber;
            private int totalSpawned;
            @Override public void run() {
                if (!owner.isOnline() || !owner.getWorld().equals(portalWorld)
                        || activeBotCount() >= MAX_BOTS || waveNumber >= waves || armyRemaining[0] <= 0) {
                    if (owner.isOnline()) owner.sendMessage("§6Cổng Nether khép lại. §eĐã gọi "
                        + totalSpawned + " quân. Tổng bot: " + activeBotCount() + "/" + MAX_BOTS + ".");
                    cancel(); return;
                }
                if (skyPortal) {
                    if (portalParticles) {
                        portalWorld.spawnParticle(Particle.PORTAL, portalCenter, 100, 1.2, 2.0, 0.18, 0.06);
                        portalWorld.spawnParticle(Particle.REVERSE_PORTAL, portalCenter, 45, 1.0, 1.8, 0.12, 0.04);
                    }
                    if (portalSounds) portalWorld.playSound(portalCenter, Sound.BLOCK_PORTAL_TRIGGER, 1.3f, 0.7f);
                }
                int spawnedThisWave = spawnNetherWave(owner, portalCenter, waveNumber, portalForward, right,
                    miniPortals, ridersRemaining, Math.min(armyPerWave, armyRemaining[0]), spawnSpread, portalParticles, portalSounds);
                totalSpawned += spawnedThisWave;
                armyRemaining[0] -= spawnedThisWave;
                waveNumber++;
                if (waveNumber >= waves || activeBotCount() >= MAX_BOTS || armyRemaining[0] <= 0) {
                    owner.sendMessage("§6Đợt quân Nether hoàn tất. §eĐã gọi " + totalSpawned
                        + " quân. Tổng bot: " + activeBotCount() + "/" + MAX_BOTS + ".");
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, Math.max(20L, Math.min(600L, plugin.getConfig().getInt("unstable.horn.wave-delay-ticks", 40))));
    }

    private boolean canBuildPortalFrame(Location base, Vector right,
                                         int minU, int maxU, int minY, int maxY) {
        World world = base.getWorld();
        if (world == null) return false;
        for (int u = minU; u <= maxU; u++) {
            for (int y = minY; y <= maxY; y++) {
                Location block = base.clone().add(right.clone().multiply(u)).add(0, y, 0);
                if (block.getBlockY() < world.getMinHeight() + 1
                        || block.getBlockY() >= world.getMaxHeight()
                        || !world.getWorldBorder().isInside(block)
                        || !world.isChunkLoaded(block.getBlockX() >> 4, block.getBlockZ() >> 4)) {
                    return false;
                }
            }
        }
        return true;
    }

    private Location buildLargeNetherPortal(Location base, Vector right, boolean particles, boolean sounds) {
        World world = base.getWorld();
        if (world == null) return base.clone();
        // Cổng lớn: khung 6x8, mặt portal 4x6; base đã được nâng theo cấu hình.
        for (int u = -1; u <= 4; u++) {
            for (int y = 0; y <= 7; y++) {
                if (u != -1 && u != 4 && y != 0 && y != 7) continue;
                Location at = base.clone().add(right.clone().multiply(u)).add(0, y, 0);
                at.getBlock().setType(Material.OBSIDIAN, false);
            }
        }
        org.bukkit.block.data.BlockData data = Bukkit.createBlockData(Material.NETHER_PORTAL);
        if (data instanceof org.bukkit.block.data.Orientable orientable)
            orientable.setAxis(Math.abs(right.getX()) >= Math.abs(right.getZ()) ? org.bukkit.Axis.X : org.bukkit.Axis.Z);
        for (int u = 0; u <= 3; u++) for (int y = 1; y <= 6; y++)
            base.clone().add(right.clone().multiply(u)).add(0, y, 0).getBlock().setBlockData(data, false);
        Location center = base.clone().add(right.clone().multiply(1.5)).add(0, 3.5, 0);
        if (sounds) world.playSound(center, Sound.BLOCK_PORTAL_AMBIENT, 1.8f, 0.55f);
        if (particles) {
            world.spawnParticle(Particle.PORTAL, center, 180, 1.2, 2.0, 0.18, 0.08);
            world.spawnParticle(Particle.REVERSE_PORTAL, center, 80, 1.0, 1.8, 0.15, 0.05);
        }
        return center;
    }

    private Location buildNetherPortal(Location base, Vector right, Vector forward) {
        World world = base.getWorld();
        if (world == null) return base.clone();
        // Cổng đứng 4x5: khung Obsidian bao quanh mặt portal 2x3.
        for (int u = -1; u <= 2; u++) {
            for (int y = 0; y <= 4; y++) {
                boolean frame = u == -1 || u == 2 || y == 0 || y == 4;
                if (!frame) continue;
                Location at = base.clone().add(right.clone().multiply(u)).add(0, y, 0);
                at.getBlock().setType(Material.OBSIDIAN, false);
            }
        }
        org.bukkit.block.data.BlockData portalData = Bukkit.createBlockData(Material.NETHER_PORTAL);
        if (portalData instanceof org.bukkit.block.data.Orientable orientable) {
            orientable.setAxis(Math.abs(right.getX()) >= Math.abs(right.getZ())
                ? org.bukkit.Axis.X : org.bukkit.Axis.Z);
        }
        for (int u = 0; u <= 1; u++) {
            for (int y = 1; y <= 3; y++) {
                Location at = base.clone().add(right.clone().multiply(u)).add(0, y, 0);
                at.getBlock().setBlockData(portalData, false);
            }
        }
        Location center = base.clone().add(right.clone().multiply(0.5)).add(0, 2, 0);
        world.playSound(center, Sound.BLOCK_PORTAL_AMBIENT, 1.4f, 0.7f);
        world.spawnParticle(Particle.PORTAL, center, 100, 0.7, 1.0, 0.15, 0.08);
        world.spawnParticle(Particle.REVERSE_PORTAL, center, 45, 0.6, 0.9, 0.12, 0.04);
        return center;
    }

    private int spawnNetherWave(Player owner, Location center, int waveNumber,
                                Vector forward, Vector right, boolean miniPortals, int[] ridersRemaining,
                                int waveLimit, double spawnSpread, boolean portalParticles, boolean portalSounds) {
        World world = center.getWorld();
        if (world == null || !owner.isOnline()) return 0;

        // Nether Horn triệu hồi player-bot thật của plugin, không dùng mob vanilla.
        // Các bot này chạy chung vòng AI PvP, di chuyển, nhảy, chọn vũ khí và tìm mục tiêu.
        String[] roles = switch (waveNumber) {
            case 0 -> new String[] {"GHAST", "GHAST", "BLAZE", "BLAZE", "KNIGHT",
                "KNIGHT", "PIGLIN", "PIGLIN", "PIGLIN", "PIGLIN"};
            case 1 -> new String[] {"GHAST", "GHAST", "BLAZE", "BLAZE", "BLAZE",
                "BLAZE", "PIGLIN", "PIGLIN", "PIGLIN", "PIGLIN"};
            default -> new String[] {"GHAST", "GHAST", "KNIGHT", "KNIGHT", "KNIGHT",
                "KNIGHT", "PIGLIN", "PIGLIN", "PIGLIN", "PIGLIN"};
        };

        UUID ownerId = owner.getUniqueId();
        settings.computeIfAbsent(ownerId, ignored -> new Settings(plugin));
        int available = MAX_BOTS - activeBotCount();
        int spawned = 0;
        for (int i = 0; i < Math.min(Math.min(roles.length, available), waveLimit); i++) {
            // Cho bot bước ra phía trước mặt cổng, tỏa thành hàng thay vì spawn vòng quanh chủ.
            // Khi mỗi bot có cổng riêng, giãn cổng đủ rộng để khung obsidian
            // không đè lên nhau; các đợt sau dùng hàng sâu hơn.
            double lane = ((i % 5) - 2) * (miniPortals ? 4.5 : spawnSpread);
            double depth = miniPortals
                ? 3.0 + (waveNumber * 2 + i / 5) * 4.5
                : 1.0 + (i / 5) * spawnSpread * 1.18;
            Location spawnAt = center.clone().add(forward.clone().multiply(depth))
                .add(right.clone().multiply(lane)).add(0, 0.05, 0);
            if (!world.isChunkLoaded(spawnAt.getBlockX() >> 4, spawnAt.getBlockZ() >> 4)) continue;
            if (!spawnAt.getBlock().isPassable() || !spawnAt.clone().add(0, 1, 0).getBlock().isPassable())
                spawnAt = center.clone().add(0, 0, 2 + i * 0.15);
            if (!spawnAt.getBlock().isPassable() || !spawnAt.clone().add(0, 1, 0).getBlock().isPassable()) continue;

            if (miniPortals) {
                // Mỗi player-bot có một cổng Nether vật lý riêng; bot xuất hiện phía trước
                // mặt cổng để tạo cảm giác bước từ Nether sang Overworld.
                Location portalBase = spawnAt.clone()
                    .subtract(forward.clone().multiply(2.5))
                    .subtract(right.clone().multiply(0.5))
                    .subtract(0, 2.0, 0);
                if (!canBuildPortalFrame(portalBase, right, -1, 2, 0, 4)) continue;
                buildNetherPortal(portalBase, right, forward);
                Location portalCenter = portalBase.clone().add(right.clone().multiply(0.5)).add(0, 2.0, 0);
                if (portalParticles) {
                    world.spawnParticle(Particle.PORTAL, portalCenter, 55, 0.32, 0.65, 0.32, 0.08);
                    world.spawnParticle(Particle.REVERSE_PORTAL, portalCenter, 18, 0.25, 0.5, 0.25, 0.04);
                }
                if (portalSounds) world.playSound(portalCenter, Sound.BLOCK_PORTAL_TRAVEL, 0.55f, 1.0f);
            }

            Bot bot = new Bot();
            bot.owner = ownerId;
            bot.netherUnit = true;
            bot.team = Team.BLUE;
            bot.role = nextTeamRole(bot.team);
            bot.level = Level.HARD;
            bot.techLevel = Level.HARD;
            bot.gear = roles[i].equals("PIGLIN") ? Gear.IRON : Gear.NETHERITE;
            bot.sword = bot.gear.sword;
            bot.bow = roles[i].equals("GHAST") || roles[i].equals("BLAZE") || bot.role == TeamRole.SUPPORT;
            bot.apples = 2;
            bot.thinkOffset = Math.floorMod(UUID.randomUUID().hashCode(), thinkInterval());
            String botName = randomBotName("Nether");
            bot.fake = FakeBot.spawn(botName, spawnAt, owner);
            bot.mob = bot.fake.player();
            bots.put(bot.mob.getUniqueId(), bot);

            bot.mob.setGameMode(GameMode.SURVIVAL);
            bot.mob.getInventory().clear();
            bot.mob.playerListName(Component.text(botName).decoration(TextDecoration.ITALIC, false));
            bot.mob.setDisplayName(botName);
            bot.mob.setCustomName(botName);
            bot.mob.setCustomNameVisible(true);

            var equipment = bot.mob.getEquipment();
            if (roles[i].equals("PIGLIN")) {
                equipment.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                equipment.setChestplate(new ItemStack(Material.GOLDEN_CHESTPLATE));
                equipment.setLeggings(new ItemStack(Material.GOLDEN_LEGGINGS));
                equipment.setBoots(new ItemStack(Material.GOLDEN_BOOTS));
            } else if (roles[i].equals("KNIGHT")) {
                wear(bot);
                equipment.setItemInOffHand(new ItemStack(Material.SHIELD));
            } else {
                equipment.setHelmet(new ItemStack(Material.CHAINMAIL_HELMET));
                equipment.setChestplate(new ItemStack(Material.CHAINMAIL_CHESTPLATE));
                equipment.setLeggings(new ItemStack(Material.CHAINMAIL_LEGGINGS));
                equipment.setBoots(new ItemStack(Material.CHAINMAIL_BOOTS));
            }
            equipment.setItemInMainHand(new ItemStack(bot.sword));
            if (bot.bow) {
                bot.mob.getInventory().addItem(new ItemStack(Material.BOW));
                bot.mob.getInventory().setItem(9, new ItemStack(Material.ARROW, 64));
            }
            // Kit được chọn trong panel áp dụng cho toàn bộ quân Nether của chủ ở các đợt triệu hồi tiếp theo.
            String selectedKit = plugin.getConfig().getString("unstable.horn.nether-kit." + ownerId, "DEFAULT");
            if (selectedKit != null && !selectedKit.equalsIgnoreCase("DEFAULT")) {
                if (kits.give(selectedKit, bot.mob.getInventory())) {
                    Material kitSword = findKitSword(bot.mob);
                    if (kitSword != null) bot.sword = kitSword;
                    bot.bow = bot.mob.getInventory().contains(Material.BOW);
                } else {
                    plugin.getLogger().warning("Không thể áp dụng kit Nether '" + selectedKit + "' cho " + botName);
                }
            }
            // Add the shield after kit loading so a custom kit cannot silently remove it.
            if (plugin.getConfig().getBoolean("bot.shieldAI", true))
                bot.mob.getInventory().addItem(new ItemStack(Material.SHIELD));
            if (ridersRemaining[0] > 0) {
                // Ghast có hitbox lớn: đặt cao hơn điểm xuất quân để tránh kẹt trong cổng/địa hình.
                Ghast mount = world.spawn(spawnAt.clone().add(0, 3.0, 0), Ghast.class, ghast -> {
                    ghast.setPersistent(false);
                    ghast.setRemoveWhenFarAway(true);
                    ghast.setCustomNameVisible(false);
                    ghast.setSilent(true);
                });
                if (mount.addPassenger(bot.mob)) {
                    netherGhastMounts.put(bot.mob.getUniqueId(), mount);
                    ridersRemaining[0]--;
                } else {
                    mount.remove();
                }
            }
            spawned++;
        }

        if (spawned > 0) {
            world.playSound(center, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 0.7f);
            owner.sendMessage("§eĐợt " + (waveNumber + 1) + "/3: §f+" + spawned
                + " player-bot Nether. Đã kích hoạt AI chiến đấu của /bot.");
        }
        return spawned;
    }

    void clearNetherArmy(UUID ownerId) {
        for (Bot bot : new ArrayList<>(bots.values())) {
            if (bot.netherUnit && (ownerId == null || ownerId.equals(bot.owner))) delete(bot);
        }
        for (var entry : new ArrayList<>(netherArmy.entrySet())) {
            if (ownerId == null || ownerId.equals(netherArmyOwners.get(entry.getKey()))) {
                entry.getValue().remove();
                netherArmy.remove(entry.getKey());
                netherArmyOwners.remove(entry.getKey());
            }
        }
    }

    private Team teamOf(Entity e) {
        Bot bot = bots.get(e.getUniqueId());
        if (bot != null) return bot.team;
        return e instanceof Player ? teams.get(e.getUniqueId()) : null;
    }

    private void registerBuiltInTeams() {
        teamRegistry.put("red", Team.RED); teamRegistry.put("blue", Team.BLUE);
        teamRegistry.put("green", Team.GREEN); teamRegistry.put("yellow", Team.YELLOW);
    }
    private String normalizeTeamName(String raw) {
        if (raw == null) return "";
        String name = raw.trim().toLowerCase(Locale.ROOT);
        return name.matches("[a-z0-9_-]{1,24}") ? name : "";
    }
    private Team createTeamObject(String name) {
        NamedTextColor[] colors = {NamedTextColor.AQUA, NamedTextColor.GOLD, NamedTextColor.LIGHT_PURPLE,
            NamedTextColor.GREEN, NamedTextColor.YELLOW, NamedTextColor.RED, NamedTextColor.BLUE,
            NamedTextColor.DARK_AQUA, NamedTextColor.WHITE};
        Color[] dyes = {Color.AQUA, Color.ORANGE, Color.FUCHSIA, Color.LIME, Color.YELLOW,
            Color.RED, Color.BLUE, Color.TEAL, Color.WHITE};
        Material[] wools = {Material.LIGHT_BLUE_WOOL, Material.ORANGE_WOOL, Material.PURPLE_WOOL,
            Material.LIME_WOOL, Material.YELLOW_WOOL, Material.RED_WOOL, Material.BLUE_WOOL,
            Material.CYAN_WOOL, Material.WHITE_WOOL};
        int i = Math.floorMod(name.hashCode(), colors.length);
        return new Team(name, colors[i], dyes[i], wools[i]);
    }
    private Team getTeam(String raw) {
        String key = normalizeTeamName(raw);
        return key.isEmpty() ? null : teamRegistry.get(key);
    }
    private void loadTeamData() {
        var config = plugin.getConfig();
        for (String raw : config.getStringList("teams.registered")) {
            String key = normalizeTeamName(raw);
            if (!key.isEmpty()) teamRegistry.putIfAbsent(key, createTeamObject(key));
        }
        for (String key : teamRegistry.keySet()) for (String raw : config.getStringList("teams.members." + key)) {
            try { teams.put(UUID.fromString(raw), teamRegistry.get(key)); } catch (IllegalArgumentException ignored) { }
        }
    }
    private void saveTeamData() {
        var config = plugin.getConfig();
        config.set("teams.registered", teamRegistry.keySet().stream()
            .filter(k -> !List.of("red", "blue", "green", "yellow").contains(k)).toList());
        var section = config.getConfigurationSection("teams.members");
        if (section != null) for (String key : section.getKeys(false)) config.set("teams.members." + key, null);
        Map<Team, List<String>> members = new HashMap<>();
        teams.forEach((id, team) -> members.computeIfAbsent(team, ignored -> new ArrayList<>()).add(id.toString()));
        members.forEach((team, ids) -> config.set("teams.members." + team.name, ids));
        plugin.saveConfig();
    }
    private Team nextTeam(Team current) {
        List<Team> all = new ArrayList<>(teamRegistry.values());
        if (all.isEmpty()) return Team.BLUE;
        int i = all.indexOf(current);
        return all.get((i + 1 + all.size()) % all.size());
    }
    private boolean handleTeamCommand(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sender.sendMessage("§6Teams: §e" + String.join(", ", teamRegistry.keySet())); return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("create")) {
            if (args.length != 2) return false;
            String key = normalizeTeamName(args[1]);
            if (key.isEmpty()) { sender.sendMessage("§cTên đội không hợp lệ (1-24 ký tự: a-z, 0-9, _ -)."); return true; }
            if (teamRegistry.containsKey(key)) { sender.sendMessage("§cĐội đã tồn tại."); return true; }
            teamRegistry.put(key, createTeamObject(key)); saveTeamData();
            sender.sendMessage("§aĐã tạo đội §e" + key); return true;
        }
        if (action.equals("delete")) {
            if (args.length != 2) return false;
            String key = normalizeTeamName(args[1]);
            if (List.of("red", "blue", "green", "yellow").contains(key)) {
                sender.sendMessage("§cKhông thể xóa đội mặc định."); return true;
            }
            Team removed = teamRegistry.remove(key);
            if (removed == null) { sender.sendMessage("§cKhông tìm thấy đội."); return true; }
            teams.replaceAll((id, team) -> team == removed ? Team.BLUE : team);
            for (Bot bot : bots.values()) if (bot.team == removed) bot.team = Team.BLUE;
            hornState.remove(removed); saveTeamData();
            sender.sendMessage("§aĐã xóa đội " + key + ". Thành viên/bot được chuyển sang blue."); return true;
        }
        if (action.equals("deleteall")) {
            if (args.length != 1) return false;
            for (String key : new ArrayList<>(teamRegistry.keySet()))
                if (!List.of("red", "blue", "green", "yellow").contains(key)) teamRegistry.remove(key);
            teams.replaceAll((id, team) -> teamRegistry.containsValue(team) ? team : Team.BLUE);
            for (Bot bot : bots.values()) if (!teamRegistry.containsValue(bot.team)) bot.team = Team.BLUE;
            hornState.keySet().removeIf(t -> !teamRegistry.containsValue(t));
            saveTeamData(); sender.sendMessage("§aĐã xóa toàn bộ đội tùy chỉnh."); return true;
        }
        if (action.equals("join") || action.equals("leave")) {
            boolean joining = action.equals("join");
            if ((joining && args.length < 2) || args.length > (joining ? 3 : 2)) return false;
            Team target = joining ? getTeam(args[1]) : null;
            if (joining && target == null) { sender.sendMessage("§cKhông tìm thấy đội."); return true; }
            List<Player> targets = new ArrayList<>();
            String selector = args.length == (joining ? 3 : 2) ? args[args.length - 1] : null;
            if (selector == null || selector.equalsIgnoreCase("@self")) {
                if (sender instanceof Player p) targets.add(p);
            } else for (String name : selector.split(",")) {
                Player p = getServer().getPlayerExact(name);
                if (p != null) targets.add(p);
            }
            if (targets.isEmpty()) { sender.sendMessage("§cKhông tìm thấy người chơi online."); return true; }
            for (Player p : targets) {
                if (joining) teams.put(p.getUniqueId(), target); else teams.remove(p.getUniqueId());
                p.sendMessage(joining ? "§aBạn đã vào đội §e" + target.name : "§7Bạn đã rời đội.");
            }
            saveTeamData(); return true;
        }
        Team chosen = getTeam(args[0]);
        if (chosen == null) { sender.sendMessage("§cĐội/lệnh không tồn tại. Dùng /kz team list."); return true; }
        if (!(sender instanceof Player p)) return false;
        teams.put(p.getUniqueId(), chosen); saveTeamData();
        p.sendMessage(text("Bạn đã vào đội " + chosen.name, chosen.text)); return true;
    }

    private Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ---------- Bot ----------

    private void summon(Player owner, Settings s) {
        summonAt(owner.getLocation(), owner, s);
    }

    private Level globalTechLevel() {
        String raw = plugin.getConfig().getString("bot.techLevel", "NORMAL");
        try {
            return Level.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Level.NORMAL;
        }
    }

    private void setGlobalTechLevel(Level level) {
        plugin.getConfig().set("bot.techLevel", level.name());
        plugin.saveConfig();
        settings.values().forEach(s -> s.techLevel = level);
        bots.values().forEach(bot -> bot.techLevel = level);
    }

    private String randomBotName(String fallbackPrefix) {
        Set<String> reserved = new HashSet<>();
        for (Player online : getServer().getOnlinePlayers()) reserved.add(online.getName());
        for (Bot existing : bots.values()) {
            if (existing.mob != null) reserved.add(existing.mob.getName());
        }
        String selected = namePool.randomName(reserved);
        if (selected != null) return selected;

        // Pool hết tên thì vẫn tạo tên kiểu player bình thường, tuyệt đối không gắn
        // tiền tố "Bot", "Nether", vai trò hay tag phân loại vào nickname.
        final String alphabet = "abcdefghijklmnopqrstuvwxyz";
        for (int attempt = 0; attempt < 200; attempt++) {
            StringBuilder candidate = new StringBuilder();
            int length = 7 + random.nextInt(5);
            candidate.append(alphabet.charAt(random.nextInt(alphabet.length())));
            for (int i = 1; i < length; i++) {
                char c = alphabet.charAt(random.nextInt(alphabet.length()));
                candidate.append(random.nextBoolean() ? Character.toUpperCase(c) : c);
            }
            String name = candidate.toString();
            if (reserved.stream().noneMatch(name::equalsIgnoreCase)) return name;
        }
        String fallback;
        do {
            fallback = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        } while (reserved.stream().anyMatch(fallback::equalsIgnoreCase));
        return fallback;
    }

    private void summonAt(Location center, Player owner, Settings s) {
        int available = Math.max(0, MAX_BOTS - activeBotCount());
        int amount = Math.min(s.count, available);
        if (amount <= 0) {
            if (owner != null) owner.sendMessage("§cĐã đạt giới hạn 200 bot toàn server.");
            return;
        }
        if (amount < s.count && owner != null) {
            owner.sendMessage("§eChỉ còn chỗ cho " + amount + " bot. Đã áp dụng giới hạn 200 bot toàn server.");
        }
        for (int i = 0; i < amount; i++) {
            Location loc = center.clone().add(random.nextDouble() * 4 - 2, 0, random.nextDouble() * 4 - 2);
            if (!loc.getBlock().isPassable()) loc = center;
            Bot bot = new Bot();
            bot.owner = owner == null ? new UUID(0, 0) : owner.getUniqueId();
            bot.team = s.botTeam;
            bot.role = nextTeamRole(bot.team);
            bot.level = s.level;
            bot.mode = s.mode;
            bot.techLevel = globalTechLevel();
            applyModeFlags(bot);
            configureDefaultTechniques(bot);
            bot.apples = s.level.apples;
            bot.bow = (s.bow && setting("useBows")) || bot.role == TeamRole.SUPPORT;
            bot.sword = s.gear.sword;
            bot.gear = s.gear;
            String botName = randomBotName("Bot");
            bot.fake = FakeBot.spawn(botName, loc, owner);
            bot.mob = bot.fake.player();
            bot.thinkOffset = Math.floorMod(bot.mob.getUniqueId().hashCode(), thinkInterval());
            bots.put(bot.mob.getUniqueId(), bot);
            bot.mob.setGameMode(GameMode.SURVIVAL);
            bot.mob.getInventory().clear();
            bot.mob.playerListName(text(bot.mob.getName(), bot.team.text));
            bot.head = null;
            ItemStack shirt = new ItemStack(Material.LEATHER_CHESTPLATE);
            LeatherArmorMeta dye = (LeatherArmorMeta) shirt.getItemMeta();
            dye.setColor(bot.team.dye);
            shirt.setItemMeta(dye);
            var eq = bot.mob.getEquipment();
            if (setting("equipArmor")) wear(bot); else eq.setChestplate(shirt);
            eq.setItemInMainHand(new ItemStack(bot.sword));
            // Cung/đạn nằm trong túi đồ; AI sẽ chọn đúng slot khi cần bắn.
            if (bot.bow) {
                bot.mob.getInventory().addItem(new ItemStack(Material.BOW));
                bot.mob.getInventory().addItem(new ItemStack(Material.ARROW, 32));
            }
            equipModeItems(bot);
            // VexBot-style defensive loadout: keep a shield in storage so the AI can
            // raise it reactively without consuming or overwriting the golden apple.
            if (plugin.getConfig().getBoolean("bot.shieldAI", true))
                bot.mob.getInventory().addItem(new ItemStack(Material.SHIELD));
            bot.mob.getInventory().setItem(9, new ItemStack(Material.ARROW, 64));
            Boolean state = hornState.get(bot.team);
            if (state != null) applyHorn(bot, state);
        }
    }

    private void wear(Bot bot) {
        var eq = bot.mob.getEquipment();
        eq.setHelmet(new ItemStack(bot.gear.armor("HELMET")));
        eq.setChestplate(new ItemStack(bot.gear.armor("CHESTPLATE")));
        eq.setLeggings(new ItemStack(bot.gear.armor("LEGGINGS")));
        eq.setBoots(new ItemStack(bot.gear.armor("BOOTS")));
    }

    private boolean setting(String key) { return plugin.getConfig().getBoolean("bot." + key); }

    private int thinkInterval() {
        return Math.max(1, Math.min(5, plugin.getConfig().getInt("bot.performance.ai-interval-ticks", 2)));
    }

    private int targetRefreshInterval() {
        return Math.max(1, Math.min(20, plugin.getConfig().getInt("bot.performance.target-refresh-ticks", 5)));
    }

    private int maxAiUpdatesPerTick() {
        return Math.max(1, Math.min(200, plugin.getConfig().getInt("bot.performance.max-ai-updates-per-tick", 32)));
    }

    private double number(String key, double def) { return plugin.getConfig().getDouble("bot." + key, def); }

    private void delete(Bot bot) {
        UUID id = bot.mob.getUniqueId();
        Ghast mount = netherGhastMounts.remove(id);
        if (mount != null && mount.isValid()) mount.remove();
        if (bots.remove(id) != null) bot.fake.remove();
    }

    private TeamRole nextTeamRole(Team team) {
        long members = bots.values().stream().filter(bot -> bot.team == team && !bot.mob.isDead()).count();
        return switch ((int) (members % 3)) {
            case 1 -> TeamRole.SUPPORT;
            case 2 -> TeamRole.GUARD;
            default -> TeamRole.ASSAULT;
        };
    }

    private LivingEntity findEnemy(Bot bot) {
        Player commandedTarget = bossTarget == null ? null : getServer().getPlayer(bossTarget);
        if (commandedTarget != null && commandedTarget.isOnline()
                && commandedTarget.getWorld().equals(bot.mob.getWorld())
                && !commandedTarget.getUniqueId().equals(bossPlayer)
                && (bot.owner == null || !commandedTarget.getUniqueId().equals(bot.owner))
                && !(setting("ignoreCreative") && (commandedTarget.getGameMode() == GameMode.CREATIVE
                    || commandedTarget.getGameMode() == GameMode.SPECTATOR))) return commandedTarget;
        LivingEntity best = null;
        double bestDist = 32 * 32;
        List<LivingEntity> candidates = nearbyEntitySnapshots.computeIfAbsent(
                bot.mob.getWorld().getUID(), ignored -> new ArrayList<>(bot.mob.getWorld().getLivingEntities()));
        UUID teamFocus = bot.team == null ? null : teamFocusTargets.get(bot.team);
        for (LivingEntity e : candidates) {
            if (e.equals(bot.mob) || e.isDead()) continue;
            if (bot.owner != null && bot.owner.equals(e.getUniqueId())) continue;
            if (bossPlayer != null && e.getUniqueId().equals(bossPlayer)) continue;
            Team t = teamOf(e);
            boolean revenge = setting("revengeMode") && e.getUniqueId().equals(bot.revenge);
            if (t != null && t == bot.team) continue;
            if (!revenge) {
                if (!setting("autoTarget")) continue;
                if (bots.containsKey(e.getUniqueId())) { if (!setting("targetBots")) continue; }
                else if (e instanceof Player) { if (!setting("targetPlayers")) continue; }
                else if (!(e instanceof Monster && setting("targetMobs"))) continue;
            }
            if (e instanceof Player p && setting("ignoreCreative") && (p.getGameMode() == GameMode.CREATIVE
                    || p.getGameMode() == GameMode.SPECTATOR)) continue;
            double d = e.getLocation().distanceSquared(bot.mob.getLocation());
            // Intelligence scoring: revenge threats and the team's current focus outrank
            // an equally distant incidental target; critically wounded enemies are finished first.
            double score = d;
            if (e.getUniqueId().equals(bot.revenge)) score *= 0.62;
            if (teamFocus != null && teamFocus.equals(e.getUniqueId())) score *= 0.48;
            double enemyMaxHealth = e.getAttribute(Attribute.MAX_HEALTH) == null
                ? 20.0 : e.getAttribute(Attribute.MAX_HEALTH).getValue();
            if (e.getHealth() <= enemyMaxHealth * 0.30)
                score *= bot.role == TeamRole.SUPPORT ? 0.68 : 0.82;
            if (bot.role == TeamRole.ASSAULT && teamFocus != null && teamFocus.equals(e.getUniqueId())) score *= 0.78;
            if (bot.role == TeamRole.GUARD && e.getUniqueId().equals(bot.revenge)) score *= 0.55;
            if (score < bestDist) { bestDist = score; best = e; }
        }
        if (best != null && bot.team != null) teamFocusTargets.put(bot.team, best.getUniqueId());
        return best;
    }

    // chạy mỗi tick: quyết định "phím bấm" cho từng bot
    private void tick() {
        botTick++;
        if (entitySnapshotTick == Long.MIN_VALUE || botTick - entitySnapshotTick >= targetRefreshInterval()) {
            nearbyEntitySnapshots.clear();
            entitySnapshotTick = botTick;
        }
        int interval = thinkInterval();
        int thinkBudget = maxAiUpdatesPerTick();
        for (Bot bot : new ArrayList<>(bots.values())) {
            Player mob = bot.mob;
            if (mob.isDead()) continue;
            if (bot.push != null) { mob.setVelocity(bot.push); bot.push = null; }
            // Kỵ binh đang cưỡi Ghast không được chạy AI đi bộ, tránh input làm rơi khỏi thú.
            Ghast mount = netherGhastMounts.get(mob.getUniqueId());
            boolean ridingGhast = mount != null && mount.isValid() && mount.getPassengers().contains(mob);
            // Quản lý trang bị theo chu kỳ, tránh quét túi đồ mỗi tick.
            if (!ridingGhast && botTick % 20 == Math.floorMod(bot.thinkOffset, 20)) {
                manageArmor(bot);
                manageEmergencyTotem(bot);
                manageCombatLoot(bot);
            }
            if (ridingGhast || movementFrozen) bot.fake.input(0, 0, false, false);
            else if (thinkBudget > 0 && Math.floorMod(botTick + bot.thinkOffset, interval) == 0) {
                control(bot);
                thinkBudget--;
            }
            if (bot.jumpResetTicks > 0) {
                if (mob.isOnGround() && !movementFrozen) {
                    bot.fake.input(0, 0, true, false);
                    bot.jumpResetTicks = 0;
                } else bot.jumpResetTicks--;
            }
            // Combat AI có thể vừa chọn vũ khí; đưa bot về slot trống mỗi tick
            // để không cầm đồ trong toàn bộ trạng thái tàng hình.
            if (Boolean.FALSE.equals(hornState.get(bot.team))) {
                selectEmptyHandSlot(mob);
                clearOffhandPreservingItem(mob);
            }
            bot.fake.doTick();
        }
    }

    private void control(Bot bot) {
        Player mob = bot.mob;
        int elapsedTicks = thinkInterval();
        bot.cooldown -= elapsedTicks;
        bot.comboWindow = Math.max(0, bot.comboWindow - elapsedTicks);
        if (bot.comboWindow == 0) {
            bot.comboHits = 0;
            bot.comboTarget = null;
        }
        bot.wTapTicks = Math.max(0, bot.wTapTicks - elapsedTicks);
        bot.counterWindow = Math.max(0, bot.counterWindow - elapsedTicks);
        if (bot.counterWindow == 0) bot.counterTarget = null;
        Player lookTarget = bot.lookTarget == null ? null : getServer().getPlayer(bot.lookTarget);
        if (lookTarget != null && lookTarget.isOnline() && lookTarget.getWorld().equals(mob.getWorld())) face(bot, lookTarget);
        if (bot.formationTarget != null) {
            Location destination = bot.formationTarget;
            if (!destination.getWorld().equals(mob.getWorld())) {
                bot.formationTarget = null;
            } else if (mob.getLocation().distanceSquared(destination) <= 2.25) {
                bot.fake.input(0, 0, mob.isInWater(), false);
                return;
            } else {
                Location waypoint = navigationWaypoint(bot, destination);
                if (mob.getLocation().distanceSquared(waypoint) <= 0.25) {
                    bot.fake.input(0, 0, mob.isInWater(), false);
                    return;
                }
                faceLocation(bot, waypoint);
                walk(bot, 1f, 0f, mob.isInWater() || bot.fake.bumped(), true);
                return;
            }
        }
        if (bot.moveTarget != null) {
            Location destination = bot.moveTarget;
            if (!destination.getWorld().equals(mob.getWorld())) {
                bot.moveTarget = null;
            } else if (mob.getLocation().distanceSquared(destination) <= 2.25) {
                bot.moveTarget = null;
                bot.fake.input(0, 0, mob.isInWater(), false);
                return;
            } else {
                Location waypoint = navigationWaypoint(bot, destination);
                faceLocation(bot, waypoint);
                walk(bot, 1f, 0f, mob.isInWater() || bot.fake.bumped(), true);
                return;
            }
        }
        Player followTarget = bot.followTarget == null ? null : getServer().getPlayer(bot.followTarget);
        if (followTarget != null && followTarget.isOnline() && followTarget.getWorld().equals(mob.getWorld())) {
            double followDistance = mob.getLocation().distanceSquared(followTarget.getLocation());
            if (followDistance > 2.25) {
                facePursuitTarget(bot, followTarget, Math.sqrt(followDistance));
                walk(bot, 1f, 0f, mob.isInWater() || bot.fake.bumped(), followDistance > 36);
                return;
            }
            bot.fake.input(0, 0, mob.isInWater(), false);
            return;
        } else if (bot.followTarget != null) {
            bot.followTarget = null;
        }
        bot.shootDelay -= elapsedTicks;
        mob.setFoodLevel(20);
        boolean swim = mob.isInWater();

        if (bot.guard > 0) {
            if (--bot.guard > 0) { guard(bot); return; }
            mob.clearActiveItem();
            mob.getEquipment().setItemInOffHand(null);
        }

        if (dodgeIncomingProjectile(bot)) return;

        double max = mob.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (bot.eating > 0) {
            if (--bot.eating == 0) mob.getEquipment().setItemInOffHand(null);
        } else if (mob.getHealth() < max * 0.45 && bot.apples > 0) {
            bot.apples--;
            bot.eating = 34;
            mob.getEquipment().setItemInOffHand(new ItemStack(Material.GOLDEN_APPLE));
            mob.startUsingItem(EquipmentSlot.OFF_HAND);
        }

        LivingEntity enemy = findEnemy(bot);
        // A valid commander-issued target always outranks autonomous revenge/counter logic.
        Player commanderTarget = bossTarget == null ? null : getServer().getPlayer(bossTarget);
        boolean hasCommanderOrder = commanderTarget != null && commanderTarget.isOnline()
                && commanderTarget.getWorld().equals(mob.getWorld())
                && !commanderTarget.getUniqueId().equals(bossPlayer)
                && (bot.owner == null || !commanderTarget.getUniqueId().equals(bot.owner));
        if (!hasCommanderOrder && bot.counterWindow > 0 && bot.counterTarget != null) {
            Entity counter = getServer().getEntity(bot.counterTarget);
            if (counter instanceof LivingEntity target && !target.isDead()
                    && target.getWorld().equals(mob.getWorld()) && teamOf(target) != bot.team
                    && !target.getUniqueId().equals(bot.owner)) enemy = target;
            else { bot.counterWindow = 0; bot.counterTarget = null; }
        } else if (hasCommanderOrder) {
            enemy = commanderTarget;
            bot.counterWindow = 0;
            bot.counterTarget = null;
        }
        if (enemy == null) {
            bot.critPending = false;
            bot.seen = 0;
            Player owner = getServer().getPlayer(bot.owner);
            Settings s = settings.get(bot.owner);
            Player master = bossPlayer == null ? null : getServer().getPlayer(bossPlayer);
            if (!bot.hornInvisible && master != null && master.isOnline() && master.getWorld().equals(mob.getWorld())
                    && mob.getLocation().distanceSquared(master.getLocation()) > 16) {
                if (lookTarget == null) facePursuitTarget(bot, master,
                        mob.getLocation().distance(master.getLocation()));
                walk(bot, 1f, 0f, false, mob.getLocation().distanceSquared(master.getLocation()) > 100);
            } else if (!bot.hornInvisible && owner != null && s != null && s.follow && owner.getWorld().equals(mob.getWorld())
                    && owner.getLocation().distanceSquared(mob.getLocation()) > 2.25) {
                if (lookTarget == null) facePursuitTarget(bot, owner,
                        mob.getLocation().distance(owner.getLocation()));
                walk(bot, 1f, 0f, swim, true);
            } else {
                bot.fake.input(0, 0, swim, false);
            }
            return;
        }

        double dist = mob.getLocation().distance(enemy.getLocation());
        if (lookTarget == null) {
            if (dist > number("attackRange", 3.0) + 2.0) facePursuitTarget(bot, enemy, dist);
            else face(bot, enemy);
        }
        if (++bot.seen < bot.level.reaction) { bot.fake.input(0, 0, swim, false); return; }
        if (runPvPTech(bot, enemy, dist, swim)) return;

        boolean low = mob.getHealth() <= number("retreatHealthHearts", 4) * 2;
        if (bot.eating > 0 || (setting("retreat") && low)) { // quay lưng chạy
            face(bot, enemy, 180);
            walk(bot, 1f, 0f, swim, true);
            return;
        }

        if (bot.bow && dist > 8 && mob.hasLineOfSight(enemy)) {
            if (bot.draw == 0 && bot.shootDelay <= 0) {
                hold(mob, Material.BOW);
                mob.startUsingItem(EquipmentSlot.HAND);
                bot.draw = 1;
            }
            if (bot.draw > 0) {
                if (lookTarget == null) face(bot, enemy);
                mob.setRotation(mob.getYaw(), mob.getPitch() - (float) (dist * 0.25)); // bù độ rơi
                bot.fake.look(mob.getYaw(), mob.getPitch());
                if (++bot.draw > 22) {
                    bot.fake.releaseUsingItem();
                    bot.draw = 0;
                    bot.shootDelay = bot.level.cooldown;
                }
            }
            bot.fake.input(0, 0, swim, false);
            return;
        }
        if (bot.draw > 0) { mob.clearActiveItem(); bot.draw = 0; }
        // Equipment AI: chọn vũ khí theo trạng thái phòng thủ và giáp của mục tiêu.
        // Ưu tiên rìu để phá khiên; dùng rìu trước mục tiêu mặc giáp kim cương/netherite,
        // còn lại giữ kiếm theo kit để không phá cấu hình trang bị của người chơi.
        hold(mob, selectCombatWeapon(mob, enemy, bot.sword));

        double range = number("attackRange", 3.0);
        if (bot.comboTarget != null && !bot.comboTarget.equals(enemy.getUniqueId())) {
            bot.comboHits = 0;
            bot.comboWindow = 0;
        }
        if (random.nextInt(15) == 0) bot.strafe = -bot.strafe;
        // Combo AI alternates lateral pressure and briefly releases forward sprint after a hit (W-tap).
        float comboStrafe = bot.comboHits % 2 == 0 ? bot.strafe : -bot.strafe;
        float side = dist <= range + 1 && setting("strafeInCombo") ? comboStrafe * bot.level.strafe : 0f;
        // After taking a hit, counter with a short reverse-strafe window instead of repeating the same orbit.
        if (bot.counterWindow > 0 && enemy.getUniqueId().equals(bot.counterTarget))
            side = -bot.strafe * Math.max(0.35f, bot.level.strafe);
        boolean hop = "ON".equalsIgnoreCase(plugin.getConfig().getString("bot.bunnyHopMode")) && dist > 6;
        float forward = dist > range - 0.8 ? 1f : 0f;
        if (bot.wTapTicks > 0) forward = 0f;
        boolean inAttackRange = mob.getEyeLocation().distance(enemy.getEyeLocation()) <= range + 0.5
                && mob.hasLineOfSight(enemy);

        // Nhảy trước nhịp đánh; chỉ ra đòn khi đang rơi để vanilla tính critical hit.
        if (!bot.critPending && inAttackRange && mob.isOnGround() && bot.cooldown <= 6
                && random.nextDouble() < bot.level.crit) {
            bot.critPending = true;
            walk(bot, forward, side, true, dist > range);
            return;
        }
        boolean fallingCritWindow = bot.critPending && !mob.isOnGround()
                && mob.getVelocity().getY() < -0.05 && mob.getFallDistance() > 0.08f;
        walk(bot, forward, side, swim || hop, dist > range);

        if (bot.cooldown <= 0 && inAttackRange && (!bot.critPending || fallingCritWindow)) {
            mob.swingMainHand();
            boolean landed = random.nextDouble() >= bot.level.miss;
            if (landed) {
                mob.attack(enemy);
                if (enemy.getUniqueId().equals(bot.comboTarget) && bot.comboWindow > 0)
                    bot.comboHits = Math.min(5, bot.comboHits + 1);
                else {
                    bot.comboTarget = enemy.getUniqueId();
                    bot.comboHits = 1;
                }
                bot.comboWindow = 40;
                bot.wTapTicks = elapsedTicks + 1;
                if (bot.comboHits >= 2 && random.nextBoolean()) bot.strafe = -bot.strafe;
            } else {
                bot.comboHits = 0;
                bot.comboTarget = enemy.getUniqueId();
                bot.comboWindow = 0;
            }
            bot.cooldown = bot.level.cooldown;
            bot.critPending = false;
        } else if (bot.critPending && mob.isOnGround()) {
            // Đã tiếp đất mà không có cửa sổ rơi (ví dụ bị chặn trần), bỏ lần crit để tránh kẹt AI.
            bot.critPending = false;
        }
    }

    private boolean globalModeEnabled(String key) { return plugin.getConfig().getBoolean("bot.modes." + key, false); }

    private boolean globalElyTechniqueEnabled(String key) {
        return plugin.getConfig().getBoolean("bot.modes." + key, globalModeEnabled("ely"));
    }

    private void applyModeFlags(Bot bot) {
        bot.maceEnabled = globalModeEnabled("mace");
        bot.spearEnabled = globalModeEnabled("spear");
        bot.cartEnabled = globalModeEnabled("cart");
        bot.elyEnabled = globalModeEnabled("ely");
        bot.elyMaceEnabled = bot.elyEnabled && globalElyTechniqueEnabled("ely-mace");
        bot.elySpearEnabled = bot.elyEnabled && globalElyTechniqueEnabled("ely-spear");
    }

    private void applyGlobalModes() {
        for (Bot bot : bots.values()) {
            applyModeFlags(bot);
            if (bot.maceEnabled) bot.techniques.addAll(EnumSet.of(Technique.STUN_SLAM, Technique.MACE_SWAP, Technique.JUMP_RESET));
            if (bot.spearEnabled) bot.techniques.addAll(EnumSet.of(Technique.SPEAR_REACH, Technique.SPEAR_SWAP, Technique.JUMP_RESET));
            if (bot.elyMaceEnabled) bot.techniques.addAll(EnumSet.of(Technique.ELY_MACE, Technique.JUMP_RESET));
            if (bot.elySpearEnabled) bot.techniques.addAll(EnumSet.of(Technique.ELY_SPEAR, Technique.JUMP_RESET));
            if (bot.cartEnabled) bot.techniques.addAll(EnumSet.of(Technique.CART_CROSSBOW, Technique.CART_BOW, Technique.JUMP_RESET));
            equipModeItems(bot);
        }
    }

    private void configureDefaultTechniques(Bot bot) {
        if (bot.maceEnabled) bot.techniques.addAll(EnumSet.of(Technique.STUN_SLAM, Technique.MACE_SWAP, Technique.JUMP_RESET));
        if (bot.spearEnabled) bot.techniques.addAll(EnumSet.of(Technique.SPEAR_REACH, Technique.SPEAR_SWAP, Technique.JUMP_RESET));
        if (bot.elyMaceEnabled) bot.techniques.addAll(EnumSet.of(Technique.ELY_MACE, Technique.JUMP_RESET));
        if (bot.elySpearEnabled) bot.techniques.addAll(EnumSet.of(Technique.ELY_SPEAR, Technique.JUMP_RESET));
        if (bot.cartEnabled) bot.techniques.addAll(EnumSet.of(Technique.CART_CROSSBOW, Technique.CART_BOW, Technique.JUMP_RESET));
        if (bot.mode == CombatMode.PEARL) bot.techniques.add(Technique.JUMP_RESET);
    }

    private void equipModeItems(Bot bot) {
        Player p = bot.mob;
        for (Material material : List.of(Material.MACE, Material.ELYTRA, Material.ENDER_PEARL, Material.TNT_MINECART, Material.CROSSBOW, Material.BOW)) p.getInventory().remove(material);
        Material spearType = bestSpear();
        if (spearType != null) p.getInventory().remove(spearType);
        if (bot.maceEnabled || bot.elyMaceEnabled) addIfAvailable(p, "MACE", 1);
        if (bot.spearEnabled || bot.elySpearEnabled) addBestSpear(p);
        if (bot.elyEnabled) addIfAvailable(p, "ELYTRA", 1);
        if (bot.cartEnabled) { addIfAvailable(p, "TNT_MINECART", 4); addIfAvailable(p, "CROSSBOW", 1); addIfAvailable(p, "BOW", 1); addIfAvailable(p, "ARROW", 64); }
        if (bot.mode == CombatMode.PEARL) addIfAvailable(p, "ENDER_PEARL", 8);
    }

    private void addIfAvailable(Player player, String materialName, int amount) {
        Material material = Material.matchMaterial(materialName);
        if (material != null) player.getInventory().addItem(new ItemStack(material, amount));
    }

    private Material bestSpear() {
        for (String name : List.of("NETHERITE_SPEAR", "DIAMOND_SPEAR", "IRON_SPEAR", "COPPER_SPEAR",
                "GOLDEN_SPEAR", "STONE_SPEAR", "WOODEN_SPEAR")) {
            Material material = Material.matchMaterial(name);
            if (material != null) return material;
        }
        return null;
    }

    private void addBestSpear(Player player) {
        Material spear = bestSpear();
        if (spear != null) player.getInventory().addItem(new ItemStack(spear));
    }

    private Material selectCombatWeapon(Player mob, LivingEntity enemy, Material configuredSword) {
        boolean blocking = enemy instanceof Player player && player.isBlocking();
        boolean heavyArmor = false;
        EntityEquipment equipment = enemy.getEquipment();
        if (equipment != null) {
            int highTierPieces = 0;
            for (ItemStack armor : equipment.getArmorContents()) {
                if (armor != null && !armor.getType().isAir()
                        && armorTier(armor.getType()) >= 5) highTierPieces++;
            }
            heavyArmor = highTierPieces >= 2;
        }

        Material axe = (blocking || heavyArmor) ? bestAvailableAxe(mob) : null;
        if (axe != null) return axe;
        return configuredSword;
    }

    private Material bestAvailableAxe(Player player) {
        for (Material axe : List.of(Material.NETHERITE_AXE, Material.DIAMOND_AXE, Material.IRON_AXE,
                Material.STONE_AXE, Material.GOLDEN_AXE, Material.WOODEN_AXE)) {
            if (player.getInventory().contains(axe)) return axe;
        }
        return null;
    }

    private boolean hasTechnique(Bot bot, Technique technique) { return bot.techniques.contains(technique); }

    private boolean runPvPTech(Bot bot, LivingEntity enemy, double dist, boolean swim) {
        Player mob = bot.mob;
        int elapsedTicks = thinkInterval();
        if (bot.pearlCooldown > 0) bot.pearlCooldown -= elapsedTicks;
        if (bot.cartCooldown > 0) bot.cartCooldown -= elapsedTicks;

        if (bot.mode == CombatMode.PEARL && dist > 9 && bot.pearlCooldown <= 0
                && mob.getInventory().contains(Material.ENDER_PEARL)) {
            // Predict where a moving target will be when the pearl reaches it.
            // Cap the lead so sudden knockback or extreme velocity cannot cause wild throws.
            Vector lead = enemy.getVelocity().clone().multiply(5.0);
            if (lead.lengthSquared() > 16.0) lead.normalize().multiply(4.0);
            Location aimPoint = enemy.getEyeLocation().clone().add(lead);
            Vector direction = aimPoint.toVector().subtract(mob.getEyeLocation().toVector());
            if (direction.lengthSquared() < 0.01) direction = enemy.getEyeLocation().toVector()
                    .subtract(mob.getEyeLocation().toVector());
            direction.normalize();
            faceLocation(bot, aimPoint);
            mob.launchProjectile(EnderPearl.class, direction.multiply(1.45));
            mob.getInventory().removeItem(new ItemStack(Material.ENDER_PEARL, 1));
            bot.pearlCooldown = techCooldown(bot, 70);
            bot.fake.input(0, 0, swim, false);
            return true;
        }

        if (bot.maceEnabled || bot.elyMaceEnabled) {
            Material mace = Material.matchMaterial("MACE");
            if (mace != null && mob.getInventory().contains(mace)) {
                if (!hasTechnique(bot, Technique.MACE_SWAP) || bot.macePhase > 0) hold(mob, mace);
                else hold(mob, bot.sword);
                face(bot, enemy);
                if (mob.isOnGround() && dist > 3.2 && dist < 11 && bot.macePhase == 0) {
                    hold(mob, mace);
                    bot.macePhase = 1;
                    mob.setVelocity(new Vector(0, techJump(bot), 0));
                    bot.fake.input(0, 0, true, false);
                    return true;
                }
                if (bot.macePhase > 0) {
                    if (mob.getVelocity().getY() < -0.25 && dist <= 4.8 && mob.hasLineOfSight(enemy)) {
                        mob.swingMainHand(); mob.attack(enemy); bot.macePhase = 0;
                        bot.cooldown = techCooldown(bot, 18); return true;
                    }
                    if (mob.isOnGround() || bot.macePhase++ > 45) bot.macePhase = 0;
                    else { bot.fake.input(dist > 3 ? 1f : 0f, 0f, false, false); return true; }
                }
            }
        }

        if (bot.spearEnabled || bot.elySpearEnabled) {
            Material spear = bestSpear();
            if (spear != null && mob.getInventory().contains(spear)) {
                boolean useSpear = !hasTechnique(bot, Technique.SPEAR_SWAP) || dist > 3.2;
                hold(mob, useSpear ? spear : bot.sword);
                face(bot, enemy);
                double reach = useSpear && hasTechnique(bot, Technique.SPEAR_REACH) ? 4.6 : 3.2;
                if (dist > reach - 0.5) {
                    Vector lunge = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                    if (lunge.lengthSquared() > 0.01 && dist < 7 && bot.cooldown <= 0) {
                        mob.setVelocity(lunge.normalize().multiply(bot.techLevel.ordinal() >= Level.HARD.ordinal() ? 0.72 : 0.42)
                                .setY(mob.getVelocity().getY()));
                    }
                    walk(bot, 1f, 0f, swim, true); return true;
                }
                if (bot.cooldown <= 0 && mob.hasLineOfSight(enemy)) {
                    mob.swingMainHand(); mob.attack(enemy); bot.cooldown = techCooldown(bot, 14); return true;
                }
            }
        }

        if (bot.elyEnabled && mob.getInventory().contains(Material.ELYTRA) && dist > 7) {
            mob.getEquipment().setChestplate(new ItemStack(Material.ELYTRA)); face(bot, enemy);
            if (mob.isOnGround()) {
                Vector launch = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).normalize();
                mob.setVelocity(launch.multiply(0.75).setY(0.72));
                bot.fake.input(0, 0, true, false);
            } else {
                mob.setGliding(true);
                Vector glide = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).normalize();
                mob.setVelocity(glide.multiply(techSpeed(bot)).setY(Math.max(-0.15, mob.getVelocity().getY())));
            }
            return true;
        }

        if (bot.cartEnabled) {
            boolean crossbow = hasTechnique(bot, Technique.CART_CROSSBOW);
            boolean bow = hasTechnique(bot, Technique.CART_BOW);
            if (dist > 7 && mob.hasLineOfSight(enemy) && bot.cooldown <= 0 && (crossbow || bow)) {
                boolean useCrossbow = crossbow;
                hold(mob, useCrossbow ? Material.CROSSBOW : Material.BOW);
                Vector aim = enemy.getEyeLocation().toVector().subtract(mob.getEyeLocation().toVector()).normalize();
                Arrow arrow = mob.launchProjectile(Arrow.class, aim.multiply(useCrossbow ? 3.0 : 2.6));
                arrow.setDamage(bot.techLevel.ordinal() >= Level.HARD.ordinal() ? 5.0 : 3.0);
                bot.cooldown = techCooldown(bot, useCrossbow ? 28 : 22); return true;
            }
            if (bot.cartCooldown <= 0 && dist >= 5 && dist <= 14) {
                spawnTntMinecart(enemy.getLocation(), mob);
                bot.cartCooldown = techCooldown(bot, 120);
            }
        }
        return false;
    }

    private double techJump(Bot bot) {
        return switch (bot.techLevel) { case EASY -> 0.72; case NORMAL -> 0.9; case HARD -> 1.08; case PERFECT -> 1.18; };
    }
    private double techSpeed(Bot bot) {
        return switch (bot.techLevel) { case EASY -> 0.55; case NORMAL -> 0.72; case HARD -> 0.9; case PERFECT -> 1.05; };
    }
    private int techCooldown(Bot bot, int base) {
        return switch (bot.techLevel) { case EASY -> (int)(base * 1.5); case NORMAL -> base;
            case HARD -> Math.max(5, (int)(base * 0.8)); case PERFECT -> Math.max(4, (int)(base * 0.65)); };
    }

    private void spawnTntMinecart(Location target, Player shooter) {
        Vector direction = target.toVector().subtract(shooter.getLocation().toVector()).setY(0);
        if (direction.lengthSquared() < 0.01) return;
        direction.normalize();
        Location spawn = shooter.getLocation().clone().add(direction.clone().multiply(
                Math.max(1.5, shooter.getLocation().distance(target) * 0.65)));
        spawn.setY(target.getY());
        try {
            Entity entity = target.getWorld().spawnEntity(spawn, EntityType.TNT_MINECART);
            if (entity instanceof ExplosiveMinecart cart) {
                cart.setVelocity(direction.multiply(0.65));
                cart.setFuseTicks(45);
            } else entity.remove();
        } catch (IllegalArgumentException ignored) { }
    }

    /**
     * Né projectile đang bay tới bằng cách dự đoán điểm va chạm trong vài tick.
     * Chỉ xử lý projectile có quỹ đạo hội tụ với bot; không né đạn của đồng đội/chủ bot.
     */
    private boolean dodgeIncomingProjectile(Bot bot) {
        Player mob = bot.mob;
        if (bot.projectileDodgeCooldown > 0) {
            bot.projectileDodgeCooldown--;
            return false;
        }

        Projectile threat = null;
        Vector threatVelocity = null;
        Vector closestOffset = null;
        double closestImpact = 1.45;
        double bestTime = Double.MAX_VALUE;

        for (Entity nearby : mob.getNearbyEntities(12.0, 6.0, 12.0)) {
            if (!(nearby instanceof Projectile projectile) || !projectile.isValid()) continue;
            if (projectile instanceof EnderPearl) continue;
            if (projectile.getShooter() instanceof Entity shooter) {
                if (shooter.equals(mob) || (bot.owner != null && shooter.getUniqueId().equals(bot.owner))) continue;
                Team shooterTeam = teamOf(shooter);
                if (shooterTeam != null && shooterTeam == bot.team) continue;
            }

            Vector relative = projectile.getLocation().toVector().subtract(mob.getLocation().toVector());
            Vector relativeVelocity = projectile.getVelocity().clone().subtract(mob.getVelocity());
            double speedSquared = relativeVelocity.lengthSquared();
            if (speedSquared < 0.04) continue;

            double time = -relative.dot(relativeVelocity) / speedSquared;
            if (time < 0.0 || time > 8.0 || time >= bestTime) continue;
            Vector missVector = relative.clone().add(relativeVelocity.clone().multiply(time));
            double missDistance = missVector.length();
            if (missDistance < closestImpact) {
                closestImpact = missDistance;
                bestTime = time;
                threat = projectile;
                threatVelocity = projectile.getVelocity().clone();
                closestOffset = missVector;
            }
        }

        if (threat == null || threatVelocity == null) return false;

        Vector lateral = new Vector(-threatVelocity.getZ(), 0, threatVelocity.getX());
        if (lateral.lengthSquared() < 0.001) {
            lateral = mob.getLocation().getDirection().setY(0).crossProduct(new Vector(0, 1, 0));
        }
        if (lateral.lengthSquared() < 0.001) return false;
        lateral.normalize();

        // Chọn phía làm bot rời xa đường bay dự đoán, thay vì luôn né cùng một hướng.
        double side = closestOffset == null ? 0.0 : closestOffset.dot(lateral);
        if (Math.abs(side) < 0.05) side = random.nextBoolean() ? 1.0 : -1.0;
        else side = side > 0 ? -1.0 : 1.0;

        Location left = mob.getLocation().clone().add(lateral.clone().multiply(side * 1.4));
        Location right = mob.getLocation().clone().add(lateral.clone().multiply(-side * 1.4));
        boolean leftClear = left.getBlock().isPassable() && left.clone().add(0, 1, 0).getBlock().isPassable();
        boolean rightClear = right.getBlock().isPassable() && right.clone().add(0, 1, 0).getBlock().isPassable();
        if (!leftClear && rightClear) side = -side;
        else if (!leftClear) return false;

        bot.fake.input(0f, (float) side, mob.isInWater() || bot.fake.bumped(), true);
        bot.projectileDodgeCooldown = 10;
        return true;
    }

    // Tìm waypoint bằng A* cục bộ; giới hạn bán kính và số node để không gây spike khi có nhiều bot.
    private Location navigationWaypoint(Bot bot, Location goal) {
        Player mob = bot.mob;
        Location current = mob.getLocation();
        if (goal == null || goal.getWorld() == null || !goal.getWorld().equals(current.getWorld())) return goal;

        boolean sameGoal = bot.navGoal != null && bot.navGoal.getWorld().equals(goal.getWorld())
                && bot.navGoal.getBlockX() == goal.getBlockX()
                && bot.navGoal.getBlockY() == goal.getBlockY()
                && bot.navGoal.getBlockZ() == goal.getBlockZ();
        if (!sameGoal) {
            bot.navGoal = goal.clone();
            bot.navWaypoint = null;
            bot.navRepathCooldown = 0;
        }
        if (bot.navWaypoint != null && current.distanceSquared(bot.navWaypoint) <= 2.0) {
            bot.navWaypoint = null;
            bot.navRepathCooldown = 0;
        }
        if (bot.navWaypoint != null && bot.navRepathCooldown > 0) {
            bot.navRepathCooldown--;
            return bot.navWaypoint;
        }

        NavPos start = new NavPos(current.getBlockX(), current.getBlockY(), current.getBlockZ());
        NavPos target = new NavPos(goal.getBlockX(), goal.getBlockY(), goal.getBlockZ());
        if (!isNavigationStandable(current.getWorld(), start)) {
            bot.navWaypoint = goal.clone();
            bot.navRepathCooldown = 5;
            return bot.navWaypoint;
        }

        Comparator<NavNode> order = Comparator.comparingDouble(NavNode::score);
        PriorityQueue<NavNode> open = new PriorityQueue<>(order);
        Map<NavPos, Double> bestCosts = new HashMap<>();
        NavNode root = new NavNode(start, 0, navigationHeuristic(start, target), null);
        open.add(root);
        bestCosts.put(start, 0.0);
        NavNode bestFrontier = root;
        double bestHeuristic = navigationHeuristic(start, target);
        NavNode reached = null;
        int expanded = 0;
        final int radius = 12;
        final int maxExpanded = 220;
        final int[][] directions = {
                {1, 0}, {-1, 0}, {0, 1}, {0, -1},
                {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
        };

        while (!open.isEmpty() && expanded++ < maxExpanded) {
            NavNode node = open.poll();
            if (node.cost() > bestCosts.getOrDefault(node.pos(), Double.POSITIVE_INFINITY) + 0.001) continue;
            NavPos pos = node.pos();
            double h = navigationHeuristic(pos, target);
            if (h < bestHeuristic) {
                bestHeuristic = h;
                bestFrontier = node;
            }
            if (Math.abs(pos.x() - target.x()) <= 1 && Math.abs(pos.z() - target.z()) <= 1
                    && Math.abs(pos.y() - target.y()) <= 1) {
                reached = node;
                break;
            }

            for (int[] direction : directions) {
                int nx = pos.x() + direction[0];
                int nz = pos.z() + direction[1];
                if (Math.abs(nx - start.x()) > radius || Math.abs(nz - start.z()) > radius) continue;
                boolean diagonal = direction[0] != 0 && direction[1] != 0;
                if (diagonal && (!isNavigationStandable(current.getWorld(),
                        new NavPos(pos.x() + direction[0], pos.y(), pos.z()))
                        || !isNavigationStandable(current.getWorld(),
                        new NavPos(pos.x(), pos.y(), pos.z() + direction[1])))) continue;

                NavPos next = null;
                for (int yOffset : new int[]{0, 1, -1}) {
                    NavPos candidate = new NavPos(nx, pos.y() + yOffset, nz);
                    if (isNavigationStandable(current.getWorld(), candidate)) {
                        next = candidate;
                        break;
                    }
                }
                if (next == null) continue;
                double stepCost = diagonal ? 1.41421356237 : 1.0;
                if (next.y() != pos.y()) stepCost += 0.35;
                if (current.getWorld().getBlockAt(next.x(), next.y(), next.z()).isLiquid()) stepCost += 2.0;
                double newCost = node.cost() + stepCost;
                if (newCost + 0.001 >= bestCosts.getOrDefault(next, Double.POSITIVE_INFINITY)) continue;
                bestCosts.put(next, newCost);
                open.add(new NavNode(next, newCost, newCost + navigationHeuristic(next, target),
                        node));
            }
        }

        NavNode pathEnd = reached != null ? reached : bestFrontier;
        NavNode firstStep = pathEnd;
        while (firstStep.parent() != null && firstStep.parent() != root) firstStep = firstStep.parent();
        if (firstStep == root || firstStep.pos().equals(start)) {
            // Không có ô an toàn để tiến: đứng lại thay vì lao thẳng vào tường/vực.
            bot.navWaypoint = current.clone();
        } else {
            NavPos p = firstStep.pos();
            bot.navWaypoint = new Location(current.getWorld(), p.x() + 0.5, p.y(), p.z() + 0.5);
        }
        bot.navRepathCooldown = 8;
        return bot.navWaypoint;
    }

    private boolean isNavigationStandable(World world, NavPos pos) {
        int chunkX = pos.x() >> 4;
        int chunkZ = pos.z() >> 4;
        if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
        var feet = world.getBlockAt(pos.x(), pos.y(), pos.z());
        var head = feet.getRelative(0, 1, 0);
        var floor = feet.getRelative(0, -1, 0);
        if (!feet.isPassable() || !head.isPassable()) return false;
        return floor.getType().isSolid() || feet.isLiquid() || feet.getType() == Material.LADDER;
    }

    private double navigationHeuristic(NavPos from, NavPos to) {
        int dx = Math.abs(from.x() - to.x());
        int dz = Math.abs(from.z() - to.z());
        int diagonal = Math.min(dx, dz);
        int straight = Math.max(dx, dz) - diagonal;
        return diagonal * 1.41421356237 + straight + Math.abs(from.y() - to.y()) * 1.5;
    }

    private void walk(Bot bot, float forward, float side, boolean jump, boolean sprint) {
        Player mob = bot.mob;
        boolean obstacle = false;
        if (forward > 0 && mob.isOnGround()) {
            Vector direction = mob.getLocation().getDirection().setY(0);
            if (direction.lengthSquared() > 0.001) {
                direction.normalize();
                Vector right = new Vector(-direction.getZ(), 0, direction.getX());
                Location ahead = mob.getLocation().clone().add(direction.clone().multiply(0.85));
                var feetBlock = ahead.getBlock();
                var headBlock = feetBlock.getRelative(0, 1, 0);
                var aboveBlock = feetBlock.getRelative(0, 2, 0);
                boolean lowObstacle = !feetBlock.isPassable() && headBlock.isPassable()
                        && aboveBlock.isPassable() && feetBlock.getRelative(0, -1, 0).isSolid();
                boolean blocked = !lowObstacle && (!feetBlock.isPassable()
                        || !headBlock.isPassable() || !hasSafeFooting(ahead));

                if (lowObstacle) {
                    obstacle = true;
                } else if (blocked) {
                    Location left = mob.getLocation().clone()
                            .add(direction.clone().multiply(0.75)).subtract(right.clone().multiply(1.0));
                    Location rightSide = mob.getLocation().clone()
                            .add(direction.clone().multiply(0.75)).add(right.clone().multiply(1.0));
                    boolean leftSafe = hasSafeFooting(left);
                    boolean rightSafe = hasSafeFooting(rightSide);

                    if (leftSafe || rightSafe) {
                        float steer;
                        if (leftSafe && rightSafe) steer = bot.strafe >= 0 ? 1.0f : -1.0f;
                        else steer = rightSafe ? 1.0f : -1.0f;
                        // Chuyển hướng ngang để vòng qua tường hoặc mép vực, không phá strafe khi đường đang thông.
                        side = steer;
                        forward = 0.3f;
                    } else {
                        // Không có lối an toàn: dừng tiến để tránh lao xuống vực hoặc kẹt vào tường.
                        forward = 0.0f;
                        side = 0.0f;
                    }
                }
            }
        }
        boolean shouldJump = false;
        if ((jump || obstacle || (mob.isOnGround() && bot.fake.bumped() && forward > 0))
                && mob.isOnGround() && bot.jumpCooldown <= 0) {
            shouldJump = true;
            bot.jumpCooldown = obstacle ? 10 : 7;
        }
        if (bot.jumpCooldown > 0) bot.jumpCooldown--;
        // Sprint theo nhịp; khi áp sát mục tiêu bot sẽ đi bộ để giữ vị trí và đánh.
        boolean sprintNow = sprint && forward > 0 && mob.isOnGround()
                && Math.floorMod(botTick + bot.thinkOffset, 80) < 48;
        bot.fake.input(forward, side, shouldJump, sprintNow);
    }

    private boolean hasSafeFooting(Location position) {
        if (position == null || position.getWorld() == null) return false;
        int chunkX = position.getBlockX() >> 4;
        int chunkZ = position.getBlockZ() >> 4;
        if (!position.getWorld().isChunkLoaded(chunkX, chunkZ)) return false;

        var feet = position.getBlock();
        var head = feet.getRelative(0, 1, 0);
        var floor = feet.getRelative(0, -1, 0);
        if (!feet.isPassable() || !head.isPassable()) return false;
        return floor.isSolid() || feet.isLiquid() || feet.getType() == Material.LADDER;
    }

    private void facePursuitTarget(Bot bot, LivingEntity target, double distance) {
        Vector velocity = target.getVelocity().clone().setY(0);
        if (velocity.lengthSquared() > 0.0025) {
            double leadTicks = Math.max(1.0, Math.min(5.0, distance / 3.5));
            Vector lead = velocity.multiply(leadTicks);
            if (lead.lengthSquared() > 2.25) lead.normalize().multiply(1.5);
            Location predicted = target.getLocation().clone().add(lead);
            predicted.setY(target.getEyeLocation().getY());
            faceLocation(bot, predicted);
        } else {
            face(bot, target);
        }
    }

    private void face(Bot bot, LivingEntity target) { face(bot, target, 0); }

    private void faceLocation(Bot bot, Location target) {
        Vector d = target.toVector().subtract(bot.mob.getEyeLocation().toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ())));
        bot.fake.look(yaw, pitch);
    }

    private void face(Bot bot, LivingEntity target, float turn) {
        Vector d = target.getEyeLocation().toVector().subtract(bot.mob.getEyeLocation().toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())) + turn;
        float pitch = turn == 0 ? (float) -Math.toDegrees(Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ()))) : 0;
        bot.fake.look(yaw, pitch);
    }

    // Chọn món đồ đang có trong inventory; không tạo bản sao và không ghi đè món đang cầm.
    private void hold(Player mob, Material type) {
        if (mob.getInventory().getItemInMainHand().getType() == type) return;
        for (int slot = 0; slot < mob.getInventory().getStorageContents().length; slot++) {
            ItemStack item = mob.getInventory().getItem(slot);
            if (item != null && item.getType() == type) {
                mob.getInventory().setHeldItemSlot(Math.min(slot, 8));
                if (slot > 8) {
                    ItemStack selected = mob.getInventory().getItem(slot);
                    ItemStack displaced = mob.getInventory().getItemInMainHand();
                    mob.getInventory().setItem(slot, displaced);
                    mob.getInventory().setItemInMainHand(selected);
                }
                return;
            }
        }
        // Một số hành vi chiến đấu cũ cần vật phẩm nền (ví dụ kiếm cấu hình).
        // Chỉ thêm nếu thực sự chưa có, không thay thế vật phẩm khác.
        Map<Integer, ItemStack> leftovers = mob.getInventory().addItem(new ItemStack(type));
        if (leftovers.isEmpty()) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack item = mob.getInventory().getItem(slot);
                if (item != null && item.getType() == type) {
                    mob.getInventory().setHeldItemSlot(slot);
                    return;
                }
            }
        }
    }

    private int armorTier(Material material) {
        String name = material.name();
        if (name.contains("NETHERITE")) return 6;
        if (name.contains("DIAMOND")) return 5;
        if (name.contains("IRON")) return 4;
        if (name.contains("CHAINMAIL")) return 3;
        if (name.contains("GOLDEN")) return 2;
        if (name.contains("LEATHER")) return 1;
        if (name.equals("TURTLE_HELMET")) return 2;
        return 0;
    }

    // Tự trang bị giáp tốt hơn từ túi đồ, cất giáp cũ lại thay vì làm mất.
    private void manageArmor(Bot bot) {
        Player mob = bot.mob;
        if (Boolean.FALSE.equals(hornState.get(bot.team))) return;
        var inventory = mob.getInventory();
        var equipment = mob.getEquipment();
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        ItemStack[] worn = {equipment.getHelmet(), equipment.getChestplate(), equipment.getLeggings(), equipment.getBoots()};
        for (int i = 0; i < slots.length; i++) {
            int bestSlot = -1;
            int bestTier = armorTier(worn[i] == null ? Material.AIR : worn[i].getType());
            for (int slot = 0; slot < 36; slot++) {
                ItemStack candidate = inventory.getItem(slot);
                if (candidate == null || candidate.getType().isAir()) continue;
                if (candidate.getType().getEquipmentSlot() != slots[i]) continue;
                int tier = armorTier(candidate.getType());
                if (tier > bestTier) { bestTier = tier; bestSlot = slot; }
            }
            if (bestSlot < 0) continue;
            ItemStack replacement = inventory.getItem(bestSlot).clone();
            ItemStack previous = worn[i];
            if (previous != null && !previous.getType().isAir()) {
                Map<Integer, ItemStack> overflow = inventory.addItem(previous.clone());
                for (ItemStack item : overflow.values()) mob.getWorld().dropItemNaturally(mob.getLocation(), item);
            }
            inventory.setItem(bestSlot, null);
            switch (slots[i]) {
                case HEAD -> equipment.setHelmet(replacement);
                case CHEST -> equipment.setChestplate(replacement);
                case LEGS -> equipment.setLeggings(replacement);
                case FEET -> equipment.setBoots(replacement);
                default -> { }
            }
        }
    }

    /**
     * Emergency equipment decision: reserve a totem for critical health, temporarily
     * replacing the offhand item and restoring it when the danger window has passed.
     * Inventory contents are moved, never duplicated or discarded.
     */
    private void manageEmergencyTotem(Bot bot) {
        Player mob = bot.mob;
        var inventory = mob.getInventory();
        if (bot.totemSwapActive) {
            bot.totemSwapTicks = Math.max(0, bot.totemSwapTicks - 20);
            if (bot.totemSwapTicks == 0 || mob.getHealth() >= mob.getAttribute(Attribute.MAX_HEALTH).getValue() * 0.55) {
                ItemStack current = inventory.getItemInOffHand();
                if (current != null && current.getType() == Material.TOTEM_OF_UNDYING) {
                    Map<Integer, ItemStack> overflow = inventory.addItem(current.clone());
                    for (ItemStack item : overflow.values()) mob.getWorld().dropItemNaturally(mob.getLocation(), item);
                }
                ItemStack restore = bot.savedOffhand;
                inventory.setItemInOffHand(restore == null ? new ItemStack(Material.AIR) : restore);
                bot.savedOffhand = null;
                bot.totemSwapActive = false;
                bot.totemSwapTicks = 0;
            }
            return;
        }
        double maxHealth = mob.getAttribute(Attribute.MAX_HEALTH).getValue();
        if (mob.getHealth() > maxHealth * 0.30 || inventory.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING)
            return;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType() != Material.TOTEM_OF_UNDYING) continue;
            bot.savedOffhand = inventory.getItemInOffHand().clone();
            inventory.setItemInOffHand(item.clone());
            inventory.setItem(slot, null);
            bot.totemSwapActive = true;
            bot.totemSwapTicks = 100;
            return;
        }
    }

    /**
     * Collect useful combat drops without deleting items that do not fit.
     * The scan is deliberately local and throttled by the existing 20-tick equipment cycle.
     */
    private void manageCombatLoot(Bot bot) {
        Player mob = bot.mob;
        if (Boolean.FALSE.equals(hornState.get(bot.team))) return;
        for (Item drop : mob.getWorld().getNearbyEntities(mob.getLocation(), 3.5, 2.5, 3.5).stream()
                .filter(Item.class::isInstance).map(Item.class::cast).toList()) {
            if (!drop.isValid() || drop.isDead() || drop.getPickupDelay() > 0) continue;
            ItemStack stack = drop.getItemStack();
            Material type = stack.getType();
            String name = type.name();
            boolean useful = type.isEdible() || type == Material.TOTEM_OF_UNDYING
                    || type == Material.SHIELD || type == Material.ENDER_PEARL
                    || type == Material.ARROW || type == Material.SPECTRAL_ARROW
                    || type == Material.TIPPED_ARROW || type == Material.GOLDEN_APPLE
                    || type == Material.ENCHANTED_GOLDEN_APPLE
                    || name.endsWith("_SWORD") || name.endsWith("_AXE")
                    || name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                    || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")
                    || type == Material.BOW || type == Material.CROSSBOW
                    || type == Material.TRIDENT || type == Material.MACE;
            if (!useful) continue;
            Map<Integer, ItemStack> leftovers = mob.getInventory().addItem(stack.clone());
            if (leftovers.isEmpty()) {
                drop.remove();
            } else {
                ItemStack remaining = leftovers.values().iterator().next();
                drop.setItemStack(remaining);
            }
        }
    }

    // đang giơ khiên: quay mặt về người bắn, tiến chậm, địch sát thì vẫn chém
    private void guard(Bot bot) {
        Player mob = bot.mob;
        bot.fake.input(0, 0, mob.isInWater(), false);
        if (!(getServer().getEntity(bot.threat) instanceof LivingEntity shooter)
                || shooter.isDead() || !shooter.getWorld().equals(mob.getWorld())) return;
        face(bot, shooter);
        if (mob.getLocation().distanceSquared(shooter.getLocation()) > 9) {
            bot.fake.input(1, 0, mob.isInWater() || bot.fake.bumped(), false);
        }
        if (!mob.hasActiveItem()) mob.startUsingItem(EquipmentSlot.OFF_HAND);
    }

    private void raiseShields(Team team, LivingEntity shooter) {
        for (Bot bot : bots.values()) {
            if (bot.team != team || !bot.mob.getWorld().equals(shooter.getWorld())) continue;
            if (bot.mob.getLocation().distanceSquared(shooter.getLocation()) > 48 * 48) continue;
            bot.guard = 60; // 3 giây, bị bắn tiếp thì tính lại
            bot.threat = shooter.getUniqueId();
            bot.eating = 0;
            bot.draw = 0;
            bot.mob.clearActiveItem();
            hold(bot.mob, bot.sword);
            bot.mob.getEquipment().setItemInOffHand(new ItemStack(Material.SHIELD));
            face(bot, shooter);
            bot.mob.startUsingItem(EquipmentSlot.OFF_HAND);
        }
    }

    // địch bắn tên về phía một đồng đội (người hoặc bot) thì cả đội bot giơ khiên
    @EventHandler(ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof AbstractArrow arrow)
                || !(arrow.getShooter() instanceof LivingEntity shooter)) return;
        Team from = teamOf(shooter);
        if (from == null || arrow.getVelocity().lengthSquared() < 0.01) return;
        Vector direction = arrow.getVelocity().normalize();
        Set<Team> targeted = new HashSet<>();
        for (LivingEntity target : shooter.getWorld().getLivingEntities()) {
            Team t = teamOf(target);
            if (t == null || t == from) continue;
            Vector to = target.getEyeLocation().toVector().subtract(arrow.getLocation().toVector());
            if (to.lengthSquared() > 48 * 48 || to.lengthSquared() < 0.01) continue;
            if (direction.dot(to.normalize()) > 0.94) targeted.add(t); // lệch dưới khoảng 20 độ
        }
        targeted.forEach(t -> raiseShields(t, shooter));
    }

    // Chuyển bot sang hotbar slot trống mà không làm mất vật phẩm đang cầm.
    private void selectEmptyHandSlot(Player mob) {
        var inv = mob.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item == null || item.getType().isAir()) {
                mob.clearActiveItem();
                inv.setHeldItemSlot(slot);
                return;
            }
        }

        // Nếu hotbar kín, cất vật phẩm tay chính vào ô trống trong túi đồ.
        ItemStack held = inv.getItemInMainHand();
        if (held != null && !held.getType().isAir()) {
            for (int slot = 9; slot < inv.getStorageContents().length; slot++) {
                ItemStack item = inv.getItem(slot);
                if (item == null || item.getType().isAir()) {
                    inv.setItem(slot, held.clone());
                    inv.setItemInMainHand(new ItemStack(Material.AIR));
                    return;
                }
            }
        }
    }

    // Cất vật phẩm tay phụ vào túi đồ; nếu túi đã kín thì thả xuống đất để không còn cầm.
    private void clearOffhandPreservingItem(Player mob) {
        ItemStack offhand = mob.getInventory().getItemInOffHand();
        if (offhand == null || offhand.getType().isAir()) return;
        Map<Integer, ItemStack> leftovers = mob.getInventory().addItem(offhand.clone());
        mob.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
        for (ItemStack leftover : leftovers.values()) {
            mob.getWorld().dropItemNaturally(mob.getLocation(), leftover);
        }
    }

    // ---------- Tù và (goat horn) ----------

    private void applyHorn(Bot bot, boolean armored) {
        Player mob = bot.mob;
        bot.formationTarget = null;
        bot.hornInvisible = !armored;
        if (armored) {
            bot.hornScatterTarget = null;
            bot.moveTarget = null;
            mob.removePotionEffect(PotionEffectType.INVISIBILITY);
            // Mặc lại từng mảnh giáp theo nhịp, giống thao tác trang bị của người chơi.
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < slots.length; i++) {
                EquipmentSlot slot = slots[i];
                long delay = i * 4L;
                getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (!isActiveHornTransition(bot, true)) return;
                    equipHornArmorPiece(bot, slot);
                    if (slot == EquipmentSlot.FEET) {
                        mob.getEquipment().setItemInMainHand(new ItemStack(bot.sword));
                        mob.getEquipment().setItemInOffHand(new ItemStack(Material.AIR));
                        if (setting("usePotions")) {
                            throwPotion(bot, Color.RED,
                                    new PotionEffect(PotionEffectType.STRENGTH, 90 * 20, 0),
                                    new PotionEffect(PotionEffectType.SPEED, 90 * 20, 0),
                                    new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 90 * 20, 0));
                        }
                    }
                }, delay);
            }
        } else {
            // Khi tàng hình, xóa lệnh bám chủ và tản bot ra các vị trí riêng biệt.
            bot.followTarget = null;
            bot.lookTarget = null;
            bot.moveTarget = bot.hornScatterTarget = createHornScatterTarget(bot);
            // Nhìn thẳng xuống chân trước khi ném bình tàng hình.
            float oldYaw = mob.getYaw();
            float oldPitch = mob.getPitch();
            mob.setRotation(oldYaw, 85.0f);
            bot.fake.look(oldYaw, 85.0f);
            if (setting("usePotions")) throwPotion(bot, Color.GRAY,
                    new PotionEffect(PotionEffectType.INVISIBILITY, 180 * 20, 0));

            selectEmptyHandSlot(mob);
            clearOffhandPreservingItem(mob);

            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < slots.length; i++) {
                EquipmentSlot slot = slots[i];
                long delay = (i + 1) * 4L;
                getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (!isActiveHornTransition(bot, false)) return;
                    removeHornArmorPiece(bot, slot);
                    if (slot == EquipmentSlot.FEET) {
                        // Giữ hướng nhìn cũ sau khi hoàn tất hoạt ảnh.
                        mob.setRotation(oldYaw, oldPitch);
                        bot.fake.look(oldYaw, oldPitch);
                    }
                }, delay);
            }
        }
    }

    private Location createHornScatterTarget(Bot bot) {
        Location origin = bot.mob.getLocation();
        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        double angle = random.nextDouble(0.0, Math.PI * 2.0);
        double distance = random.nextDouble(7.0, 13.0);
        Location target = origin.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        if (target.getWorld() != null && target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
            int y = target.getWorld().getHighestBlockYAt(target);
            target.setY(Math.max(target.getWorld().getMinHeight() + 1, y + 1));
            if (!target.getBlock().isPassable() || !target.clone().add(0, 1, 0).getBlock().isPassable()) {
                target = origin.clone().add(Math.cos(angle) * 5.0, 0, Math.sin(angle) * 5.0);
            }
        }
        return target;
    }

    private boolean isActiveHornTransition(Bot bot, boolean armored) {
        return bots.get(bot.mob.getUniqueId()) == bot
                && Boolean.valueOf(armored).equals(hornState.get(bot.team))
                && !bot.mob.isDead();
    }

    private ItemStack armorAt(Bot bot, EquipmentSlot slot) {
        var eq = bot.mob.getEquipment();
        return switch (slot) {
            case HEAD -> eq.getHelmet();
            case CHEST -> eq.getChestplate();
            case LEGS -> eq.getLeggings();
            case FEET -> eq.getBoots();
            default -> null;
        };
    }

    private void setArmorAt(Bot bot, EquipmentSlot slot, ItemStack item) {
        var eq = bot.mob.getEquipment();
        switch (slot) {
            case HEAD -> eq.setHelmet(item);
            case CHEST -> eq.setChestplate(item);
            case LEGS -> eq.setLeggings(item);
            case FEET -> eq.setBoots(item);
            default -> { }
        }
    }

    private void storeArmorItem(Player mob, ItemStack item) {
        if (item == null || item.getType().isAir()) return;
        Map<Integer, ItemStack> overflow = mob.getInventory().addItem(item.clone());
        for (ItemStack leftover : overflow.values()) {
            mob.getWorld().dropItemNaturally(mob.getLocation(), leftover);
        }
    }

    private void removeHornArmorPiece(Bot bot, EquipmentSlot slot) {
        ItemStack worn = armorAt(bot, slot);
        if (worn == null || worn.getType().isAir()) return;
        setArmorAt(bot, slot, null);
        storeArmorItem(bot.mob, worn);
    }

    private void equipHornArmorPiece(Bot bot, EquipmentSlot slot) {
        Player mob = bot.mob;
        Material desired = bot.gear.armor(switch (slot) {
            case HEAD -> "HELMET";
            case CHEST -> "CHESTPLATE";
            case LEGS -> "LEGGINGS";
            case FEET -> "BOOTS";
            default -> "";
        });
        ItemStack chosen = null;
        for (int i = 0; i < 36; i++) {
            ItemStack candidate = mob.getInventory().getItem(i);
            if (candidate != null && !candidate.getType().isAir() && candidate.getType() == desired) {
                chosen = candidate.clone();
                mob.getInventory().setItem(i, null);
                break;
            }
        }
        if (chosen == null) chosen = new ItemStack(desired);
        ItemStack previous = armorAt(bot, slot);
        if (previous != null && !previous.getType().isAir()) storeArmorItem(mob, previous);
        setArmorAt(bot, slot, chosen);
    }

    private void throwPotion(Bot bot, Color color, PotionEffect... effects) {
        ItemStack item = new ItemStack(Material.SPLASH_POTION);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setColor(color);
        for (PotionEffect effect : effects) meta.addCustomEffect(effect, true);
        item.setItemMeta(meta);
        bot.mob.swingMainHand();
        Vector throwDirection = bot.mob.getLocation().getDirection().normalize().multiply(0.55);
        bot.mob.launchProjectile(SplashPotion.class, throwDirection, p -> p.setItem(item));
    }

    // pot của bot chỉ tác dụng lên chính nó, địch đứng gần không được hưởng
    @EventHandler(ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof LivingEntity thrower)
                || !bots.containsKey(thrower.getUniqueId())) return;
        for (LivingEntity target : e.getAffectedEntities()) {
            if (!target.equals(thrower)) e.setIntensity(target, 0);
        }
        e.setIntensity(thrower, 1.0);
    }

    @EventHandler
    public void onHorn(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        Player p = e.getPlayer();
        if (item == null || item.getType() != Material.GOAT_HORN || p.hasCooldown(Material.GOAT_HORN)) return;
        // Nether Army Horn có PDC riêng; không được kích hoạt horn mặc giáp/tàng hình.
        if (item.hasItemMeta()) {
            String smpItem = item.getItemMeta().getPersistentDataContainer().get(
                new NamespacedKey(plugin, "smp_item"), PersistentDataType.STRING);
            if (smpItem != null && (smpItem.startsWith("nether_horn") || "formation_horn".equals(smpItem))) return;
        }
        if (useGoatHornForFormation()) {
            gatherTeam(p);
            return;
        }
        Team team = teamOf(p);
        boolean armored = !Boolean.TRUE.equals(hornState.get(team));
        hornState.put(team, armored);
        int count = 0;
        for (Bot bot : bots.values()) {
            if (bot.team != team) continue;
            applyHorn(bot, armored);
            count++;
        }
        p.sendActionBar(text("Đội " + team + ": " + count + " bot "
                + (armored ? "mặc giáp" : "tàng hình"), team.text));
    }

    // ---------- Sự kiện ----------

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity attacker = e.getDamager();
        if (attacker instanceof Projectile pr && pr.getShooter() instanceof Entity s) attacker = s;
        if (attacker.equals(e.getEntity())) return;
        Team a = teamOf(attacker), b = teamOf(e.getEntity());
        // Combat AI: record the hostile that just damaged this bot and trigger a bounded counter window.
        Bot defendingBot = bots.get(e.getEntity().getUniqueId());
        if (defendingBot != null && attacker instanceof LivingEntity hostile && !hostile.isDead()
                && !hostile.getUniqueId().equals(defendingBot.owner)
                && (a == null || a != defendingBot.team)
                && hostile.getWorld().equals(defendingBot.mob.getWorld())) {
            defendingBot.counterTarget = hostile.getUniqueId();
            defendingBot.counterWindow = switch (defendingBot.techLevel) {
                case EASY -> 10;
                case NORMAL -> 16;
                case HARD -> 22;
                case PERFECT -> 28;
            };
            defendingBot.revenge = hostile.getUniqueId();
            defendingBot.seen = defendingBot.level.reaction;
            defendingBot.strafe = -defendingBot.strafe;
            defendingBot.comboTarget = null;
            defendingBot.comboHits = 0;
            defendingBot.comboWindow = 0;
        }
        boolean commandedBossTarget = bots.containsKey(attacker.getUniqueId())
                && bossTarget != null && bossTarget.equals(e.getEntity().getUniqueId());
        if (a != null && a == b && !friendlyFire && !commandedBossTarget) { e.setCancelled(true); return; }
        if (protectBoss && bossPlayer != null && bossPlayer.equals(e.getEntity().getUniqueId())
                && attacker instanceof LivingEntity && !attacker.getUniqueId().equals(bossPlayer)) {
            for (Bot guardBot : bots.values()) {
                if (guardBot.mob.getWorld().equals(e.getEntity().getWorld())
                        && guardBot.mob.getLocation().distanceSquared(e.getEntity().getLocation()) <= 48 * 48) {
                    guardBot.revenge = attacker.getUniqueId();
                    guardBot.seen = guardBot.level.reaction;
                }
            }
        }
        Bot attackingBot = bots.get(attacker.getUniqueId());
        if (attackingBot != null && e.getEntity() instanceof LivingEntity hit
                && hasTechnique(attackingBot, Technique.STUN_SLAM) && attackingBot.maceEnabled
                && attackingBot.mob.getFallDistance() > 2.0f) {
            int duration = switch (attackingBot.techLevel) { case EASY -> 8; case NORMAL -> 14; case HARD -> 22; case PERFECT -> 30; };
            hit.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, duration, 1, false, true, true));
        }
        // Team intelligence: when any teammate is attacked, nearby bots peel off
        // their current fight and assist against the attacker (unless it is an ally).
        if (attacker instanceof LivingEntity hostile && b != null && (a == null || a != b)
                && !hostile.isDead()) {
            teamFocusTargets.put(b, hostile.getUniqueId());
            for (Bot ally : bots.values()) {
                if (ally.team != b || ally.mob.isDead()
                        || !ally.mob.getWorld().equals(e.getEntity().getWorld())
                        || ally.mob.getLocation().distanceSquared(e.getEntity().getLocation()) > 32 * 32
                        || hostile.getUniqueId().equals(ally.owner)) continue;
                ally.revenge = hostile.getUniqueId();
                ally.seen = ally.level.reaction;
                ally.lookTarget = null;
            }
        }

        Bot victim = bots.get(e.getEntity().getUniqueId());
        if (victim == null) return;
        victim.revenge = attacker.getUniqueId();
        if (hasTechnique(victim, Technique.JUMP_RESET)) victim.jumpResetTicks = 8;

        // Reactive shield: sau khi nhận đòn cận chiến, bot giơ khiên để chặn
        // hit tiếp theo thay vì chỉ phản ứng với mũi tên như trước.
        if (plugin.getConfig().getBoolean("bot.shieldAI", true)
                && attacker instanceof LivingEntity threat
                && !(e.getDamager() instanceof Projectile)
                && victim.guard <= 0 && !victim.mob.isDead()
                && victim.mob.getLocation().distanceSquared(threat.getLocation()) <= 5.5 * 5.5
                && victim.mob.getInventory().contains(Material.SHIELD)) {
            victim.guard = 14;
            victim.threat = threat.getUniqueId();
            victim.eating = 0;
            victim.draw = 0;
            victim.mob.clearActiveItem();
            hold(victim.mob, victim.sword);
            victim.mob.getEquipment().setItemInOffHand(new ItemStack(Material.SHIELD));
            face(victim, threat);
            victim.mob.startUsingItem(EquipmentSlot.OFF_HAND);
        }
        // khiên của người chơi giả chặn tên theo luật vanilla
        if (e.getDamager() instanceof AbstractArrow && attacker instanceof LivingEntity shooter && a != null) {
            raiseShields(victim.team, shooter);
        }
    }

    // đòn của người chơi khác đẩy lùi bot (không có máy khách nên plugin tự áp dụng)
    @EventHandler(ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent e) {
        Bot bot = bots.get(e.getPlayer().getUniqueId());
        if (bot != null) bot.push = e.getVelocity().clone();
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Bot bot = bots.get(e.getPlayer().getUniqueId());
        if (bot == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.setKeepInventory(false);
        getServer().getScheduler().runTaskLater(plugin, () -> {
            if (setting("botLeaveOnDeath")) delete(bot);
            else { bot.mob.spigot().respawn(); delete(bot); }
        }, 20L);
    }

    @EventHandler
    public void onBotJoin(PlayerJoinEvent e) {
        if (bots.containsKey(e.getPlayer().getUniqueId()) || e.getPlayer().getName().matches("Bot\\d+_[RBGY]")) e.joinMessage(null);
    }

    @EventHandler
    public void onBotQuit(PlayerQuitEvent e) {
        if (bots.containsKey(e.getPlayer().getUniqueId()) || e.getPlayer().getName().matches("Bot\\d+_[RBGY]")) {
            e.quitMessage(null);
        }
    }

    // ---------- Lệnh và menu ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("kz")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("team"))
                return handleTeamCommand(sender, Arrays.copyOfRange(args, 1, args.length));
            return botCommand(sender, args);
        }
        if (command.getName().equalsIgnoreCase("team")) {
            if (!(sender instanceof Player p) || args.length != 1) return false;
            Team t = getTeam(args[0]);
            if (t == null) { p.sendMessage("§cKhông tìm thấy đội. Dùng /kz team list."); return true; }
            teams.put(p.getUniqueId(), t); saveTeamData();
            p.sendMessage(text("Bạn đã vào đội " + t.name, t.text)); return true;
        }
        return true;
    }

    private boolean botCommand(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage("§6/kz spawn | mass_spawn <count> [randomgear] | kill [name|all] | list");
            sender.sendMessage("§e/kz view inventory|enderchest <name> | movement freeze|unfreeze");
            sender.sendMessage("§e/kz follow <bot> <player|stop> | goto <bot> <x> <y> <z> | look <bot> <player|stop>");
            sender.sendMessage("§e/kz settings list | settings <key> <value> | clear");
            sender.sendMessage("§e/kz createkit|updatekit <name> | deletekit list|<kit> | renamekit <kit> <newName>");
            sender.sendMessage("§e/kz kiticon | givekit list|<kit> [player|bot] | givekitall [kit]");
            sender.sendMessage("§e/kz givekitid <target> <kitId>|<kitId> | givekitallid <kitId> | getkitid [kit] | randomgear <targets>");
            sender.sendMessage("§e/kz boss set <player>|clear|target <player>|stop|protect on|off");
            sender.sendMessage("§e/kz namepool list|add <name>|remove <name>|clear");
            sender.sendMessage("§e/kz modes: bật/tắt mace|spear|cart|ely trong settings chung");
            sender.sendMessage("§e/kz pvptech list");

            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "boss" -> {
                if (args.length < 2) return false;
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "set" -> {
                        if (args.length != 3) return false;
                        Player selected = getServer().getPlayerExact(args[2]);
                        if (selected == null) { sender.sendMessage("Không tìm thấy Boss đang online: " + args[2]); return true; }
                        bossPlayer = selected.getUniqueId();
                        bossTarget = null;
                        bots.values().forEach(bot -> { bot.followTarget = null; bot.moveTarget = null; });
                        sender.sendMessage("§6" + selected.getName() + " đã được chọn làm Boss. Bot sẽ nghe lệnh và bảo vệ người này.");
                    }
                    case "clear" -> {
                        bossPlayer = null; bossTarget = null;
                        sender.sendMessage("Đã bỏ Boss. Bot trở về AI tự động.");
                    }
                    case "target" -> {
                        if (args.length != 3) return false;
                        if (bossPlayer == null) { sender.sendMessage("Hãy đặt Boss trước: /kz boss set <player>"); return true; }
                        Player target = getServer().getPlayerExact(args[2]);
                        if (target == null) { sender.sendMessage("Không tìm thấy mục tiêu đang online: " + args[2]); return true; }
                        if (target.getUniqueId().equals(bossPlayer)) { sender.sendMessage("Boss không thể tự chọn chính mình làm mục tiêu."); return true; }
                        bossTarget = target.getUniqueId();
                        bots.values().forEach(bot -> { bot.followTarget = null; bot.moveTarget = null; bot.seen = 0; });
                        sender.sendMessage("§cBoss chỉ định " + target.getName() + " làm mục tiêu. Bot sẽ tập trung tấn công.");
                    }
                    case "stop" -> {
                        bossTarget = null;
                        sender.sendMessage("Đã hủy mục tiêu. Bot tiếp tục bảo vệ Boss và tự chiến đấu.");
                    }
                    case "protect" -> {
                        if (args.length != 3 || (!args[2].equalsIgnoreCase("on") && !args[2].equalsIgnoreCase("off"))) return false;
                        protectBoss = args[2].equalsIgnoreCase("on");
                        sender.sendMessage("Bảo vệ Boss: " + (protectBoss ? "§aBẬT" : "§cTẮT"));
                    }
                    default -> { return false; }
                }
            }
            case "mode" -> {
                if (args.length == 3) {
                    CombatMode mode; Level level;
                    try { mode = CombatMode.valueOf(args[1].toUpperCase(Locale.ROOT)); level = Level.valueOf(args[2].toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ex) { sender.sendMessage("Mode: SWORD, MACE, SPEAR, ELY, PEARL, CART; level: EASY, NORMAL, HARD, PERFECT."); return true; }
                    plugin.getConfig().set("bot.mode", mode.name());
                    plugin.saveConfig();
                    setGlobalTechLevel(level);
                    if (sender instanceof Player player) {
                        Settings current = settings.computeIfAbsent(player.getUniqueId(), k -> new Settings(plugin));
                        current.mode = mode;
                    }
                    sender.sendMessage("Mode mặc định: " + mode + " / PvPTech " + level + ". Cấp độ áp dụng cho tất cả kỹ thuật PvP và tất cả bot.");
                } else if (args.length == 4) {
                    Bot bot = findBot(args[1]);
                    if (bot == null) { sender.sendMessage("Không tìm thấy bot: " + args[1]); return true; }
                    try { bot.mode = CombatMode.valueOf(args[2].toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ex) { sender.sendMessage("Mode không hợp lệ."); return true; }
                    Level level;
                    try { level = Level.valueOf(args[3].toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ex) { sender.sendMessage("Level phải là EASY, NORMAL, HARD hoặc PERFECT."); return true; }
                    setGlobalTechLevel(level);
                    bot.techniques.clear(); configureDefaultTechniques(bot); equipModeItems(bot);
                    sender.sendMessage("Đã đổi " + bot.mob.getName() + " sang " + bot.mode + ". PvPTech toàn server: " + globalTechLevel() + ".");
                } else return false;
            }
            case "pvptech" -> {
                if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
                    sender.sendMessage("§6PvPTech: STUN_SLAM, SPEAR_REACH, MACE_SWAP, JUMP_RESET, ELY_MACE, ELY_SPEAR, CART_CROSSBOW, CART_BOW, SPEAR_SWAP"); return true;
                }
                if (args.length < 4 || args.length > 5) return false;
                Bot bot = findBot(args[1]);
                if (bot == null) { sender.sendMessage("Không tìm thấy bot: " + args[1]); return true; }
                Technique technique;
                try { technique = Technique.valueOf(args[2].toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException ex) { sender.sendMessage("Kỹ thuật không hợp lệ. Dùng /kz pvptech list."); return true; }
                if (!args[3].equalsIgnoreCase("on") && !args[3].equalsIgnoreCase("off")) return false;
                if (args[3].equalsIgnoreCase("on")) bot.techniques.add(technique); else bot.techniques.remove(technique);
                if (args.length == 5) {
                    Level level;
                    try { level = Level.valueOf(args[4].toUpperCase(Locale.ROOT)); }
                    catch (IllegalArgumentException ex) { sender.sendMessage("Level phải là EASY, NORMAL, HARD hoặc PERFECT."); return true; }
                    setGlobalTechLevel(level);
                }
                sender.sendMessage("PvPTech " + technique + " " + (bot.techniques.contains(technique) ? "BẬT" : "TẮT") + " cho " + bot.mob.getName() + " (cấp độ chung: " + globalTechLevel() + ").");
            }
            case "spawn" -> {
                Location at = sender instanceof Player p ? p.getLocation() : getServer().getWorlds().get(0).getSpawnLocation();
                summonAt(at, sender instanceof Player p ? p : null, new Settings(plugin));
                sender.sendMessage("Đã triệu hồi bot. Tổng: " + activeBotCount() + "/" + MAX_BOTS);
            }
            case "mass_spawn" -> {
                if (args.length < 2) return false;
                Location at = sender instanceof Player p ? p.getLocation() : getServer().getWorlds().get(0).getSpawnLocation();
                Player owner = sender instanceof Player p ? p : null;
                int count;
                try { count = Math.max(1, Math.min(MAX_BOTS, Integer.parseInt(args[1]))); }
                catch (NumberFormatException ex) { return false; }
                if (args.length > 2 && args[2].equalsIgnoreCase("randomgear")) {
                    Gear[] gears = Gear.values();
                    for (int i = 0; i < count && activeBotCount() < MAX_BOTS; i++) {
                        Settings one = new Settings(plugin); one.count = 1;
                        one.gear = gears[random.nextInt(gears.length)];
                        summonAt(at, owner, one);
                    }
                } else { Settings one = new Settings(plugin); one.count = count; summonAt(at, owner, one); }
                sender.sendMessage("Đã gọi bot. Tổng: " + activeBotCount() + "/" + MAX_BOTS);
            }
            case "kill", "clear" -> {
                if (args[0].equalsIgnoreCase("clear") || args.length == 1 || args[1].equalsIgnoreCase("all")) {
                    int amount = activeBotCount();
                    new ArrayList<>(bots.values()).forEach(this::delete);
                    clearNetherArmy(null);
                    sender.sendMessage("Đã xóa " + amount + " bot/quân triệu hồi.");
                } else {
                    Bot target = findBot(args[1]);
                    if (target == null) sender.sendMessage("Không tìm thấy bot: " + args[1]);
                    else { delete(target); sender.sendMessage("Đã xóa bot " + args[1]); }
                }
            }
            case "list" -> {
                sender.sendMessage("§6Bot đang hoạt động: " + activeBotCount() + "/" + MAX_BOTS + " (bao gồm quân Nether)");
                bots.values().forEach(bot -> {
                    Location l = bot.mob.getLocation();
                    sender.sendMessage(String.format(Locale.ROOT, "§e%s §7HP=%.1f §f%s %.1f %.1f %.1f",
                        bot.mob.getName(), bot.mob.getHealth(), l.getWorld().getName(), l.getX(), l.getY(), l.getZ()));
                });
            }
            case "view" -> {
                if (args.length != 3 || !(sender instanceof Player viewer)) return false;
                Bot target = findBot(args[2]);
                if (target == null) { sender.sendMessage("Không tìm thấy bot: " + args[2]); return true; }
                if (args[1].equalsIgnoreCase("inventory")) viewer.openInventory(target.mob.getInventory());
                else if (args[1].equalsIgnoreCase("enderchest")) viewer.openInventory(target.mob.getEnderChest());
                else return false;
            }
            case "follow" -> {
                if (args.length != 3) return false;
                Bot bot = findBot(args[1]);
                if (bot == null) { sender.sendMessage("Không tìm thấy bot: " + args[1]); return true; }
                if (args[2].equalsIgnoreCase("stop")) bot.followTarget = null;
                else {
                    Player target = getServer().getPlayerExact(args[2]);
                    if (target == null) { sender.sendMessage("Không tìm thấy người chơi đang online: " + args[2]); return true; }
                    bot.followTarget = target.getUniqueId();
                    bot.moveTarget = null;
                }
                sender.sendMessage("Đã cập nhật chế độ theo dõi cho " + bot.mob.getName());
            }
            case "look" -> {
                if (args.length != 3) return false;
                Bot bot = findBot(args[1]);
                if (bot == null) { sender.sendMessage("Không tìm thấy bot: " + args[1]); return true; }
                if (args[2].equalsIgnoreCase("stop")) bot.lookTarget = null;
                else {
                    Player target = getServer().getPlayerExact(args[2]);
                    if (target == null) { sender.sendMessage("Không tìm thấy người chơi đang online: " + args[2]); return true; }
                    bot.lookTarget = target.getUniqueId();
                }
                sender.sendMessage("Đã cập nhật hướng nhìn cho " + bot.mob.getName());
            }
            case "goto" -> {
                if (args.length != 5 || !(sender instanceof Player player)) return false;
                Bot bot = findBot(args[1]);
                if (bot == null) { sender.sendMessage("Không tìm thấy bot: " + args[1]); return true; }
                try {
                    double x = Double.parseDouble(args[2]);
                    double y = Double.parseDouble(args[3]);
                    double z = Double.parseDouble(args[4]);
                    bot.moveTarget = new Location(bot.mob.getWorld(), x, y, z);
                    bot.followTarget = null;
                    sender.sendMessage("Đã đặt điểm đến cho " + bot.mob.getName() + ".");
                } catch (NumberFormatException ex) { return false; }
            }
            case "namepool" -> {
                if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
                    List<String> names = namePool.names();
                    sender.sendMessage("§6NamePool: " + names.size() + "/" + NamePoolManager.MAX_NAMES);
                    if (!names.isEmpty()) {
                        int page = 1;
                        int start = 0;
                        if (args.length >= 3) {
                            try { page = Math.max(1, Integer.parseInt(args[2])); }
                            catch (NumberFormatException ex) { return false; }
                            start = (page - 1) * 50;
                        }
                        if (start >= names.size()) { sender.sendMessage("Trang không tồn tại."); return true; }
                        int end = Math.min(start + 50, names.size());
                        sender.sendMessage("§eTrang " + page + ": §f" + String.join(", ", names.subList(start, end)));
                    }
                } else if (args[1].equalsIgnoreCase("add")) {
                    if (args.length != 3) return false;
                    if (namePool.size() >= NamePoolManager.MAX_NAMES) sender.sendMessage("NamePool đã đạt giới hạn 500 tên.");
                    else sender.sendMessage(namePool.add(args[2]) ? "Đã thêm tên vào NamePool." : "Tên không hợp lệ/trùng lặp hoặc không thể lưu. Chỉ chấp nhận 1-16 ký tự A-Z, a-z, 0-9 và _.");
                } else if (args[1].equalsIgnoreCase("remove")) {
                    if (args.length != 3) return false;
                    sender.sendMessage(namePool.remove(args[2]) ? "Đã xóa tên khỏi NamePool." : "Không tìm thấy tên hoặc không thể lưu.");
                } else if (args[1].equalsIgnoreCase("clear")) {
                    sender.sendMessage(namePool.clear() ? "Đã xóa toàn bộ NamePool." : "Không thể lưu NamePool.");
                } else return false;
            }
            case "importkits" -> {
                List<String> imported = kits.names();
                sender.sendMessage("§6Thư mục nhập kit độc lập: plugins/KzdtnBOTpl/Kz_kits/");
                sender.sendMessage("§7Chép file kit .js (dữ liệu module.exports) trực tiếp vào thư mục trên.");
                sender.sendMessage("§aKit đang nhận diện: §f" + String.join(", ", imported));
                sender.sendMessage("§7Dùng /kz getkitid để xem ID và /kz givekitid <ID> để áp dụng.");
            }
            case "createkit" -> {
                if (args.length != 2 || !(sender instanceof Player player)) return false;
                try {
                    if (!kits.createFromPlayer(args[1], player)) sender.sendMessage("Kit đã tồn tại: " + args[1]);
                    else { lastEditedKit.put(player.getUniqueId(), args[1]); sender.sendMessage("Đã tạo kit " + args[1] + " và lưu vào plugins/KzdtnBOTpl/Kz_kits/"); }
                } catch (IllegalArgumentException | java.io.IOException ex) { sender.sendMessage("Không thể tạo kit: " + ex.getMessage()); }
            }
            case "updatekit" -> {
                if (args.length != 2 || !(sender instanceof Player player)) return false;
                try {
                    if (!kits.updateFromPlayer(args[1], player)) sender.sendMessage("Không tìm thấy kit: " + args[1]);
                    else { lastEditedKit.put(player.getUniqueId(), args[1]); sender.sendMessage("Đã cập nhật kit " + args[1]); }
                } catch (IllegalArgumentException | java.io.IOException ex) { sender.sendMessage("Không thể cập nhật kit: " + ex.getMessage()); }
            }
            case "deletekit" -> {
                if (args.length != 2 || args[1].equalsIgnoreCase("list")) {
                    sender.sendMessage("§6Kits: " + String.join(", ", kits.names()));
                } else sender.sendMessage(kits.delete(args[1]) ? "Đã xóa kit " + args[1] : "Không tìm thấy hoặc không thể xóa kit.");
            }
            case "renamekit" -> {
                if (args.length != 3) return false;
                sender.sendMessage(kits.rename(args[1], args[2]) ? "Đã đổi tên kit " + args[1] + " thành " + args[2] : "Không thể đổi tên: kit không tồn tại, tên mới đã dùng hoặc không hợp lệ.");
            }
            case "kiticon" -> {
                if (!(sender instanceof Player player)) return false;
                String kit = lastEditedKit.get(player.getUniqueId());
                if (kit == null) { sender.sendMessage("Hãy /kz createkit hoặc /kz updatekit trước."); return true; }
                try {
                    if (kits.setIcon(kit, player.getInventory().getItemInMainHand())) sender.sendMessage("Đã đặt biểu tượng cho kit " + kit);
                    else sender.sendMessage("Không tìm thấy kit " + kit);
                } catch (java.io.IOException ex) { sender.sendMessage("Không thể lưu biểu tượng: " + ex.getMessage()); }
            }
            case "givekit" -> {
                if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
                    sender.sendMessage("§6Kits: " + String.join(", ", kits.names()));
                    return true;
                }
                if (args.length < 2 || args.length > 3) return false;
                String kit = args[1];
                if (args.length == 3) {
                    Player targetPlayer = getServer().getPlayerExact(args[2]);
                    if (targetPlayer != null) sender.sendMessage(kits.give(kit, targetPlayer.getInventory()) ? "Đã phát kit " + kit + " cho " + targetPlayer.getName() : "Không tìm thấy kit.");
                    else {
                        Bot targetBot = findBot(args[2]);
                        if (targetBot == null) sender.sendMessage("Không tìm thấy player/bot: " + args[2]);
                        else sender.sendMessage(kits.give(kit, targetBot.mob.getInventory()) ? "Đã phát kit " + kit + " cho bot " + args[2] : "Không tìm thấy kit.");
                    }
                } else if (sender instanceof Player player) {
                    sender.sendMessage(kits.give(kit, player.getInventory()) ? "Đã nhận kit " + kit : "Không tìm thấy kit.");
                } else return false;
            }
            case "givekitall" -> {
                if (args.length > 2) return false;
                List<String> available = kits.names();
                if (available.isEmpty()) { sender.sendMessage("Chưa có kit nào."); return true; }
                int given = 0;
                for (Bot bot : bots.values()) {
                    String kit = args.length == 2 ? args[1] : available.get(random.nextInt(available.size()));
                    if (kits.give(kit, bot.mob.getInventory())) given++;
                }
                sender.sendMessage("Đã phát kit cho " + given + " bot.");
            }
            case "givekitid" -> {
                if (args.length == 2) {
                    if (!(sender instanceof Player player)) return false;
                    String kit = kits.nameById(args[1]);
                    sender.sendMessage(kit != null && kits.give(kit, player.getInventory()) ? "Đã nhận kit " + kit : "Kit ID không hợp lệ.");
                } else if (args.length == 3) {
                    String kit = kits.nameById(args[2]);
                    if (kit == null) { sender.sendMessage("Kit ID không hợp lệ."); return true; }
                    Player targetPlayer = getServer().getPlayerExact(args[1]);
                    if (targetPlayer != null) sender.sendMessage(kits.give(kit, targetPlayer.getInventory()) ? "Đã phát kit cho " + targetPlayer.getName() : "Không thể phát kit.");
                    else {
                        Bot targetBot = findBot(args[1]);
                        sender.sendMessage(targetBot != null && kits.give(kit, targetBot.mob.getInventory()) ? "Đã phát kit cho bot." : "Không tìm thấy player/bot.");
                    }
                } else return false;
            }
            case "givekitallid" -> {
                if (args.length != 2) return false;
                String kit = kits.nameById(args[1]);
                if (kit == null) { sender.sendMessage("Kit ID không hợp lệ."); return true; }
                int given = 0;
                for (Bot bot : bots.values()) if (kits.give(kit, bot.mob.getInventory())) given++;
                sender.sendMessage("Đã phát kit " + kit + " cho " + given + " bot.");
            }
            case "getkitid" -> {
                if (args.length > 2) return false;
                if (args.length == 1) {
                    sender.sendMessage("§6Danh sách kit:");
                    for (String name : kits.names()) sender.sendMessage("§e" + name + " §7ID: §f" + kits.id(name));
                } else {
                    String id = kits.id(args[1]);
                    sender.sendMessage(id == null ? "Không tìm thấy kit." : "Kit " + args[1] + " ID: " + id);
                }
            }
            case "randomgear" -> {
                if (args.length != 2) return false;
                List<String> available = kits.names();
                if (available.isEmpty()) { sender.sendMessage("Chưa có kit nào để random."); return true; }
                int given = 0;
                if (args[1].equalsIgnoreCase("all")) {
                    for (Bot bot : bots.values()) if (kits.give(available.get(random.nextInt(available.size())), bot.mob.getInventory())) given++;
                } else {
                    for (String targetName : args[1].split(",")) {
                        Bot bot = findBot(targetName);
                        if (bot != null && kits.give(available.get(random.nextInt(available.size())), bot.mob.getInventory())) given++;
                    }
                }
                sender.sendMessage("Đã random kit cho " + given + " bot.");
            }
            case "movement" -> {
                if (args.length != 2) return false;
                if (args[1].equalsIgnoreCase("freeze")) movementFrozen = true;
                else if (args[1].equalsIgnoreCase("unfreeze")) movementFrozen = false;
                else return false;
                sender.sendMessage(movementFrozen ? "Đã đóng băng bot." : "Đã mở khóa chuyển động bot.");
            }
            case "settings" -> {
                List<String> keys = List.of("count","team","level","gear","follow","bow","autoTarget","targetPlayers","targetBots","targetMobs","retreat","attackRange");
                if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
                    sender.sendMessage("§6Bot settings:");
                    keys.forEach(k -> sender.sendMessage("§e" + k + "§7 = §f" + plugin.getConfig().get("bot." + k)));
                    return true;
                }
                if (args.length != 3 || !keys.contains(args[1])) return false;
                String key = args[1]; Object value = args[2];
                if (List.of("follow","bow","autoTarget","targetPlayers","targetBots","targetMobs","retreat").contains(key)) {
                    if (!args[2].equalsIgnoreCase("true") && !args[2].equalsIgnoreCase("false")) return false;
                    value = Boolean.parseBoolean(args[2]);
                } else if (key.equals("count")) {
                    try { value = Integer.parseInt(args[2]); } catch (NumberFormatException ex) { return false; }
                } else if (List.of("attackRange","health").contains(key)) {
                    try { value = Double.parseDouble(args[2]); } catch (NumberFormatException ex) { return false; }
                }
                plugin.getConfig().set("bot." + key, value); plugin.saveConfig();
                sender.sendMessage("Đã đặt bot." + key + " = " + value);
            }
            default -> { return false; }
        }
        return true;
    }

    private Bot findBot(String name) {
        for (Bot bot : bots.values()) if (bot.mob.getName().equalsIgnoreCase(name)) return bot;
        return null;
    }

    private void toggleGlobalMode(String mode) {
        plugin.getConfig().set("bot.modes." + mode, !globalModeEnabled(mode));
        plugin.saveConfig();
        applyGlobalModes();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!command.getName().equalsIgnoreCase("kz")) return Collections.emptyList();
        List<String> options;
        if (args.length == 1) {
            options = List.of("help", "team", "spawn", "mass_spawn", "kill", "clear", "list", "view", "movement",
                    "follow", "goto", "look", "boss", "settings", "mode", "pvptech", "createkit", "updatekit",
                    "deletekit", "renamekit", "kiticon", "importkits", "givekit", "givekitall", "givekitid",
                    "givekitallid", "getkitid", "randomgear", "namepool");
        } else {
            String sub = args[0].toLowerCase(Locale.ROOT);
            options = switch (sub) {
                case "team" -> args.length == 2 ? new ArrayList<>(List.of("list", "create", "delete", "deleteall", "join", "leave")) {{ addAll(teamRegistry.keySet()); }}
                        : args.length == 3 && args[1].equalsIgnoreCase("delete") ? new ArrayList<>(teamRegistry.keySet())
                        : args.length == 3 && args[1].equalsIgnoreCase("join") ? new ArrayList<>(teamRegistry.keySet())
                        : Collections.emptyList();
                case "view" -> args.length == 2 ? List.of("inventory", "enderchest") : botNames();
                case "kill", "follow", "look", "goto", "givekitid", "randomgear" -> args.length == 2 ? botNames() : (sub.equals("follow") || sub.equals("look") ? onlineNamesAndStop() : Collections.emptyList());
                case "boss" -> args.length == 2 ? List.of("set", "clear", "target", "stop", "protect")
                        : args.length == 3 && args[1].equalsIgnoreCase("protect") ? List.of("on", "off")
                        : args.length == 3 && (args[1].equalsIgnoreCase("set") || args[1].equalsIgnoreCase("target"))
                        ? onlineNamesAndStop() : Collections.emptyList();
                case "movement" -> List.of("freeze", "unfreeze");
                case "mode" -> args.length == 2 ? Arrays.stream(CombatMode.values()).map(Enum::name).toList() : List.of("EASY", "NORMAL", "HARD", "PERFECT");
                case "pvptech" -> args.length == 2 ? List.of("list") : args.length == 3 ? Arrays.stream(Technique.values()).map(Enum::name).toList() : List.of("on", "off");
                case "settings" -> args.length == 2 ? List.of("list", "count", "team", "level", "gear", "follow", "bow", "autoTarget", "targetPlayers", "targetBots", "targetMobs", "retreat", "attackRange") : List.of("true", "false");
                case "namepool" -> args.length == 2 ? List.of("list", "add", "remove", "clear") : Collections.emptyList();
                case "deletekit", "givekit" -> kits.names();
                default -> Collections.emptyList();
            };
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }

    private List<String> botNames() {
        return bots.values().stream().map(b -> b.mob.getName()).toList();
    }

    private List<String> onlineNamesAndStop() {
        List<String> names = new ArrayList<>(getServer().getOnlinePlayers().stream().map(Player::getName).toList());
        names.add("stop");
        return names;
    }

    record Entry(String label, String info, Runnable click) {}

    List<Entry> entries(Player p) {
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings(plugin));
        return List.of(
            new Entry("Triệu hồi (" + activeBotCount() + "/" + MAX_BOTS + ")", "Giới hạn chung 200 bot, gồm cả quân Nether", () -> summon(p, s)),
            new Entry("Số bot: " + s.count, "1-10", () -> s.count = s.count % 10 + 1),
            new Entry("Độ khó: " + s.level, "Bấm để đổi", () -> s.level = next(s.level)),
            new Entry("PvPTech Level: " + globalTechLevel(), "Áp dụng cho tất cả kỹ thuật PvP và mọi bot", () -> setGlobalTechLevel(next(globalTechLevel()))),
            new Entry("Mode MACE: " + (globalModeEnabled("mace") ? "BẬT" : "TẮT"), "Cài đặt chung - áp dụng tất cả bot", () -> toggleGlobalMode("mace")),
            new Entry("Mode SPEAR: " + (globalModeEnabled("spear") ? "BẬT" : "TẮT"), "Cài đặt chung - áp dụng tất cả bot", () -> toggleGlobalMode("spear")),
            new Entry("Mode CART: " + (globalModeEnabled("cart") ? "BẬT" : "TẮT"), "Cài đặt chung - áp dụng tất cả bot", () -> toggleGlobalMode("cart")),
            new Entry("Mode ELY: " + (globalModeEnabled("ely") ? "BẬT" : "TẮT"), "Cài đặt chung - áp dụng tất cả bot", () -> toggleGlobalMode("ely")),
            new Entry("ELY MACE: " + (globalElyTechniqueEnabled("ely-mace") ? "BẬT" : "TẮT"), "Bật/tắt kỹ thuật Mace khi dùng Elytra", () -> toggleGlobalMode("ely-mace")),
            new Entry("ELY SPEAR: " + (globalElyTechniqueEnabled("ely-spear") ? "BẬT" : "TẮT"), "Bật/tắt kỹ thuật Spear khi dùng Elytra", () -> toggleGlobalMode("ely-spear")),
            new Entry("Trang bị: " + s.gear, "Bấm để đổi", () -> s.gear = next(s.gear)),
            new Entry("Dùng cung: " + (s.bow ? "BẬT" : "TẮT"), "Bắn khi địch ở xa", () -> s.bow = !s.bow),
            new Entry("Đi theo: " + (s.follow ? "BẬT" : "TẮT"), "Khi không có địch", () -> s.follow = !s.follow),
            new Entry("Lấy tù và", "Ra lệnh cho bot cùng đội", () -> p.getInventory().addItem(new ItemStack(Material.GOAT_HORN))),
            new Entry("Xóa bot của bạn", "Xóa hết bot bạn gọi", () -> new ArrayList<>(bots.values()).stream()
                .filter(x -> x.owner.equals(p.getUniqueId()))
                .forEach(this::delete)),
            new Entry("Xóa quân Nether của bạn", "Thu hồi đội quân do bạn triệu hồi", () -> clearNetherArmy(p.getUniqueId())));
    }

    List<Entry> teamEntries(Player p) {
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings(plugin));
        Team mine = teamOf(p);
        Player boss = bossPlayer == null ? null : getServer().getPlayer(bossPlayer);
        Player target = bossTarget == null ? null : getServer().getPlayer(bossTarget);
        return List.of(
            new Entry("Đội bot: " + s.botTeam, "Đổi đội mặc định cho bot bạn triệu hồi", () -> s.botTeam = nextTeam(s.botTeam)),
            new Entry("Đội của bạn: " + (mine == null ? "none" : mine.name), "Chuyển sang đội tiếp theo", () -> {
                teams.put(p.getUniqueId(), nextTeam(mine)); saveTeamData();
            }),
            new Entry("Đánh đồng đội: " + (friendlyFire ? "BẬT" : "TẮT"), "Cài đặt chung cho toàn server", () -> friendlyFire = !friendlyFire),
            new Entry("Boss: " + (boss == null ? "Chưa chọn" : boss.getName()), "Bấm để chọn người chơi online tiếp theo", () -> {
                List<Player> online = new ArrayList<>(getServer().getOnlinePlayers());
                if (online.isEmpty()) { bossPlayer = null; bossTarget = null; return; }
                int current = -1;
                for (int i = 0; i < online.size(); i++)
                    if (online.get(i).getUniqueId().equals(bossPlayer)) { current = i; break; }
                Player chosen = online.get((current + 1) % online.size());
                bossPlayer = chosen.getUniqueId();
                bossTarget = null;
                bots.values().forEach(bot -> { bot.followTarget = null; bot.moveTarget = null; });
            }),
            new Entry("Bảo vệ Boss: " + (protectBoss ? "BẬT" : "TẮT"), "Bot tự phản công người tấn công Boss", () -> protectBoss = !protectBoss),
            new Entry("Mục tiêu Boss: " + (target == null ? "Không có" : target.getName()), "Bấm để chọn mục tiêu online tiếp theo", () -> {
                if (bossPlayer == null) return;
                List<? extends Player> online = getServer().getOnlinePlayers().stream()
                    .filter(player -> !player.getUniqueId().equals(bossPlayer)).toList();
                if (online.isEmpty()) { bossTarget = null; return; }
                int current = -1;
                for (int i = 0; i < online.size(); i++)
                    if (online.get(i).getUniqueId().equals(bossTarget)) { current = i; break; }
                bossTarget = online.get((current + 1) % online.size()).getUniqueId();
                bots.values().forEach(bot -> { bot.followTarget = null; bot.moveTarget = null; bot.seen = 0; });
            }),
            new Entry("Dừng tấn công", "Hủy mục tiêu Boss, quay lại bảo vệ", () -> {
                bossTarget = null;
                bots.values().forEach(bot -> bot.seen = 0);
            }),
            new Entry("Bỏ Boss", "Bot trở về AI tự động", () -> {
                bossPlayer = null; bossTarget = null;
                bots.values().forEach(bot -> { bot.followTarget = null; bot.moveTarget = null; });
            })
        );
    }

    String teamName(Player p) { Team t = teamOf(p); return t == null ? "none" : t.name; }

    private <E extends Enum<E>> E next(E v) {
        E[] all = v.getDeclaringClass().getEnumConstants();
        return all[(v.ordinal() + 1) % all.length];
    }
}
