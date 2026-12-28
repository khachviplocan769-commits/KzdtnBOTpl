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
    private final SkinPool skins;
    private final MoveBook moves;
    private final Scenes scenes;
    private final Map<UUID, String> lastEditedKit = new HashMap<>();

    BotModule(JavaPlugin plugin) {
        this.plugin = plugin;
        this.kits = new KitManager(plugin);
        this.namePool = new NamePoolManager(plugin);
        this.skins = new SkinPool((ServerPanel) plugin);
        skins.load(namePool.names());
        this.moves = new MoveBook(plugin);
        this.scenes = new Scenes(plugin, this);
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

    static final class Bot {
        FakeBot fake; Player mob; UUID owner; Team team; Level level;
        int cooldown, apples, eating, shootDelay, guard, seen, draw, strafe = 1;
        int wanderTicks;
        UUID revenge;
        Vector push;
        UUID hitBy;
        String kit;
        ItemStack stowed; // giáp ngực cất tạm khi đang mặc Elytra
        boolean airborne;
        boolean passive; // chỉ dùng cho /kz selftest
        int boostCooldown, stagger;
        UUID threat;
        UUID followTarget;
        UUID lookTarget;
        Location moveTarget;
        Location formationTarget;
        Location post; // vị trí canh gác
        UUID duel; // đối thủ trong đấu trường
        UUID prey; // người bị Portal Army săn
        long nextMove; // lần dùng động tác đã ghi tiếp theo
        boolean replaying;
        boolean npc; // bot của một cảnh (quân cổng, khán giả...), không nhận lệnh
        boolean bow;
        Material sword;
        Gear gear;
        CombatMode mode = CombatMode.SWORD;
        Level techLevel = Level.NORMAL;
        final EnumSet<Technique> techniques = EnumSet.noneOf(Technique.class);
        int pearlCooldown, cartCooldown, macePhase, jumpResetTicks;
        int jumpCooldown;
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
    // Mục tiêu riêng của từng đội: cả một đội khác, hoặc một người chơi.
    private final Map<Team, Team> teamEnemies = new HashMap<>();
    private final Map<Team, UUID> teamPrey = new HashMap<>();
    private boolean protectBoss = true;
    // không có = bình thường, true = mặc giáp, false = cởi giáp và tàng hình
    private final Map<Team, Boolean> hornState = new HashMap<>();

    void enable() {
        getServer().getPluginManager().registerEvents(this, plugin);
        getServer().getPluginManager().registerEvents(moves, plugin);
        scenes.enable();
        new java.io.File(plugin.getDataFolder(), "builds").mkdirs();
        getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void disable() {
        skins.stop();
        scenes.reset();
        bots.values().forEach(b -> b.fake.remove());
        bots.clear();
        netherArmy.values().forEach(Entity::remove);
        netherArmy.clear();
        netherArmyOwners.clear();
        netherGhastMounts.values().forEach(Entity::remove);
        netherGhastMounts.clear();
    }

    int activeBotCount() {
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

    private static final List<String> FORMATION_SHAPES = List.of("CIRCLE", "SEMICIRCLE", "TRIANGLE", "RECTANGLE", "SQUARE", "DIAMOND",
            "WALL", "COLUMN", "ARROW", "STAR");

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
        if (VexMenu.available()) { VexMenu.gather(caller); return; }
        Team team = teamOf(caller);
        if (team == null) team = settings.computeIfAbsent(caller.getUniqueId(), ignored -> new Settings(plugin)).botTeam;
        gatherTeam(caller, team);
    }

    private void gatherTeam(Player caller, Team selectedTeam) {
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
            selectedTeam.text));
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
            case "COLUMN" -> z = -index * spacing;
            case "SEMICIRCLE" -> {
                double r = Math.max(radius, (count - 1) * spacing / Math.PI);
                double angle = count <= 1 ? Math.PI / 2 : Math.PI * index / (count - 1);
                x = Math.cos(angle) * r;
                z = Math.sin(angle) * r;
            }
            case "SQUARE", "DIAMOND" -> {
                double side = Math.max(radius * 1.4, count * spacing / 4.0);
                double along = 4.0 * index / Math.max(1, count);
                int edge = (int) along;
                double t = (along - edge - 0.5) * side, half = side / 2;
                double px = switch (edge) { case 0 -> t; case 1 -> half; case 2 -> -t; default -> -half; };
                double pz = switch (edge) { case 0 -> -half; case 1 -> t; case 2 -> half; default -> -t; };
                if (shape.equals("DIAMOND")) {
                    x = (px - pz) / Math.sqrt(2);
                    z = (px + pz) / Math.sqrt(2);
                } else { x = px; z = pz; }
            }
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
                double r = Math.max(radius, count * spacing / (Math.PI * 2));
                x = Math.cos(angle) * r;
                z = Math.sin(angle) * r;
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
        if (VexMenu.available()) {
            VexMenu.portalArmy(owner, aimedBlock != null ? aimedBlock.clone().add(0, 1, 0) : owner.getLocation(),
                requestedArmy > 0 ? "null" : "nether", requestedArmy > 0 ? requestedArmy : selectedHorn * 10);
            return;
        }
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
            bot.level = Level.HARD;
            bot.techLevel = Level.HARD;
            bot.gear = roles[i].equals("PIGLIN") ? Gear.IRON : Gear.NETHERITE;
            bot.sword = bot.gear.sword;
            bot.bow = roles[i].equals("GHAST") || roles[i].equals("BLAZE");
            bot.apples = 2;
            bot.thinkOffset = Math.floorMod(UUID.randomUUID().hashCode(), thinkInterval());
            String botName = randomBotName("Nether");
            bot.fake = FakeBot.spawn(botName, spawnAt, owner, skins.pick());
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
                if (giveBotKit(bot, selectedKit)) {
                    Material kitSword = findKitSword(bot.mob);
                    if (kitSword != null) bot.sword = kitSword;
                    bot.bow = bot.mob.getInventory().contains(Material.BOW);
                } else {
                    plugin.getLogger().warning("Không thể áp dụng kit Nether '" + selectedKit + "' cho " + botName);
                }
            }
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

    Team teamOf(Entity e) {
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
    private static final Map<String, Integer> COLOR_NAMES = Map.of("aqua", 0, "gold", 1, "purple", 2, "green", 3,
        "yellow", 4, "red", 5, "blue", 6, "cyan", 7, "white", 8);

    private Team createTeamObject(String name) {
        NamedTextColor[] colors = {NamedTextColor.AQUA, NamedTextColor.GOLD, NamedTextColor.LIGHT_PURPLE,
            NamedTextColor.GREEN, NamedTextColor.YELLOW, NamedTextColor.RED, NamedTextColor.BLUE,
            NamedTextColor.DARK_AQUA, NamedTextColor.WHITE};
        Color[] dyes = {Color.AQUA, Color.ORANGE, Color.FUCHSIA, Color.LIME, Color.YELLOW,
            Color.RED, Color.BLUE, Color.TEAL, Color.WHITE};
        Material[] wools = {Material.LIGHT_BLUE_WOOL, Material.ORANGE_WOOL, Material.PURPLE_WOOL,
            Material.LIME_WOOL, Material.YELLOW_WOOL, Material.RED_WOOL, Material.BLUE_WOOL,
            Material.CYAN_WOOL, Material.WHITE_WOOL};
        String chosen = plugin.getConfig().getString("teams.colors." + name, "");
        int i = COLOR_NAMES.getOrDefault(chosen, Math.floorMod(name.hashCode(), colors.length));
        return new Team(name, colors[i], dyes[i], wools[i]);
    }
    Team getTeam(String raw) {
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
    void setTeam(Bot bot, Team team) {
        bot.team = team;
        bot.formationTarget = null;
        bot.seen = 0;
        bot.revenge = null;
        bot.mob.playerListName(text(bot.mob.getName(), team.text));
        ItemStack chest = bot.mob.getEquipment().getChestplate();
        if (chest != null && chest.getType() == Material.LEATHER_CHESTPLATE) {
            LeatherArmorMeta dye = (LeatherArmorMeta) chest.getItemMeta();
            dye.setColor(team.dye);
            chest.setItemMeta(dye);
            bot.mob.getEquipment().setChestplate(chest);
        }
    }

    /** Chia đều bot của người gọi (không có thì tất cả bot) vào các phe đầu danh sách. */
    private String splitTeams(CommandSender sender, int sides) {
        List<Bot> pool = new ArrayList<>(bots.values());
        if (sender instanceof Player p && pool.stream().anyMatch(bot -> p.getUniqueId().equals(bot.owner)))
            pool.removeIf(bot -> !p.getUniqueId().equals(bot.owner));
        if (pool.isEmpty()) return "Chưa có bot nào để chia phe.";
        List<Team> all = new ArrayList<>(teamRegistry.values());
        int count = Math.max(2, Math.min(sides, all.size()));
        Collections.shuffle(pool, random);
        for (int i = 0; i < pool.size(); i++) setTeam(pool.get(i), all.get(i % count));
        return "Đã chia " + pool.size() + " bot thành " + count + " phe: "
            + String.join(", ", all.subList(0, count).stream().map(t -> t.name).toList());
    }

    private void setTeamTarget(Team team, Team enemy, UUID prey) {
        if (enemy == null) teamEnemies.remove(team); else teamEnemies.put(team, enemy);
        if (prey == null) teamPrey.remove(team); else teamPrey.put(team, prey);
        for (Bot bot : bots.values()) if (bot.team == team) {
            bot.formationTarget = null;
            bot.followTarget = null;
            bot.moveTarget = null;
            bot.seen = 0;
        }
    }

    private String teamTargetName(Team team) {
        Team enemy = teamEnemies.get(team);
        if (enemy != null && teamRegistry.containsValue(enemy)) return "đội " + enemy.name;
        Player prey = teamPrey.containsKey(team) ? getServer().getPlayer(teamPrey.get(team)) : null;
        return prey == null ? "Không có" : prey.getName();
    }

    // Vòng: không có -> từng đội khác -> từng người chơi ngoài đội -> không có.
    private void cycleTeamTarget(Team team) {
        List<Object> choices = new ArrayList<>();
        choices.add(null);
        teamRegistry.values().stream().filter(t -> t != team).forEach(choices::add);
        getServer().getOnlinePlayers().stream()
            .filter(p -> !FakeBot.is(p) && teams.get(p.getUniqueId()) != team)
            .forEach(p -> choices.add(p.getUniqueId()));
        Object current = teamEnemies.containsKey(team) ? teamEnemies.get(team) : teamPrey.get(team);
        Object next = choices.get((choices.indexOf(current) + 1) % choices.size());
        setTeamTarget(team, next instanceof Team t ? t : null, next instanceof UUID id ? id : null);
    }

    private LivingEntity findTeamTarget(Bot bot) {
        Team enemy = teamEnemies.get(bot.team);
        UUID prey = teamPrey.get(bot.team);
        if (enemy == null && prey == null) return null;
        List<LivingEntity> candidates = new ArrayList<>();
        if (prey != null) {
            Player player = getServer().getPlayer(prey);
            if (player != null && teamOf(player) != bot.team) candidates.add(player);
        } else if (enemy != bot.team) {
            for (Bot other : bots.values()) if (other.team == enemy) candidates.add(other.mob);
            for (Player player : getServer().getOnlinePlayers())
                if (!FakeBot.is(player) && teams.get(player.getUniqueId()) == enemy) candidates.add(player);
        }
        LivingEntity best = null;
        double bestDist = 64 * 64;
        for (LivingEntity e : candidates) {
            if (e.isDead() || !e.getWorld().equals(bot.mob.getWorld())) continue;
            if (e instanceof Player p && setting("ignoreCreative") && (p.getGameMode() == GameMode.CREATIVE
                    || p.getGameMode() == GameMode.SPECTATOR)) continue;
            double d = e.getLocation().distanceSquared(bot.mob.getLocation());
            if (d < bestDist) { bestDist = d; best = e; }
        }
        return best;
    }

    private boolean handleTeamCommand(CommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            sender.sendMessage("§6Teams: §e" + String.join(", ", teamRegistry.keySet())); return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        Player self = sender instanceof Player p ? p : null;
        if (action.equals("create")) {
            if (args.length < 2 || args.length > 3) return false;
            String key = normalizeTeamName(args[1]);
            if (key.isEmpty()) { sender.sendMessage("§cTên đội không hợp lệ (1-24 ký tự: a-z, 0-9, _ -)."); return true; }
            if (teamRegistry.containsKey(key)) { sender.sendMessage("§cĐội đã tồn tại."); return true; }
            if (args.length == 3) {
                String color = args[2].toLowerCase(Locale.ROOT);
                if (!COLOR_NAMES.containsKey(color)) {
                    sender.sendMessage("§cMàu: " + String.join(", ", new TreeSet<>(COLOR_NAMES.keySet()))); return true;
                }
                plugin.getConfig().set("teams.colors." + key, color);
            }
            Team created = createTeamObject(key);
            teamRegistry.put(key, created);
            if (self != null) pick(self, created);
            saveTeamData();
            sender.sendMessage("§aĐã tạo đội §e" + key + (self != null ? "§a và bạn đã vào đội." : ""));
            sender.sendMessage("§7Gọi bot cho đội: §f/kz team spawn " + key + " 3");
            return true;
        }
        if (action.equals("spawn")) {
            if (args.length < 2 || args.length > 3 || self == null) return false;
            Team team = getTeam(args[1]);
            if (team == null) { sender.sendMessage("§cKhông tìm thấy đội."); return true; }
            int count = count(args, 2, 3);
            sender.sendMessage("§aĐã gọi " + spawnTeam(self, team, count, self.getLocation()) + " bot cho đội §e" + team.name);
            return true;
        }
        if (action.equals("war")) {
            if (args.length < 3 || args.length > 4 || self == null) return false;
            Team a = getTeam(args[1]), b = getTeam(args[2]);
            if (a == null || b == null || a == b) { sender.sendMessage("§cCần hai đội khác nhau đã tạo."); return true; }
            int count = count(args, 3, 5);
            plugin.getConfig().set("bot.autoTarget", true);
            plugin.getConfig().set("bot.targetBots", true);
            plugin.saveConfig();
            Vector side = self.getLocation().getDirection().setY(0);
            side = side.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : new Vector(-side.getZ(), 0, side.getX()).normalize();
            Location front = self.getLocation();
            int first = spawnTeam(self, a, count, front.clone().add(side.clone().multiply(6)));
            int second = spawnTeam(self, b, count, front.clone().subtract(side.clone().multiply(6)));
            sender.sendMessage("§6" + a.name + " (" + first + ") §fđấu §6" + b.name + " (" + second + "). Dừng: /kz kill all");
            return true;
        }
        if (action.equals("kill")) {
            if (args.length != 2) return false;
            Team team = getTeam(args[1]);
            if (team == null) { sender.sendMessage("§cKhông tìm thấy đội."); return true; }
            List<Bot> members = bots.values().stream().filter(b -> b.team == team).toList();
            members.forEach(this::delete);
            sender.sendMessage("§aĐã xóa " + members.size() + " bot của đội " + team.name);
            return true;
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
                if (joining) pick(p, target); else teams.remove(p.getUniqueId());
                p.sendMessage(joining ? "§aBạn đã vào đội §e" + target.name : "§7Bạn đã rời đội.");
            }
            saveTeamData(); return true;
        }
        if (action.equals("split")) {
            int sides = 2;
            if (args.length == 2) try { sides = Integer.parseInt(args[1]); }
            catch (NumberFormatException ex) { return false; }
            sender.sendMessage("§a" + splitTeams(sender, sides)); return true;
        }
        if (action.equals("target")) {
            if (args.length != 3) { sender.sendMessage("§e/kz team target <đội> <đội khác|người chơi|none>"); return true; }
            Team team = getTeam(args[1]);
            if (team == null) { sender.sendMessage("§cKhông tìm thấy đội."); return true; }
            Team enemy = getTeam(args[2]);
            Player prey = enemy == null ? getServer().getPlayerExact(args[2]) : null;
            if (enemy == team || (enemy == null && prey == null && !args[2].equalsIgnoreCase("none"))) {
                sender.sendMessage("§cMục tiêu không hợp lệ."); return true;
            }
            setTeamTarget(team, enemy, prey == null ? null : prey.getUniqueId());
            sender.sendMessage("§aMục tiêu của đội " + team.name + ": " + teamTargetName(team)); return true;
        }
        if (action.equals("gather")) {
            if (!(sender instanceof Player p)) return false;
            if (args.length == 1) { gatherTeam(p); return true; }
            Team team = getTeam(args[1]);
            if (team == null) sender.sendMessage("§cKhông tìm thấy đội."); else gatherTeam(p, team);
            return true;
        }
        if (action.equals("formation")) {
            if (args.length == 3) {
                String key = args[1].toLowerCase(Locale.ROOT), value = args[2].toUpperCase(Locale.ROOT);
                if (key.equals("shape") && FORMATION_SHAPES.contains(value)) plugin.getConfig().set("bot.formation.shape", value);
                else if (key.equals("radius") || key.equals("spacing")) {
                    try { plugin.getConfig().set("bot.formation." + key, Double.parseDouble(value)); }
                    catch (NumberFormatException ex) { return false; }
                } else { sender.sendMessage("§eshape: " + String.join(", ", FORMATION_SHAPES) + " | radius 2-24 | spacing 1-6"); return true; }
                plugin.saveConfig();
            }
            sender.sendMessage("§aĐội hình " + formationSetting("shape") + " · bán kính " + formationSetting("radius")
                + " · khoảng cách " + formationSetting("spacing")); return true;
        }
        Team chosen = getTeam(args[0]);
        if (chosen == null) { sender.sendMessage("§cĐội/lệnh không tồn tại. Dùng /kz team list."); return true; }
        if (!(sender instanceof Player p)) return false;
        pick(p, chosen); saveTeamData();
        p.sendMessage(text("Bạn đã vào đội " + chosen.name, chosen.text)); return true;
    }

    /** Vào đội và từ giờ bot mình gọi cũng thuộc đội đó. */
    private void pick(Player player, Team team) {
        teams.put(player.getUniqueId(), team);
        settings.computeIfAbsent(player.getUniqueId(), k -> new Settings(plugin)).botTeam = team;
    }

    private static int count(String[] args, int index, int fallback) {
        if (args.length <= index) return fallback;
        try { return Math.max(1, Math.min(50, Integer.parseInt(args[index]))); }
        catch (NumberFormatException ex) { return fallback; }
    }

    private int spawnTeam(Player owner, Team team, int count, Location at) {
        Settings mine = settings.computeIfAbsent(owner.getUniqueId(), k -> new Settings(plugin));
        Settings one = new Settings(plugin);
        one.level = mine.level; one.gear = mine.gear; one.mode = mine.mode; one.bow = mine.bow;
        one.botTeam = team; one.count = count;
        int before = bots.size();
        summonAt(at, owner, one);
        return bots.size() - before;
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

    String randomBotName(String fallbackPrefix) {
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

    Scenes scenes() { return scenes; }
    boolean alive(Bot bot) { return bots.containsKey(bot.mob.getUniqueId()) && !bot.mob.isDead(); }
    Bot botOf(Entity entity) { return bots.get(entity.getUniqueId()); }
    List<String> kitNames() { return new ArrayList<>(kits.names()); }
    void follow(Player owner) { settings.computeIfAbsent(owner.getUniqueId(), id -> new Settings(plugin)); }

    /** Một bot có tên, đội và giáp định trước; chưa phát đồ. Trả về null khi đã đủ bot. */
    Bot spawnNpc(String wanted, Location at, Player owner, Team team, Gear gear) {
        if (activeBotCount() >= MAX_BOTS) return null;
        String name = wanted.replaceAll("[^A-Za-z0-9_]", "");
        if (name.length() > 16) name = name.substring(0, 16);
        for (int n = 2; name.isEmpty() || taken(name); n++)
            name = wanted.substring(0, Math.min(wanted.length(), 13)).replaceAll("[^A-Za-z0-9_]", "") + n;
        Bot bot = new Bot();
        bot.owner = owner == null ? new UUID(0, 0) : owner.getUniqueId();
        bot.team = team;
        bot.level = Level.HARD;
        bot.techLevel = Level.HARD;
        bot.gear = gear;
        bot.sword = gear.sword;
        bot.thinkOffset = random.nextInt(thinkInterval());
        bot.fake = FakeBot.spawn(name, at, owner, skins.pick());
        bot.mob = bot.fake.player();
        bots.put(bot.mob.getUniqueId(), bot);
        bot.mob.setGameMode(GameMode.SURVIVAL);
        bot.mob.getInventory().clear();
        bot.mob.playerListName(text(name, team.text));
        return bot;
    }

    private boolean taken(String name) {
        return getServer().getOnlinePlayers().stream().anyMatch(p -> p.getName().equalsIgnoreCase(name));
    }

    private void summonAt(Location center, Player owner, Settings s) {
        int amount = Math.min(s.count, MAX_BOTS - activeBotCount());
        for (int i = 0; i < amount; i++) {
            Location loc = center.clone().add(random.nextDouble() * 4 - 2, 0, random.nextDouble() * 4 - 2);
            if (!loc.getBlock().isPassable()) loc = center;
            Bot bot = new Bot();
            bot.owner = owner == null ? new UUID(0, 0) : owner.getUniqueId();
            bot.team = s.botTeam;
            bot.level = s.level;
            bot.mode = s.mode;
            bot.techLevel = globalTechLevel();
            applyModeFlags(bot);
            configureDefaultTechniques(bot);
            bot.apples = s.level.apples;
            bot.bow = s.bow && setting("useBows");
            bot.sword = s.gear.sword;
            bot.gear = s.gear;
            String botName = randomBotName("Bot");
            bot.fake = FakeBot.spawn(botName, loc, owner, skins.pick());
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
            if (bot.bow && setting("useBows")) bot.mob.getInventory().addItem(new ItemStack(Material.BOW));
            bot.mob.getInventory().setItem(9, new ItemStack(Material.ARROW, 64));
            Boolean state = hornState.get(bot.team);
            if (state != null) applyHorn(bot, state);
        }
    }

    void wear(Bot bot) {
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

    void delete(Bot bot) {
        UUID id = bot.mob.getUniqueId();
        Ghast mount = netherGhastMounts.remove(id);
        if (mount != null && mount.isValid()) mount.remove();
        if (bots.remove(id) != null) bot.fake.remove();
    }

    private final java.util.Set<String> guardAllowed = new java.util.HashSet<>();

    /** Lính canh chỉ đánh người lạ đến gần chỗ canh (16 ô). */
    private LivingEntity findIntruder(Bot bot) {
        Player best = null;
        double bestDist = 16 * 16;
        for (Player p : bot.post.getWorld().getPlayers()) {
            if (FakeBot.is(p) || p.isDead() || p.getUniqueId().equals(bot.owner)) continue;
            if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) continue;
            if (guardAllowed.contains(p.getName().toLowerCase(java.util.Locale.ROOT))) continue;
            double d = p.getLocation().distanceSquared(bot.post);
            if (d < bestDist) { bestDist = d; best = p; }
        }
        return best;
    }

    /** /kz guard [stop], /kz allow <tên>, /kz record start|stop, /kz replay */
    private static boolean wearsChestplate(Player p) {
        var item = p.getInventory().getChestplate();
        return item != null && !item.getType().isAir();
    }

    /** Chỉ cho console/CI: thử tù và trên một team VexBot. */
    private void vexTest(CommandSender console, String team) {
        int first = VexBridge.horn(team);
        boolean dressed = VexBridge.teamBots(team).stream().allMatch(x -> wearsChestplate(x));
        int second = VexBridge.horn(team);
        boolean hidden = VexBridge.teamBots(team).stream().noneMatch(x -> wearsChestplate(x));
        console.sendMessage("VexBridge " + (first > 0 && first == second && dressed && hidden ? "OK" : "FAIL")
            + " bots=" + first + "/" + second + " dressed=" + dressed + " hidden=" + hidden);
    }

    private boolean extraCommand(Player p, String[] args) {
        String cmd = args[0].toLowerCase(java.util.Locale.ROOT);
        String arg = args.length > 1 ? args[1].toLowerCase(java.util.Locale.ROOT) : "";
        UUID id = p.getUniqueId();
        List<Bot> mine = bots.values().stream().filter(b -> id.equals(b.owner) && !b.npc).toList();
        switch (cmd) {
            case "guard" -> {
                boolean stop = arg.equals("stop");
                mine.forEach(b -> b.post = stop ? null : p.getLocation().clone());
                p.sendMessage((stop ? "Đã thôi canh: " : "Bot canh tại đây: ") + mine.size());
            }
            case "allow" -> {
                if (arg.isEmpty()) p.sendMessage("Được phép: " + guardAllowed);
                else if (guardAllowed.remove(arg)) p.sendMessage("Đã bỏ quyền của " + arg);
                else { guardAllowed.add(arg); p.sendMessage("Đã cho phép " + arg); }
            }
            case "record" -> {
                if (arg.equals("stop")) p.sendMessage(moves.stop(p));
                else p.sendMessage(moves.start(p, arg.equals("start") ? (args.length > 2 ? args[2] : "") : arg));
            }
            case "moves" -> {
                if (List.of("often", "sometimes", "rarely", "off").contains(arg)) {
                    plugin.getConfig().set("bot.moves.frequency", arg);
                    plugin.saveConfig();
                    p.sendMessage("Bot dùng động tác: " + arg);
                } else if (arg.equals("delete") && args.length > 2) {
                    p.sendMessage(moves.delete(id, args[2].toLowerCase(java.util.Locale.ROOT)) ? "Đã xoá" : "Không có động tác đó");
                } else p.sendMessage("Động tác: " + moves.names(id) + " | /kz moves often|sometimes|rarely|off|delete <tên>");
            }
            case "replay" -> {
                List<String> names = moves.names(id);
                String name = arg.isEmpty() && !names.isEmpty() ? names.get(names.size() - 1) : arg;
                List<MoveBook.Frame> frames = moves.get(id, name);
                if (frames.isEmpty()) { p.sendMessage("Chưa có động tác đó. Đang có: " + names); return true; }
                mine.forEach(b -> play(b, frames, b.mob.getLocation().getYaw(), null));
                p.sendMessage(mine.size() + " bot diễn lại '" + name + "'");
            }
            case "arena" -> {
                if (arg.equals("stop")) {
                    arenaRound++;
                    mine.forEach(b -> b.duel = null);
                    scenes.clearSpectators();
                    p.sendMessage("Đã đóng đấu trường");
                } else startArena(p);
            }
            case "prison" -> {
                if (arg.equals("cell")) cell = p.getLocation().clone();
                else if (arg.equals("yard")) yard = p.getLocation().clone();
                else { p.sendMessage("/kz prison cell|yard"); return true; }
                p.sendMessage("Đã lưu vị trí " + arg);
            }
            case "jail" -> {
                Player target = getServer().getPlayerExact(args.length > 1 ? args[1] : "");
                if (target == null || cell == null) { p.sendMessage("Đặt /kz prison cell trước, rồi /kz jail <tên>"); return true; }
                prisoners.putIfAbsent(target.getUniqueId(), target.getLocation().clone());
                target.teleport(cell);
                watchPrison();
                p.sendMessage("Đã bắt " + target.getName());
            }
            case "free" -> {
                Player target = getServer().getPlayerExact(args.length > 1 ? args[1] : "");
                Location back = target == null ? null : prisoners.remove(target.getUniqueId());
                if (back != null) target.teleport(back);
                p.sendMessage(back == null ? "Người này không ở tù" : "Đã thả " + target.getName());
            }
            case "freetime" -> {
                if (yard == null && cell == null) { p.sendMessage("Đặt /kz prison yard trước"); return true; }
                freeUntil = System.currentTimeMillis() + 5 * 60_000L;
                // có cửa thì cai ngục tới mở, không có cửa thì đưa thẳng ra sân
                if (cell == null || !scenes.freeTime(cell, 5 * 60 * 20L)) forPrisoners(x -> x.teleport(yard));
                p.sendMessage("Giờ ra chơi 5 phút");
            }
            case "portalrod" -> {
                if (!arg.equals("stasis") && VexMenu.available()) VexMenu.portalRod(p);
                else p.getInventory().addItem(portalRod(arg.equals("stasis")));
            }
            case "nulltotem" -> {
                if (VexMenu.available()) VexMenu.nullTotem(p);
                else p.getInventory().addItem(scenes.nullTotem());
            }
            case "kingdom" -> {
                if (VexMenu.available() && scenes.kingdomNames().contains(arg))
                    VexMenu.kingdom(p, arg, scenes.members(arg), args.length > 2 ? args[2] : null);
                else scenes.kingdomCommand(p, args);
            }
            case "ambient" -> {
                int size = 0;
                try { size = Integer.parseInt(arg); } catch (NumberFormatException ignored) { }
                scenes.ambient(p, size);
                p.sendMessage(size > 0 ? "Bot đi lại quanh đây: " + Math.min(20, size) : "Đã tắt (bật: /kz ambient <1-20>)");
            }
            case "portal" -> {
                Player target = getServer().getPlayerExact(args.length > 1 ? args[1] : "");
                if (arg.equals("clear")) p.sendMessage("Đã dỡ " + scenes.clearGates() + " cổng");
                else if (arg.equals("keep")) {
                    boolean keep = args.length > 2 && args[2].equalsIgnoreCase("on");
                    plugin.getConfig().set("portal.keep", keep);
                    plugin.saveConfig();
                    p.sendMessage(keep ? "Cổng được giữ lại (dỡ: /kz portal clear)" : "Xong việc cổng bị TNT phá");
                } else if (target == null) p.sendMessage("/kz portal <người> [army|stasis] | keep on|off | clear");
                else if (args.length > 2 && args[2].equalsIgnoreCase("stasis")) scenes.stasis(p, target);
                else if (VexMenu.available()) VexMenu.portalArmy(p, target.getLocation(), "null", 10);
                else scenes.army(p, target);
            }
            case "build" -> {
                if (arg.equals("stop")) p.sendMessage(stopBuild() ? "Đã dừng xây" : "Không có công trình đang xây");
                else if (arg.equals("undo")) p.sendMessage("Đã hoàn tác " + undoBuild() + " khối");
                else startBuild(p, p.getLocation(), args.length > 1 ? args[1] : "",
                    args.length > 2 ? args[2].toLowerCase(java.util.Locale.ROOT) : "normal", mine);
            }
            default -> { return false; }
        }
        return true;
    }

    private int arenaRound;
    private Location cell, yard;
    private long freeUntil;
    private boolean watching;
    private final java.util.Map<UUID, Location> prisoners = new java.util.HashMap<>();

    /** Hai bot ngẫu nhiên của bạn đấu với nhau, xong trận thì tới cặp khác. */
    private void startArena(Player p) {
        int round = ++arenaRound;
        Location ring = p.getLocation().clone();
        scenes.spectators(p, ring);
        getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (round != arenaRound) { task.cancel(); return; }
            List<Bot> list = new ArrayList<>(bots.values().stream()
                .filter(b -> p.getUniqueId().equals(b.owner) && !b.npc && !b.mob.isDead()).toList());
            if (list.size() < 2) { task.cancel(); return; }
            if (list.stream().anyMatch(b -> b.duel != null && bots.containsKey(b.duel))) return;
            java.util.Collections.shuffle(list);
            Bot a = list.get(0), b = list.get(1);
            setTeam(a, getTeam("red"));
            setTeam(b, getTeam("blue"));
            a.mob.teleport(ring.clone().add(3, 0, 0));
            b.mob.teleport(ring.clone().add(-3, 0, 0));
            a.duel = b.mob.getUniqueId();
            b.duel = a.mob.getUniqueId();
        }, 1L, 40L);
    }

    private void forPrisoners(java.util.function.Consumer<Player> action) {
        for (UUID id : prisoners.keySet()) {
            Player x = getServer().getPlayer(id);
            if (x != null) action.accept(x);
        }
    }

    /** Tù nhân đi quá 8 ô khỏi phòng giam (ngoài giờ ra chơi) bị đưa về. */
    private void watchPrison() {
        if (watching) return;
        watching = true;
        getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (cell == null || System.currentTimeMillis() < freeUntil) return;
            forPrisoners(x -> {
                if (!x.getWorld().equals(cell.getWorld()) || x.getLocation().distanceSquared(cell) > 64) x.teleport(cell);
            });
        }, 20L, 10L);
    }

    @EventHandler
    public void onPrisonBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (!prisoners.containsKey(e.getPlayer().getUniqueId())) return;
        e.setCancelled(true);
        if (cell != null && System.currentTimeMillis() >= freeUntil) scenes.alarm(e.getPlayer(), cell);
    }

    @EventHandler
    public void onPrisonerRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
        if (cell != null && prisoners.containsKey(e.getPlayer().getUniqueId())) e.setRespawnLocation(cell);
    }

    private long moveInterval() {
        return switch (plugin.getConfig().getString("bot.moves.frequency", "often")) {
            case "off" -> -1L;
            case "rarely" -> 25_000L;
            case "sometimes" -> 10_000L;
            default -> 3_000L;
        };
    }

    /** Thỉnh thoảng dùng một động tác đã ghi trong lúc đánh, xoay về phía đối thủ. */
    private boolean useRecordedMove(Bot bot, LivingEntity enemy) {
        long every = moveInterval(), now = System.currentTimeMillis();
        if (every < 0 || bot.owner == null || now < bot.nextMove
                || bot.mob.getLocation().distanceSquared(enemy.getLocation()) > 144) return false;
        List<String> names = moves.names(bot.owner);
        if (names.isEmpty()) { bot.nextMove = now + 5_000L; return false; }
        List<MoveBook.Frame> frames = moves.get(bot.owner, names.get(random.nextInt(names.size())));
        bot.nextMove = now + frames.size() * 50L + every;
        Vector d = enemy.getLocation().toVector().subtract(bot.mob.getLocation().toVector());
        play(bot, frames, (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), enemy);
        return true;
    }

    private void play(Bot bot, List<MoveBook.Frame> frames, float baseYaw, LivingEntity enemy) {
        if (bot.replaying) return;
        bot.replaying = true;
        Location start = bot.mob.getLocation();
        int[] step = {0};
        getServer().getScheduler().runTaskTimer(plugin, task -> {
            boolean alive = bots.containsKey(bot.mob.getUniqueId()) && !bot.mob.isDead();
            MoveBook.Frame frame = alive && step[0] < frames.size() ? frames.get(step[0]++) : null;
            Location to = frame == null ? null : start.clone()
                .add(new Vector(frame.x(), frame.y(), frame.z()).rotateAroundY(Math.toRadians(-baseYaw)));
            if (to == null || !to.getBlock().isPassable()) {
                bot.replaying = false;
                if (alive) bot.mob.setSneaking(false);
                task.cancel();
                return;
            }
            to.setYaw(baseYaw + frame.yaw());
            to.setPitch(frame.pitch());
            bot.mob.teleport(to);
            bot.fake.look(to.getYaw(), to.getPitch());
            bot.mob.setVelocity(new Vector());
            bot.mob.setFallDistance(0);
            bot.mob.setSneaking(frame.sneak());
            hold(bot.mob, frame.held());
            if (frame.swing()) {
                bot.mob.swingMainHand();
                if (enemy != null && !enemy.isDead() && enemy.getWorld().equals(to.getWorld())
                        && bot.mob.getEyeLocation().distanceSquared(enemy.getEyeLocation()) <= 16
                        && bot.mob.hasLineOfSight(enemy)) bot.mob.attack(enemy);
            }
        }, 1L, 1L);
    }

    private record Placement(int x, int y, int z, org.bukkit.block.data.BlockData data) {}

    private org.bukkit.scheduler.BukkitTask building;
    private final Map<org.bukkit.block.Block, org.bukkit.block.data.BlockData> lastBuild = new LinkedHashMap<>();

    private boolean stopBuild() {
        if (building == null || building.isCancelled()) return false;
        building.cancel();
        return true;
    }

    private int undoBuild() {
        stopBuild();
        int restored = lastBuild.size();
        lastBuild.forEach((block, data) -> block.setBlockData(data, false));
        lastBuild.clear();
        return restored;
    }

    /** Bot xây file .litematic trong thư mục builds/ (hoặc structures/) của plugin, cạnh chỗ bạn đứng. */
    private void startBuild(CommandSender who, Location near, String name, String speed, List<Bot> builders) {
        if (building != null && !building.isCancelled()) { who.sendMessage("Đang xây dở, gõ /kz build stop trước."); return; }
        if (!name.matches("[A-Za-z0-9_-]+")) {
            String[] files = new java.io.File(plugin.getDataFolder(), "builds").list((dir, f) -> f.endsWith(".litematic"));
            who.sendMessage("/kz build <tên> [slow|normal|fast] | stop | undo. File đang có: "
                + (files == null ? "[]" : Arrays.toString(files)));
            return;
        }
        java.io.File file = new java.io.File(plugin.getDataFolder(), "builds/" + name + ".litematic");
        if (!file.isFile()) file = new java.io.File(plugin.getDataFolder(), "structures/" + name + ".litematic");
        List<Placement> blocks;
        try {
            blocks = readLitematic(file);
        } catch (java.io.IOException | RuntimeException ex) {
            who.sendMessage("Không đọc được " + file.getPath() + ": " + ex.getMessage());
            return;
        }
        Location origin = near.getBlock().getLocation().add(2, 0, 2);
        int perRun = speed.equals("fast") ? 40 : speed.equals("slow") ? 1 : 2;
        lastBuild.clear();
        int[] index = {0};
        building = getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (int n = 0; n < perRun && index[0] < blocks.size(); n++) {
                Placement block = blocks.get(index[0]++);
                Location at = origin.clone().add(block.x(), block.y(), block.z());
                if (at.getY() < at.getWorld().getMinHeight() || at.getY() >= at.getWorld().getMaxHeight()) continue;
                org.bukkit.block.Block place = at.getBlock();
                if (place.getState() instanceof org.bukkit.block.TileState) continue; // giữ nguyên rương, bảng...
                lastBuild.putIfAbsent(place, place.getBlockData());
                place.setBlockData(block.data(), false);
                if (!builders.isEmpty() && n % 4 == 0) {
                    Bot b = builders.get(index[0] % builders.size());
                    if (bots.containsKey(b.mob.getUniqueId())) {
                        b.mob.teleport(at.clone().add(0.5, 1, 0.5));
                        b.mob.swingMainHand();
                    }
                }
            }
            if (index[0] >= blocks.size()) {
                who.sendMessage("Xây xong " + blocks.size() + " khối");
                building.cancel();
            }
        }, 1L, speed.equals("slow") ? 4L : 1L);
        who.sendMessage("Bắt đầu xây " + blocks.size() + " khối");
    }

    @SuppressWarnings("unchecked")
    private List<Placement> readLitematic(java.io.File file) throws java.io.IOException {
        java.util.Map<String, Object> root;
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(
                new java.util.zip.GZIPInputStream(new java.io.FileInputStream(file))))) {
            byte type = in.readByte();
            in.readUTF();
            root = (java.util.Map<String, Object>) readTag(in, type);
        }
        List<Placement> out = new ArrayList<>();
        for (Object value : ((java.util.Map<String, Object>) root.get("Regions")).values()) {
            java.util.Map<String, Object> region = (java.util.Map<String, Object>) value;
            java.util.Map<String, Object> size = (java.util.Map<String, Object>) region.get("Size");
            java.util.Map<String, Object> pos = (java.util.Map<String, Object>) region.get("Position");
            int rx = (Integer) size.get("x"), ry = (Integer) size.get("y"), rz = (Integer) size.get("z");
            int sx = Math.abs(rx), sy = Math.abs(ry), sz = Math.abs(rz);
            if ((long) sx * sy * sz > 500_000) throw new java.io.IOException("công trình quá lớn");
            int ox = (Integer) pos.get("x") + Math.min(0, rx + 1);
            int oy = (Integer) pos.get("y") + Math.min(0, ry + 1);
            int oz = (Integer) pos.get("z") + Math.min(0, rz + 1);
            List<org.bukkit.block.data.BlockData> palette = new ArrayList<>();
            for (Object item : (List<Object>) region.get("BlockStatePalette")) {
                java.util.Map<String, Object> state = (java.util.Map<String, Object>) item;
                StringBuilder text = new StringBuilder((String) state.get("Name"));
                java.util.Map<String, Object> props = (java.util.Map<String, Object>) state.get("Properties");
                if (props != null && !props.isEmpty()) {
                    java.util.StringJoiner joined = new java.util.StringJoiner(",", "[", "]");
                    props.forEach((k, v) -> joined.add(k + "=" + v));
                    text.append(joined);
                }
                try { palette.add(getServer().createBlockData(text.toString())); }
                catch (IllegalArgumentException unknown) { palette.add(Material.AIR.createBlockData()); } // khối của bản khác
            }
            long[] data = (long[]) region.get("BlockStates");
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            long mask = (1L << bits) - 1;
            for (int i = 0; i < sx * sy * sz; i++) {
                long start = (long) i * bits;
                int word = (int) (start >>> 6), shift = (int) (start & 63);
                long raw = data[word] >>> shift;
                if (shift + bits > 64) raw |= data[word + 1] << (64 - shift);
                org.bukkit.block.data.BlockData block = palette.get((int) (raw & mask));
                if (block.getMaterial().isAir()) continue;
                out.add(new Placement(ox + i % sx, oy + i / (sx * sz), oz + (i / sx) % sz, block));
            }
        }
        out.sort(java.util.Comparator.comparingInt(Placement::y));
        return out;
    }

    private static Object readTag(java.io.DataInputStream in, byte type) throws java.io.IOException {
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: { byte[] a = new byte[in.readInt()]; in.readFully(a); return a; }
            case 8: return in.readUTF();
            case 9: {
                byte inner = in.readByte();
                int length = in.readInt();
                List<Object> list = new ArrayList<>();
                for (int i = 0; i < length; i++) list.add(readTag(in, inner));
                return list;
            }
            case 10: {
                java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
                for (byte next = in.readByte(); next != 0; next = in.readByte()) {
                    String key = in.readUTF();
                    map.put(key, readTag(in, next));
                }
                return map;
            }
            case 11: { int[] a = new int[in.readInt()]; for (int i = 0; i < a.length; i++) a[i] = in.readInt(); return a; }
            case 12: { long[] a = new long[in.readInt()]; for (int i = 0; i < a.length; i++) a[i] = in.readLong(); return a; }
            default: throw new java.io.IOException("NBT lạ: " + type);
        }
    }

    /** Cần Portal: quăng trúng ai thì cổng mở trước mặt người đó (quân chui ra, hoặc chỉ mình bạn). */
    private ItemStack portalRod(boolean stasis) {
        ItemStack rod = new ItemStack(Material.FISHING_ROD);
        org.bukkit.inventory.meta.ItemMeta meta = rod.getItemMeta();
        meta.displayName(Component.text(stasis ? "Portal Stasis" : "Portal Army"));
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "portal_army"),
            org.bukkit.persistence.PersistentDataType.BYTE, (byte) (stasis ? 2 : 1));
        rod.setItemMeta(meta);
        return rod;
    }

    @EventHandler
    public void onPortalHook(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof org.bukkit.entity.FishHook hook) || !(hook.getShooter() instanceof Player owner)) return;
        if (!(e.getHitEntity() instanceof LivingEntity target) || !owner.hasPermission("panel.admin")) return;
        ItemStack held = owner.getInventory().getItemInMainHand();
        if (!held.hasItemMeta()) return;
        Byte kind = held.getItemMeta().getPersistentDataContainer()
            .get(new NamespacedKey(plugin, "portal_army"), org.bukkit.persistence.PersistentDataType.BYTE);
        if (kind == null) return;
        e.setCancelled(true);
        hook.remove();
        if (kind == 2) scenes.stasis(owner, target);
        else if (VexMenu.available()) VexMenu.portalArmy(owner, target.getLocation(), "null", 10);
        else scenes.army(owner, target);
    }

    private LivingEntity findEnemy(Bot bot) {
        if (bot.prey != null) {
            return Bukkit.getEntity(bot.prey) instanceof LivingEntity prey && !prey.isDead()
                && prey.getWorld().equals(bot.mob.getWorld()) ? prey : null;
        }
        if (bot.duel != null) {
            Bot other = bots.get(bot.duel);
            if (other != null && !other.mob.isDead() && other.mob.getWorld().equals(bot.mob.getWorld())) return other.mob;
            bot.duel = null;
        }
        if (bot.post != null) return findIntruder(bot);
        Player commandedTarget = bossTarget == null ? null : getServer().getPlayer(bossTarget);
        if (commandedTarget != null && commandedTarget.isOnline()
                && commandedTarget.getWorld().equals(bot.mob.getWorld())
                && !commandedTarget.getUniqueId().equals(bossPlayer)
                && (bot.owner == null || !commandedTarget.getUniqueId().equals(bot.owner))
                && !(setting("ignoreCreative") && (commandedTarget.getGameMode() == GameMode.CREATIVE
                    || commandedTarget.getGameMode() == GameMode.SPECTATOR))) return commandedTarget;
        LivingEntity teamTarget = findTeamTarget(bot);
        if (teamTarget != null) return teamTarget;
        LivingEntity best = null;
        double bestDist = 32 * 32;
        List<LivingEntity> candidates = nearbyEntitySnapshots.computeIfAbsent(
                bot.mob.getWorld().getUID(), ignored -> new ArrayList<>(bot.mob.getWorld().getLivingEntities()));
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
            if (d < bestDist) { bestDist = d; best = e; }
        }
        return best;
    }

    // chạy mỗi tick: quyết định "phím bấm" cho từng bot
    private void tick() {
        botTick++;
        if (botTick % 100 == 0 && setting("leaveWhenEmpty") && !bots.isEmpty()
                && getServer().getOnlinePlayers().stream().allMatch(FakeBot::is)) {
            new ArrayList<>(bots.values()).forEach(this::delete);
        }
        if (entitySnapshotTick == Long.MIN_VALUE || botTick - entitySnapshotTick >= targetRefreshInterval()) {
            nearbyEntitySnapshots.clear();
            entitySnapshotTick = botTick;
        }
        int interval = thinkInterval();
        int thinkBudget = maxAiUpdatesPerTick();
        for (Bot bot : new ArrayList<>(bots.values())) {
            Player mob = bot.mob;
            if (mob.isDead()) continue;
            if (bot.boostCooldown > 0) bot.boostCooldown--;
            if (bot.stagger > 0) bot.stagger--;
            // Server trả PlayerVelocityEvent không kèm lực ngang khi bot bị chém, nên tự tính lực đẩy lùi.
            if (bot.hitBy != null && (bot.push == null || Math.hypot(bot.push.getX(), bot.push.getZ()) < 0.05)) {
                Vector hit = knockbackFrom(bot, bot.hitBy);
                if (hit != null) bot.push = hit;
            }
            bot.hitBy = null;
            if (bot.push != null) {
                launch(bot, bot.push);
                bot.push = null;
                bot.stagger = 8;
            }
            if (mob.isOnGround() && bot.boostCooldown <= 0) land(bot);
            // Kỵ binh đang cưỡi Ghast không được chạy AI đi bộ, tránh input làm rơi khỏi thú.
            Ghast mount = netherGhastMounts.get(mob.getUniqueId());
            boolean ridingGhast = mount != null && mount.isValid() && mount.getPassengers().contains(mob);
            // Quản lý trang bị theo chu kỳ, tránh quét túi đồ mỗi tick.
            if (!ridingGhast && botTick % 20 == Math.floorMod(bot.thinkOffset, 20)) manageArmor(bot);
            if (ridingGhast || movementFrozen || bot.passive || bot.replaying) bot.fake.input(0, 0, false, false);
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
                faceLocation(bot, destination);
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
                faceLocation(bot, destination);
                walk(bot, 1f, 0f, mob.isInWater() || bot.fake.bumped(), true);
                return;
            }
        }
        Player followTarget = bot.followTarget == null ? null : getServer().getPlayer(bot.followTarget);
        if (followTarget != null && followTarget.isOnline() && followTarget.getWorld().equals(mob.getWorld())) {
            double followDistance = mob.getLocation().distanceSquared(followTarget.getLocation());
            if (followDistance > 2.25) {
                face(bot, followTarget);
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
        if (enemy == null) {
            bot.critPending = false;
            bot.seen = 0;
            if (bot.post != null && bot.post.getWorld().equals(mob.getWorld())) {
                if (mob.getLocation().distanceSquared(bot.post) > 2.25) {
                    faceLocation(bot, bot.post);
                    walk(bot, 1f, 0f, swim || bot.fake.bumped(), false);
                } else bot.fake.input(0, 0, swim, false);
                return;
            }
            Player owner = getServer().getPlayer(bot.owner);
            Settings s = settings.get(bot.owner);
            Player master = bossPlayer == null ? null : getServer().getPlayer(bossPlayer);
            if (!bot.hornInvisible && master != null && master.isOnline() && master.getWorld().equals(mob.getWorld())
                    && mob.getLocation().distanceSquared(master.getLocation()) > 16) {
                if (lookTarget == null) face(bot, master);
                walk(bot, 1f, 0f, false, mob.getLocation().distanceSquared(master.getLocation()) > 100);
            } else if (!bot.hornInvisible && owner != null && s != null && s.follow && owner.getWorld().equals(mob.getWorld())
                    && owner.getLocation().distanceSquared(mob.getLocation()) > 2.25) {
                if (lookTarget == null) face(bot, owner);
                walk(bot, 1f, 0f, swim, true);
            } else if (!bot.hornInvisible && setting("wanderWhenIdle")) {
                wander(bot, swim);
            } else {
                bot.fake.input(0, 0, swim, false);
            }
            return;
        }

        if (useRecordedMove(bot, enemy)) return;
        if (lookTarget == null) face(bot, enemy);
        double dist = mob.getLocation().distance(enemy.getLocation());
        if (++bot.seen < override("reactionTicks", bot.level.reaction)) { bot.fake.input(0, 0, swim, false); return; }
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
        hold(mob, bot.sword);

        double range = number("attackRange", 3.0);
        if (random.nextInt(15) == 0) bot.strafe = -bot.strafe;
        float side = dist <= range + 1 && setting("strafeInCombo") ? bot.strafe * bot.level.strafe : 0f;
        boolean hop = "ON".equalsIgnoreCase(plugin.getConfig().getString("bot.bunnyHopMode")) && dist > 6;
        float forward = dist > range - 0.8 ? 1f : 0f;
        boolean inAttackRange = mob.getEyeLocation().distance(enemy.getEyeLocation()) <= range + 0.5
                && mob.hasLineOfSight(enemy);

        // Nhảy trước nhịp đánh; chỉ ra đòn khi đang rơi để vanilla tính critical hit.
        if (!bot.critPending && inAttackRange && mob.isOnGround() && bot.cooldown <= 6
                && random.nextDouble() < override("critPercent", bot.level.crit * 100) / 100.0) {
            bot.critPending = true;
            walk(bot, forward, side, true, dist > range);
            return;
        }
        boolean fallingCritWindow = bot.critPending && !mob.isOnGround()
                && mob.getVelocity().getY() < -0.05 && mob.getFallDistance() > 0.08f;
        walk(bot, forward, side, swim || hop, dist > range);

        if (bot.cooldown <= 0 && inAttackRange && (!bot.critPending || fallingCritWindow)) {
            mob.swingMainHand();
            if (random.nextDouble() >= override("missPercent", bot.level.miss * 100) / 100.0) mob.attack(enemy);
            bot.cooldown = bot.level.cooldown;
            bot.critPending = false;
        } else if (bot.critPending && mob.isOnGround()) {
            // Đã tiếp đất mà không có cửa sổ rơi (ví dụ bị chặn trần), bỏ lần crit để tránh kẹt AI.
            bot.critPending = false;
        }
    }

    /** Giá trị ghi đè độ khó; số âm nghĩa là dùng theo độ khó của bot. */
    private double override(String key, double fromLevel) {
        double value = number(key, -1);
        return value < 0 ? fromLevel : value;
    }

    private void wander(Bot bot, boolean swim) {
        if (--bot.wanderTicks <= 0) {
            bot.wanderTicks = 15 + random.nextInt(30);
            float yaw = random.nextFloat() * 360f - 180f;
            bot.mob.setRotation(yaw, 0);
            bot.fake.look(yaw, 0);
        }
        // Đi vài nhịp rồi đứng lại một lúc.
        if (bot.wanderTicks > 12) walk(bot, 0.6f, 0f, swim || bot.fake.bumped(), false);
        else bot.fake.input(0, 0, swim, false);
    }

    @EventHandler
    public void onBotPickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && FakeBot.is(p) && !setting("pickupLoot")) e.setCancelled(true);
    }

    /** Chỉ chạy từ console, dùng trong CI: bot có bị đẩy lùi và được cấp/thu đồ đúng quyền không. */
    private void selfTest(CommandSender console) {
        World world = getServer().getWorlds().get(0);
        Location spot = new Location(world, 0.5, world.getHighestBlockYAt(0, 0) + 1, 0.5, 0f, 0f);
        Settings red = new Settings(plugin); red.count = 1; red.botTeam = Team.RED;
        Settings blue = new Settings(plugin); blue.count = 1; blue.botTeam = Team.BLUE;
        summonAt(spot, null, red);
        summonAt(spot.clone().add(0, 0, 2), null, blue);
        Bot attacker = null, victim = null;
        for (Bot bot : bots.values()) { attacker = victim; victim = bot; }
        Bot a = attacker, v = victim;
        a.passive = true; v.passive = true;
        a.mob.teleport(spot);
        v.mob.teleport(spot.clone().add(0, 0, 2));
        getServer().getScheduler().runTaskLater(plugin, () -> {
            double startZ = v.mob.getLocation().getZ(), health = v.mob.getHealth();
            a.mob.attack(v.mob);
            getServer().getScheduler().runTaskLater(plugin, () -> {
                double moved = v.mob.getLocation().getZ() - startZ;
                console.sendMessage(String.format(Locale.ROOT, "Knockback: moved=%.2f damage=%.2f", moved,
                    health - v.mob.getHealth()));
                List<String> problems = new ArrayList<>();
                if (moved < 0.3) problems.add("knockback");
                v.mode = CombatMode.MACE;
                applyModeFlags(v);
                configureDefaultTechniques(v);
                applyGlobalModes();
                for (Material item : List.of(Material.MACE, Material.ELYTRA, Material.WIND_CHARGE))
                    if (v.mob.getInventory().contains(item)) problems.add("auto-item " + item);
                console.sendMessage(problems.isEmpty() ? "Bot selftest OK" : "Bot selftest FAIL " + problems);
                delete(a);
                delete(v);
            }, 10L);
        }, 80L);
    }

    /** Chỉ chạy từ console, dùng trong CI: bắn thử mọi đòn Orbital để bắt lỗi lúc chạy. */
    void orbitalSelfTest(CommandSender console, OrbitalModule orbital) {
        World world = getServer().getWorlds().get(0);
        Location spot = new Location(world, 0.5, world.getHighestBlockYAt(0, 0) + 1, 0.5);
        Settings one = new Settings(plugin);
        one.count = 1;
        summonAt(spot, null, one);
        Bot caster = null;
        for (Bot bot : bots.values()) caster = bot;
        Player mob = caster.mob;
        caster.passive = true;
        orbital.nuke(mob, spot, 0);
        orbital.nuke(mob, spot, 20);
        orbital.wither(mob, spot);
        orbital.dogs(mob, spot);
        orbital.warden(mob, spot);
        orbital.pearls(mob, orbital.chunkPlayers(mob));
        orbital.drill(mob, spot.clone().add(30, 0, 30));
        getServer().getScheduler().runTaskLater(plugin, () -> orbital.stab(mob, spot), 180L);
        getServer().getScheduler().runTaskLater(plugin, () -> orbital.chunk(mob, spot), 190L);
        getServer().getScheduler().runTaskLater(plugin, () -> console.sendMessage(
            "Orbital selftest OK, restored=" + orbital.undo() + " skins=" + skins.size()), 320L);
    }

    /** Chỉ chạy từ console, dùng trong CI: xây litematic, diễn lại động tác, mở hai loại cổng. */
    private void extraSelfTest(CommandSender console) {
        World world = getServer().getWorlds().get(0);
        Location spot = new Location(world, 0.5, world.getHighestBlockYAt(0, 0) + 1, 0.5);
        Settings two = new Settings(plugin);
        two.count = 2;
        summonAt(spot, null, two);
        bots.values().forEach(x -> x.passive = false);
        List<Bot> pair = new ArrayList<>(bots.values());
        Bot a = pair.get(pair.size() - 1), b = pair.get(pair.size() - 2);
        try {
            var region = new net.minecraft.nbt.CompoundTag();
            for (String part : new String[]{"Size", "Position"}) {
                var xyz = new net.minecraft.nbt.CompoundTag();
                boolean size = part.equals("Size");
                xyz.putInt("x", size ? 2 : 0);
                xyz.putInt("y", size ? 1 : 0);
                xyz.putInt("z", size ? 1 : 0);
                region.put(part, xyz);
            }
            var palette = new net.minecraft.nbt.ListTag();
            for (String block : new String[]{"minecraft:air", "minecraft:gold_block"}) {
                var state = new net.minecraft.nbt.CompoundTag();
                state.putString("Name", block);
                palette.add(state);
            }
            region.put("BlockStatePalette", palette);
            region.putLongArray("BlockStates", new long[]{5L});
            var regions = new net.minecraft.nbt.CompoundTag();
            regions.put("r", region);
            var root = new net.minecraft.nbt.CompoundTag();
            root.put("Regions", regions);
            net.minecraft.nbt.NbtIo.writeCompressed(root,
                new java.io.File(plugin.getDataFolder(), "builds/selftest.litematic").toPath());
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
        Location near = spot.clone().add(0, 20, 0);
        startBuild(console, near, "selftest", "fast", List.of(a));
        moves.add(a.owner, "selftest", List.of(
            new MoveBook.Frame(0, 0, 0, 0f, 0f, false, false, a.sword),
            new MoveBook.Frame(0, 0, 0.5, 10f, 0f, true, true, a.sword)));
        play(a, moves.get(a.owner, "selftest"), 0f, b.mob);
        b.passive = true;
        b.mob.setInvulnerable(true);
        a.nextMove = Long.MAX_VALUE; // không để bot tự dùng lại động tác trong lúc đang kiểm tra
        List<String> fails = new ArrayList<>();
        var later = getServer().getScheduler();
        later.runTaskLater(plugin, () -> {
            org.bukkit.block.Block built = near.getBlock().getLocation().add(2, 0, 2).getBlock();
            if (built.getType() != Material.GOLD_BLOCK) fails.add("build");
            if (undoBuild() != 2) fails.add("undo");
            if (a.replaying) fails.add("replay");
            moves.delete(a.owner, "selftest");
            a.passive = true;
            List<Bot> army = scenes.army(a.mob, b.mob);
            org.bukkit.block.Block inside = a.mob.getLocation().add(
                a.mob.getLocation().getDirection().setY(0).normalize().multiply(-1)).getBlock();
            later.runTaskLater(plugin, () -> {
                if (army.size() < 5) fails.add("army=" + army.size());
                for (Bot soldier : army)
                    if (!soldier.mob.getInventory().contains(Material.NETHERITE_SWORD)) { fails.add("sword"); break; }
                if (inside.getType() != Material.NETHER_PORTAL) fails.add("portal=" + inside.getType());
            }, 80L);
            later.runTaskLater(plugin, () -> {
                if (inside.getType() == Material.NETHER_PORTAL) fails.add("portal still open");
                scenes.stasis(a.mob, b.mob);
                scenes.soulKeepers(a.mob, spot);
                a.mob.getInventory().setItemInOffHand(scenes.nullTotem());
                if (scenes.summon(a.mob, "null") != 6) fails.add("kingdom");
                scenes.ambient(a.mob, 4);
                scenes.spectators(a.mob, spot);
                Location jail = spot.clone().add(20, 0, 20);
                jail.getBlock().getRelative(1, 0, 0).setType(Material.OAK_TRAPDOOR);
                if (!scenes.freeTime(jail, 100L)) fails.add("door");
                scenes.alarm(b.mob, jail);
            }, 260L);
            later.runTaskLater(plugin, () -> scenes.strike(a.mob, b.mob), 320L);
            later.runTaskLater(plugin, () -> {
                console.sendMessage(fails.isEmpty() ? "Extra selftest OK, bots=" + bots.size()
                    : "Extra selftest FAIL " + fails);
                scenes.reset();
            }, 420L);
        }, 100L);
    }

    record SettingEntry(String label, String info, Boolean state, Runnable click) {}

    List<SettingEntry> settingEntries(Player p) {
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings(plugin));
        List<SettingEntry> list = new ArrayList<>();
        list.add(new SettingEntry("Độ khó: " + s.level, "Áp dụng cho bot triệu hồi sau này", null, () -> {
            s.level = next(s.level); save("level", s.level.name()); }));
        list.add(new SettingEntry("Số bot: " + s.count, "Số bot mỗi lần triệu hồi (1-10)", null, () -> {
            s.count = s.count % 10 + 1; save("count", s.count); }));
        list.add(new SettingEntry("Trang bị: " + s.gear, "Áp dụng cho bot triệu hồi sau này", null, () -> {
            s.gear = next(s.gear); save("gear", s.gear.name()); }));
        list.add(toggle("autoTarget", "Tự tìm mục tiêu", "Tắt thì bot chỉ đánh trả"));
        list.add(toggle("targetPlayers", "Đánh người chơi", "Khi tự tìm mục tiêu"));
        list.add(toggle("targetBots", "Đánh bot đội khác", "Khi tự tìm mục tiêu"));
        list.add(toggle("targetMobs", "Đánh quái", "Khi tự tìm mục tiêu"));
        list.add(toggle("revengeMode", "Trả thù", "Đánh lại kẻ vừa tấn công"));
        list.add(toggle("ignoreCreative", "Bỏ qua Creative", "Không đánh người ở Creative/Spectator"));

        list.add(toggle("equipArmor", "Mặc giáp", "Áp dụng khi triệu hồi"));
        list.add(toggle("usePotions", "Dùng thuốc", "Bot được ném thuốc"));
        list.add(toggle("useBows", "Dùng cung", "Áp dụng khi triệu hồi"));
        list.add(toggle("strafeInCombo", "Lạng người khi đánh", "Di chuyển ngang trong combat"));
        boolean hop = "ON".equalsIgnoreCase(plugin.getConfig().getString("bot.bunnyHopMode"));
        list.add(new SettingEntry("Nhảy bunny hop", "Nhảy liên tục khi đuổi xa", hop, () -> save("bunnyHopMode", hop ? "OFF" : "ON")));
        list.add(toggle("retreat", "Rút lui khi ít máu", "Chạy khi máu dưới ngưỡng"));
        list.add(cycle("retreatHealthHearts", "Ngưỡng rút lui (tim)", 2, 3, 4, 5, 6, 8));
        list.add(cycle("attackRange", "Tầm đánh (block)", 2.5, 3, 3.5, 4));
        list.add(cycle("missPercent", "Tỉ lệ đánh trượt %", -1, 0, 10, 20, 35, 50));

        list.add(cycle("reactionTicks", "Độ trễ phản xạ (tick)", -1, 0, 2, 5, 10, 20));
        list.add(cycle("critPercent", "Tỉ lệ đánh chí mạng %", -1, 0, 25, 50, 75, 100));
        list.add(toggle("wanderWhenIdle", "Đi dạo khi rảnh", "Khi không có địch và không theo ai"));
        list.add(toggle("pickupLoot", "Nhặt đồ", "Bot nhặt vật phẩm dưới đất"));
        list.add(toggle("botAdvancements", "Thông báo thành tựu của bot", "Hiện trong chat khi bot đạt thành tựu"));
        list.add(toggle("botJoinMessage", "Thông báo bot vào server", "Join message của bot"));
        list.add(toggle("botLeaveMessage", "Thông báo bot rời server", "Leave message của bot"));
        list.add(toggle("botLeaveOnDeath", "Rời đi khi chết", "Xóa bot sau khi bị hạ"));
        list.add(toggle("leaveWhenEmpty", "Rời đi khi server trống", "Không còn người chơi thật"));
        for (String mode : List.of("mace", "spear", "cart", "ely")) {
            list.add(new SettingEntry("Chế độ " + mode.toUpperCase(Locale.ROOT), "Bot chỉ dùng khi đã có đồ (phát bằng kit)",
                globalModeEnabled(mode), () -> toggleGlobalMode(mode)));
        }
        list.add(new SettingEntry("Nhập vexbot_settings.json", "Đặt file vào plugins/KzdtnBOTpl rồi bấm", null,
            () -> importSettings(p, s)));
        return list;
    }

    private SettingEntry toggle(String key, String label, String info) {
        boolean on = setting(key);
        return new SettingEntry(label, info, on, () -> save(key, !on));
    }

    private SettingEntry cycle(String key, String label, double... values) {
        double current = number(key, -1);
        int index = -1;
        for (int i = 0; i < values.length; i++) if (values[i] == current) index = i;
        double following = values[(index + 1) % values.length];
        String shown = current < 0 ? "theo độ khó" : format(current);
        return new SettingEntry(label + ": " + shown, "Bấm để đổi", null, () -> save(key, following));
    }

    private static String format(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    private void save(String key, Object value) {
        plugin.getConfig().set("bot." + key, value);
        plugin.saveConfig();
    }

    /** Chỉ lấy những mục plugin này thực sự dùng. */
    private void importSettings(Player p, Settings s) {
        java.io.File file = new java.io.File(plugin.getDataFolder(), "vexbot_settings.json");
        if (!file.isFile()) {
            p.sendMessage("§cKhông thấy plugins/KzdtnBOTpl/vexbot_settings.json");
            return;
        }
        int applied = 0;
        try (var reader = java.nio.file.Files.newBufferedReader(file.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
            var global = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("global");
            for (String key : List.of("autoTarget", "targetPlayers", "targetBots", "targetMobs", "revengeMode",
                    "ignoreCreative", "equipArmor", "usePotions", "useBows", "strafeInCombo", "retreat",
                    "wanderWhenIdle", "pickupLoot", "botAdvancements", "botLeaveOnDeath", "leaveWhenEmpty")) {
                if (!global.has(key)) continue;
                plugin.getConfig().set("bot." + key, global.get(key).getAsBoolean());
                applied++;
            }
            for (String key : List.of("retreatHealthHearts", "attackRange")) {
                if (!global.has(key)) continue;
                plugin.getConfig().set("bot." + key, global.get(key).getAsDouble());
                applied++;
            }
            if (global.has("bunnyHopMode")) {
                plugin.getConfig().set("bot.bunnyHopMode", global.get("bunnyHopMode").getAsString());
                applied++;
            }
            if (global.has("difficulty")) {
                try {
                    s.level = Level.valueOf(global.get("difficulty").getAsString().toUpperCase(Locale.ROOT));
                    plugin.getConfig().set("bot.level", s.level.name());
                    applied++;
                } catch (IllegalArgumentException ignored) {
                    p.sendMessage("§eĐộ khó trong file không có trong plugin, giữ nguyên.");
                }
            }
            plugin.saveConfig();
            p.sendMessage("§aĐã nhập " + applied + " cài đặt từ vexbot_settings.json.");
        } catch (java.io.IOException | RuntimeException ex) {
            p.sendMessage("§cFile vexbot_settings.json không đọc được: " + ex.getMessage());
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
            if (bot.kit != null) giveBotKit(bot, bot.kit);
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

    private boolean consume(Player player, Material material) {
        if (!player.getInventory().contains(material)) return false;
        player.getInventory().removeItem(new ItemStack(material, 1));
        return true;
    }

    /** Phát kit cho bot; kit có mace, spear hoặc elytra thì bot được quyền dùng ngay. */
    boolean giveBotKit(Bot bot, String name) {
        if (!kits.give(name, bot.mob.getInventory())) return false;
        bot.kit = name;
        bot.stowed = null;
        applyModeFlags(bot);
        var inventory = bot.mob.getInventory();
        ItemStack chest = bot.mob.getEquipment().getChestplate();
        Material spear = null;
        for (ItemStack item : inventory.getStorageContents())
            if (item != null && item.getType().name().endsWith("_SPEAR")) spear = item.getType();
        boolean mace = inventory.contains(Material.MACE);
        boolean elytra = inventory.contains(Material.ELYTRA) || (chest != null && chest.getType() == Material.ELYTRA);
        bot.maceEnabled |= mace;
        bot.spearEnabled |= spear != null;
        bot.elyEnabled |= elytra;
        bot.elyMaceEnabled |= elytra && mace;
        bot.elySpearEnabled |= elytra && spear != null;
        configureDefaultTechniques(bot);
        Material sword = findKitSword(bot.mob);
        if (sword != null) bot.sword = sword;
        return true;
    }

    /** Đặt vận tốc thẳng vào entity để server không phát lại PlayerVelocityEvent cho chính plugin. */
    private void launch(Bot bot, Vector velocity) {
        bot.fake.setDeltaMovement(velocity.getX(), velocity.getY(), velocity.getZ());
    }

    private Vector knockbackFrom(Bot bot, UUID attackerId) {
        if (!(getServer().getEntity(attackerId) instanceof LivingEntity attacker)
                || !attacker.getWorld().equals(bot.mob.getWorld())) return null;
        Vector away = bot.mob.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 0.0001) return null;
        double strength = 0.4;
        if (attacker instanceof Player player && player.isSprinting()) strength += 0.5;
        if (attacker.getEquipment() != null)
            strength += 0.5 * attacker.getEquipment().getItemInMainHand().getEnchantmentLevel(org.bukkit.enchantments.Enchantment.KNOCKBACK);
        var resistance = bot.mob.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (resistance != null) strength *= Math.max(0, 1 - resistance.getValue());
        if (strength <= 0) return null;
        return away.normalize().multiply(strength).setY(Math.min(0.4, strength));
    }

    private void windBurst(Player mob) {
        mob.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, mob.getLocation(), 1);
        mob.getWorld().playSound(mob.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 1f);
    }

    private boolean hasElytra(Player mob) {
        ItemStack chest = mob.getEquipment().getChestplate();
        return mob.getInventory().contains(Material.ELYTRA) || (chest != null && chest.getType() == Material.ELYTRA);
    }

    private void wearElytra(Bot bot) {
        var equipment = bot.mob.getEquipment();
        ItemStack chest = equipment.getChestplate();
        if (chest != null && chest.getType() == Material.ELYTRA) return;
        var inventory = bot.mob.getInventory();
        int slot = inventory.first(Material.ELYTRA);
        if (slot < 0) return;
        ItemStack elytra = inventory.getItem(slot);
        inventory.setItem(slot, null);
        bot.stowed = chest == null ? new ItemStack(Material.AIR) : chest.clone();
        equipment.setChestplate(elytra);
    }

    private void land(Bot bot) {
        bot.airborne = false;
        if (bot.stowed == null) return;
        var equipment = bot.mob.getEquipment();
        ItemStack chest = equipment.getChestplate();
        if (chest != null && chest.getType() == Material.ELYTRA) bot.mob.getInventory().addItem(chest.clone());
        equipment.setChestplate(bot.stowed);
        bot.stowed = null;
    }

    /** Bay Elytra đúng luật: cất cánh bằng cầu gió hoặc nhảy, tăng tốc chỉ khi còn pháo hoa. */
    private boolean flyElytra(Bot bot, LivingEntity enemy, double dist) {
        Player mob = bot.mob;
        if (!bot.elyEnabled) return false;
        if (bot.airborne && dist <= 7) {
            // Áp sát: gập cánh, bổ xuống bằng mace nếu có.
            mob.setGliding(false);
            land(bot);
            if (bot.elyMaceEnabled && mob.getInventory().contains(Material.MACE)) bot.macePhase = 1;
            return false;
        }
        if (mob.isOnGround()) {
            if (dist <= (bot.maceEnabled ? 11 : 7) || bot.stagger > 0 || bot.boostCooldown > 0 || !hasElytra(mob)) return false;
            boolean wind = consume(mob, Material.WIND_CHARGE);
            if (!wind && !mob.getInventory().contains(Material.FIREWORK_ROCKET)) return false;
            face(bot, enemy);
            wearElytra(bot);
            if (wind) windBurst(mob);
            Vector up = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0).normalize().multiply(0.4);
            launch(bot, up.setY(wind ? 1.0 : 0.42));
            bot.airborne = true;
            bot.boostCooldown = 10;
            return true;
        }
        if (!bot.airborne) return false;
        face(bot, enemy);
        if (mob.getVelocity().getY() < 0) mob.setGliding(true);
        if (mob.isGliding() && bot.stagger <= 0 && bot.boostCooldown <= 0 && dist > 12
                && consume(mob, Material.FIREWORK_ROCKET)) {
            launch(bot, mob.getLocation().getDirection().multiply(techSpeed(bot) + 0.3));
            mob.getWorld().playSound(mob.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 1f);
            bot.boostCooldown = 30;
        }
        return true;
    }

    /** Cây spear bot đang có (loại nào cũng được). */
    private static Material carriedSpear(Player mob) {
        for (ItemStack item : mob.getInventory().getStorageContents())
            if (item != null && item.getType().name().endsWith("_SPEAR")) return item.getType();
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
            Vector direction = enemy.getEyeLocation().toVector().subtract(mob.getEyeLocation().toVector()).normalize();
            face(bot, enemy);
            mob.launchProjectile(EnderPearl.class, direction.multiply(1.45));
            mob.getInventory().removeItem(new ItemStack(Material.ENDER_PEARL, 1));
            bot.pearlCooldown = techCooldown(bot, 70);
            bot.fake.input(0, 0, swim, false);
            return true;
        }

        if (flyElytra(bot, enemy, dist)) return true;

        if (bot.maceEnabled || bot.elyMaceEnabled) {
            Material mace = Material.matchMaterial("MACE");
            if (mace != null && mob.getInventory().contains(mace)) {
                if (!hasTechnique(bot, Technique.MACE_SWAP) || bot.macePhase > 0) hold(mob, mace);
                else hold(mob, bot.sword);
                face(bot, enemy);
                if (mob.isOnGround() && dist > 3.2 && dist < 11 && bot.macePhase == 0 && bot.stagger <= 0
                        && consume(mob, Material.WIND_CHARGE)) {
                    hold(mob, mace);
                    bot.macePhase = 1;
                    windBurst(mob);
                    launch(bot, new Vector(0, techJump(bot), 0));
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
            Material spear = carriedSpear(mob);
            if (spear != null) {
                boolean useSpear = !hasTechnique(bot, Technique.SPEAR_SWAP) || dist > 3.2;
                hold(mob, useSpear ? spear : bot.sword);
                face(bot, enemy);
                double reach = useSpear && hasTechnique(bot, Technique.SPEAR_REACH) ? 4.6 : 3.2;
                if (dist > reach - 0.5) {
                    Vector lunge = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
                    if (lunge.lengthSquared() > 0.01 && dist < 7 && bot.cooldown <= 0 && bot.stagger <= 0
                            && mob.isOnGround()) {
                        bot.cooldown = techCooldown(bot, 20);
                        launch(bot, lunge.normalize().multiply(bot.techLevel.ordinal() >= Level.HARD.ordinal() ? 0.72 : 0.42)
                                .setY(mob.getVelocity().getY()));
                    }
                    walk(bot, 1f, 0f, swim, true); return true;
                }
                if (bot.cooldown <= 0 && mob.hasLineOfSight(enemy)) {
                    mob.swingMainHand(); mob.attack(enemy); bot.cooldown = techCooldown(bot, 14); return true;
                }
            }
        }

        if (bot.cartEnabled) {
            boolean crossbow = hasTechnique(bot, Technique.CART_CROSSBOW);
            boolean bow = hasTechnique(bot, Technique.CART_BOW);
            boolean loaded = mob.getInventory().contains(Material.ARROW)
                && (mob.getInventory().contains(Material.CROSSBOW) || mob.getInventory().contains(Material.BOW));
            if (dist > 7 && loaded && mob.hasLineOfSight(enemy) && bot.cooldown <= 0 && (crossbow || bow)) {
                boolean useCrossbow = crossbow && mob.getInventory().contains(Material.CROSSBOW);
                hold(mob, useCrossbow ? Material.CROSSBOW : Material.BOW);
                Vector aim = enemy.getEyeLocation().toVector().subtract(mob.getEyeLocation().toVector()).normalize();
                Arrow arrow = mob.launchProjectile(Arrow.class, aim.multiply(useCrossbow ? 3.0 : 2.6));
                arrow.setDamage(bot.techLevel.ordinal() >= Level.HARD.ordinal() ? 5.0 : 3.0);
                bot.cooldown = techCooldown(bot, useCrossbow ? 28 : 22); return true;
            }
            if (bot.cartCooldown <= 0 && dist >= 5 && dist <= 14 && consume(mob, Material.TNT_MINECART)) {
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

    private void walk(Bot bot, float forward, float side, boolean jump, boolean sprint) {
        Player mob = bot.mob;
        boolean obstacle = false;
        if (forward > 0 && mob.isOnGround()) {
            Vector direction = mob.getLocation().getDirection().setY(0);
            if (direction.lengthSquared() > 0.001) {
                Location ahead = mob.getLocation().clone().add(direction.normalize().multiply(0.65));
                var feetBlock = ahead.getBlock();
                var headBlock = feetBlock.getRelative(0, 1, 0);
                var aboveBlock = feetBlock.getRelative(0, 2, 0);
                obstacle = !feetBlock.isPassable() && headBlock.isPassable() && aboveBlock.isPassable();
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
        // Không có món đó thì thôi: bot chỉ dùng đồ đã được phát (kit).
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
        if (bot.stowed != null || mob.isGliding()) return;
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
        if (VexMenu.available()) {
            String vexTeam = VexMenu.hornTeam(p);
            if (vexTeam == null) return;
            int changed = VexBridge.horn(vexTeam);
            p.sendActionBar(text(changed == 0 ? "Team VexBot " + vexTeam + " chưa có bot"
                : "Team " + vexTeam + ": " + changed + " bot " + (VexBridge.armored(vexTeam) ? "mặc giáp" : "tàng hình"),
                NamedTextColor.GOLD));
            return;
        }
        Team team = teamOf(p);
        if (team == null) {
            if (!p.hasPermission("panel.admin")) return; // kèn thường của người chưa vào đội
            team = settings.computeIfAbsent(p.getUniqueId(), ignored -> new Settings(plugin)).botTeam;
        }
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
        Bot victim = bots.get(e.getEntity().getUniqueId());
        if (victim == null) return;
        victim.revenge = attacker.getUniqueId();
        if (e.getDamager() instanceof LivingEntity && e.getFinalDamage() > 0) victim.hitBy = e.getDamager().getUniqueId();
        if (hasTechnique(victim, Technique.JUMP_RESET)) victim.jumpResetTicks = 8;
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
        if (FakeBot.is(e.getPlayer()) && !setting("botJoinMessage")) e.joinMessage(null);
    }

    @EventHandler
    public void onBotQuit(PlayerQuitEvent e) {
        if (FakeBot.is(e.getPlayer()) && !setting("botLeaveMessage")) e.quitMessage(null);
    }

    @EventHandler
    public void onBotAdvancement(org.bukkit.event.player.PlayerAdvancementDoneEvent e) {
        if (FakeBot.is(e.getPlayer()) && !setting("botAdvancements")) e.message(null);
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
        if (sender instanceof org.bukkit.command.ConsoleCommandSender && args.length > 1 && args[0].equals("vextest")) {
            vexTest(sender, args[1]);
            return true;
        }
        if (sender instanceof Player p && p.hasPermission("panel.admin") && args.length > 0 && extraCommand(p, args)) return true;
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage("§6/kz spawn | mass_spawn <count> [randomgear] | kill [name|all] | list");
            sender.sendMessage("§e/kz view inventory|enderchest <name> | movement freeze|unfreeze");
            sender.sendMessage("§e/kz guard [stop] | allow <tên> | arena [stop] | prison cell|yard | jail|free <tên> | freetime");
            sender.sendMessage("§e/kz record <tên>|stop | moves | replay [tên] | build <tên> [slow|normal|fast]|stop|undo");
            sender.sendMessage("§e/kz portal <người> [army|stasis] | keep on|off | clear | portalrod [stasis]");
            sender.sendMessage("§e/kz kingdom <tên> | nulltotem | ambient <1-20>|0 | /orbital drill|soulkeepers");
            sender.sendMessage("§e/kz follow <bot> <player|stop> | goto <bot> <x> <y> <z> | look <bot> <player|stop>");
            sender.sendMessage("§e/kz settings list | settings <key> <value> | clear");
            sender.sendMessage("§e/kz createkit|updatekit <name> | deletekit list|<kit> | renamekit <kit> <newName>");
            sender.sendMessage("§e/kz reloadkits - tải lại file kit trong Kz_kits");
            sender.sendMessage("§e/kz kiticon | givekit list|<kit> [player|bot] | givekitall [kit]");
            sender.sendMessage("§e/kz givekitid <target> <kitId>|<kitId> | givekitallid <kitId> | getkitid [kit] | randomgear <targets>");
            sender.sendMessage("§e/kz boss set <player>|clear|target <player>|stop|protect on|off");
            sender.sendMessage("§e/kz team create <tên> [màu] | spawn <đội> [số] | war <đội A> <đội B> [số] | kill <đội>");
            sender.sendMessage("§e/kz team split <số phe> | target <đội> <đội|người|none> | gather [đội] | formation <shape|radius|spacing> <giá trị>");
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
                    bot.techniques.clear(); configureDefaultTechniques(bot);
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
                    scenes.reset();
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
            case "selftest" -> {
                if (!(sender instanceof org.bukkit.command.ConsoleCommandSender)) return false;
                selfTest(sender);
            }
            case "skin" -> {
                if (args.length == 2 && args[1].equalsIgnoreCase("reload")) {
                    plugin.reloadConfig();
                    skins.load(namePool.names());
                    sender.sendMessage("§aĐang tải lại skin, chờ khoảng một phút.");
                } else sender.sendMessage("§aĐã tải " + skins.size() + " skin. /kz skin reload để tải lại (danh sách: bot.skins.names trong config.yml).");
            }
            case "extratest" -> {
                if (!(sender instanceof org.bukkit.command.ConsoleCommandSender)) return false;
                extraSelfTest(sender);
            }
            case "reloadkits" -> {
                Map<String, String> broken = kits.reload();
                int reapplied = 0;
                for (Bot bot : bots.values())
                    if (bot.kit != null && !broken.containsKey(bot.kit) && giveBotKit(bot, bot.kit)) reapplied++;
                sender.sendMessage("§aĐã tải lại " + (kits.names().size() - broken.size()) + " kit, phát lại cho " + reapplied + " bot.");
                broken.forEach((name, error) -> sender.sendMessage("§cKit lỗi " + name + ": " + error));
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
                        else sender.sendMessage(giveBotKit(targetBot, kit) ? "Đã phát kit " + kit + " cho bot " + args[2] : "Không tìm thấy kit.");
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
                    if (giveBotKit(bot, kit)) given++;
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
                        sender.sendMessage(targetBot != null && giveBotKit(targetBot, kit) ? "Đã phát kit cho bot." : "Không tìm thấy player/bot.");
                    }
                } else return false;
            }
            case "givekitallid" -> {
                if (args.length != 2) return false;
                String kit = kits.nameById(args[1]);
                if (kit == null) { sender.sendMessage("Kit ID không hợp lệ."); return true; }
                int given = 0;
                for (Bot bot : bots.values()) if (giveBotKit(bot, kit)) given++;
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
                    for (Bot bot : bots.values()) if (giveBotKit(bot, available.get(random.nextInt(available.size())))) given++;
                } else {
                    for (String targetName : args[1].split(",")) {
                        Bot bot = findBot(targetName);
                        if (bot != null && giveBotKit(bot, available.get(random.nextInt(available.size())))) given++;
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
                    "deletekit", "renamekit", "kiticon", "importkits", "reloadkits", "skin", "givekit", "givekitall", "givekitid",
                    "givekitallid", "getkitid", "randomgear", "namepool",
                    "guard", "allow", "arena", "prison", "jail", "free", "freetime", "record", "moves", "replay",
                    "build", "portal", "portalrod", "kingdom", "nulltotem", "ambient");
        } else {
            String sub = args[0].toLowerCase(Locale.ROOT);
            options = switch (sub) {
                case "team" -> args.length == 2 ? new ArrayList<>(List.of("list", "create", "spawn", "war", "kill", "join", "leave", "delete", "deleteall", "split", "target", "gather", "formation")) {{ addAll(teamRegistry.keySet()); }}
                        : args.length == 3 && List.of("delete", "spawn", "war", "kill", "target", "gather").contains(args[1].toLowerCase(Locale.ROOT)) ? new ArrayList<>(teamRegistry.keySet())
                        : args.length == 4 && args[1].equalsIgnoreCase("war") ? new ArrayList<>(teamRegistry.keySet())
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
                case "guard", "arena" -> List.of("stop");
                case "prison" -> List.of("cell", "yard");
                case "jail", "free", "allow" -> onlineNamesAndStop();
                case "record" -> List.of("stop");
                case "moves" -> List.of("often", "sometimes", "rarely", "off", "delete");
                case "build" -> args.length == 2 ? List.of("stop", "undo") : List.of("slow", "normal", "fast");
                case "portal" -> args.length == 2 ? java.util.stream.Stream.concat(java.util.stream.Stream.of("keep", "clear"),
                        onlineNamesAndStop().stream()).toList() : args[1].equalsIgnoreCase("keep") ? List.of("on", "off") : List.of("army", "stasis");
                case "kingdom" -> args.length == 2 ? scenes.kingdomNames()
                    : List.of("netherite", "diamond", "iron", "easy", "normal", "hard", "perfect", "red", "blue", "myinv", "none");
                case "portalrod" -> List.of("army", "stasis");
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
        List<Entry> list = new ArrayList<>(List.of(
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
        ));
        List<Entry> tactics = new ArrayList<>();
        for (int sides = 2; sides <= 4; sides++) {
            int count = sides;
            tactics.add(new Entry("Chia " + count + " phe", "Chia đều bot của bạn vào " + count + " đội",
                () -> p.sendMessage(text(splitTeams(p, count), NamedTextColor.GREEN))));
        }
        tactics.add(new Entry("Mục tiêu đội " + s.botTeam + ": " + teamTargetName(s.botTeam), "Chọn đội hoặc người chơi để tấn công",
            () -> cycleTeamTarget(s.botTeam)));
        tactics.add(new Entry("Tập hợp / giải tán đội " + s.botTeam, "Bot xếp đội hình quanh bạn, bấm lại để giải tán",
            () -> gatherTeam(p, s.botTeam)));
        for (String key : List.of("shape", "radius", "spacing")) {
            String label = switch (key) { case "shape" -> "Đội hình"; case "radius" -> "Bán kính"; default -> "Khoảng cách"; };
            tactics.add(new Entry(label + ": " + formationSetting(key), "Bấm để đổi", () -> cycleFormationSetting(key)));
        }
        tactics.add(new Entry("Kèn tập hợp: " + formationSetting("horn"), "Đổi giữa Formation Horn và Goat Horn thường",
            () -> cycleFormationSetting("horn")));
        tactics.add(new Entry("Lấy kèn tập hợp", "Formation Horn cần bật Horn trong panel", () -> {
            if (useGoatHornForFormation()) p.getInventory().addItem(new ItemStack(Material.GOAT_HORN));
            else ((ServerPanel) plugin).giveFormationHorn(p);
        }));
        list.addAll(1, tactics);
        return list;
    }

    String teamName(Player p) { Team t = teamOf(p); return t == null ? "none" : t.name; }

    private <E extends Enum<E>> E next(E v) {
        E[] all = v.getDeclaringClass().getEnumConstants();
        return all[(v.ordinal() + 1) % all.length];
    }
}
