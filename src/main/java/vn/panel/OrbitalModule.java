package vn.panel;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

/**
 * Nuke, Stab, Wither, Dogs, Chunk Eater và Stasis, kèm hoàn tác hố nổ.
 * Cách vận hành tham khảo Orbitalstrike-Plugin của Fairyzz (giấy phép MIT).
 */
final class OrbitalModule implements Listener {
    private static final int HISTORY = 10;

    private final ServerPanel plugin;
    private final NamespacedKey strikeKey;
    /** Khối đã mất của từng đợt bắn, đợt mới nhất nằm cuối. */
    private final LinkedHashMap<Integer, Map<Block, BlockData>> craters = new LinkedHashMap<>();
    private int nextStrike;
    private final Map<UUID, Location> stasis = new HashMap<>();

    OrbitalModule(ServerPanel plugin) {
        this.plugin = plugin;
        strikeKey = new NamespacedKey(plugin, "orbital_strike");
    }

    Location target(Player player) {
        int range = 500; // tầm ngắm như OrbitalRailgun
        Block block = player.getTargetBlockExact(range);
        return block == null
            ? player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(32))
            : block.getLocation().add(0.5, 1.0, 0.5);
    }

    /** Theo OrbitalRailgun: TNT thả từ 50 ô. Số vòng (1-10) và TNT mỗi tick chỉnh trong Panel. */
    void nuke(Player player, Location target, List<Vector> offsets, int perTick) {
        int strike = newStrike();
        int rings = Math.max(1, Math.min(10, plugin.getConfig().getInt("unstable.orbitals.ring-count", 10)));
        List<Vector> speeds = new ArrayList<>();
        for (int ring = 0; ring < rings; ring++) {
            double speed = (2.0 + 1.3 * ring) / 10.0;
            int count = 24 + 8 * ring;
            for (int i = 0; i < count; i++) {
                double angle = Math.PI * 2.0 * i / count;
                speeds.add(new Vector(Math.cos(angle) * speed, 0, Math.sin(angle) * speed));
            }
        }
        beam(target, 50);
        Location top = target.clone().add(0, 50, 0);
        new BukkitRunnable() {
            private int index;
            @Override public void run() {
                if (!loaded(top)) { cancel(); return; }
                for (int n = 0; index < speeds.size() && n < perTick; n++) {
                    spawn(top, player, strike, 80).setVelocity(speeds.get(index++));
                }
                if (index >= speeds.size()) cancel();
            }
        }.runTaskTimer(plugin, 20L, 1L);
    }

    /** Vòng đồng tâm: vòng càng ngoài càng nhiều TNT, cộng một quả chính giữa. */
    List<Vector> rings(int total, int rings) {
        double spacing = Math.max(0.5, Math.min(5.0, plugin.getConfig().getDouble("unstable.orbitals.ring-spacing", 1.5)));
        double weight = rings * (rings + 1) / 2.0;
        List<Vector> offsets = new ArrayList<>(total + rings);
        offsets.add(new Vector(0, 0, 0));
        for (int ring = 1; ring <= rings; ring++) {
            int points = Math.max(4, (int) Math.round(total * ring / weight));
            for (int i = 0; i < points; i++) {
                double angle = Math.PI * 2.0 * i / points;
                offsets.add(new Vector(Math.cos(angle) * ring * spacing, 0, Math.sin(angle) * ring * spacing));
            }
        }
        return offsets;
    }

    /** Giống OrbitalRailgun: cột 250 TNT từ mục tiêu xuống dưới, nổ ngay. */
    void stab(Player player, Location target) {
        int strike = newStrike();
        World world = target.getWorld();
        beam(target, 50);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Random random = new Random();
            Location start = target.clone().add(0, 1, 0);
            for (int i = 0; i < 250 && start.getY() - i >= world.getMinHeight(); i++) {
                Location at = start.clone().add((random.nextDouble() - 0.5) * 0.8, -i, (random.nextDouble() - 0.5) * 0.8);
                if (!loaded(at)) break;
                spawn(at, player, strike, 0);
            }
        }, 20L);
    }

    /** Theo Orbitalstrike 1.7.5: mỗi 8 tick thả 15 đầu Wither xanh trong vùng 20x20, bám một mục tiêu. */
    void wither(Player caster, Location target) {
        World world = target.getWorld();
        Vector look = caster.getLocation().getDirection().setY(0);
        Vector along = look.lengthSquared() < 0.01 ? new Vector(0, 0, 1) : look.normalize();
        Vector side = along.clone().crossProduct(new Vector(0, 1, 0)).normalize();
        Random random = new Random();
        new BukkitRunnable() {
            private int elapsed;
            private Player prey;
            private Location center = target.clone();
            @Override public void run() {
                if (elapsed >= 600) { cancel(); return; }
                elapsed += 8;
                if (prey == null || !trackable(prey, caster, world)) prey = nearest(center, caster, 48);
                if (prey != null) center = prey.getLocation();
                for (int i = 0; i < 15; i++) {
                    Location from = center.clone().add(0, 28, 0)
                        .add(along.clone().multiply((random.nextDouble() - 0.5) * 20))
                        .add(side.clone().multiply((random.nextDouble() - 0.5) * 20));
                    if (!loaded(from)) continue;
                    Vector aim = prey == null ? new Vector(0, -1, 0)
                        : prey.getLocation().add(0, 1, 0).toVector().subtract(from.toVector()).normalize();
                    org.bukkit.entity.WitherSkull skull = world.spawn(from, org.bukkit.entity.WitherSkull.class);
                    skull.setShooter(caster);
                    skull.setCharged(true);
                    skull.setYield(1f);
                    skull.setInvulnerable(true);
                    skull.setDirection(aim);
                    skull.setVelocity(aim.multiply(3));
                }
            }
        }.runTaskTimer(plugin, delay(), 8L);
    }

    private static boolean trackable(Player p, Player caster, World world) {
        return p.isOnline() && !p.isDead() && !p.equals(caster) && p.getWorld().equals(world)
            && p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR;
    }

    /** Theo Orbitalstrike 1.7.5: 50 sói thuần mặc giáp trong bán kính 5 ô, Speed I và Strength II. */
    void dogs(Player caster, Location target) {
        int count = Math.max(1, Math.min(100, plugin.getConfig().getInt("unstable.orbitals.dog-count", 50)));
        Random random = new Random();
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double radius = random.nextDouble() * 5;
            Location at = target.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
            if (!loaded(at)) continue;
            while (at.getY() > at.getWorld().getMinHeight() && at.getBlock().getType().isAir()) at.subtract(0, 1, 0);
            while (at.getY() < at.getWorld().getMaxHeight() && !at.getBlock().isPassable()) at.add(0, 1, 0);
            if (at.getBlock().isLiquid()) continue;
            org.bukkit.entity.Wolf wolf = at.getWorld().spawn(at, org.bukkit.entity.Wolf.class);
            wolf.setTamed(true);
            wolf.setOwner(caster);
            wolf.setSitting(false);
            wolf.setCollarColor(DyeColor.RED);
            wolf.getEquipment().setItem(org.bukkit.inventory.EquipmentSlot.BODY, new org.bukkit.inventory.ItemStack(Material.WOLF_ARMOR));
            wolf.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SPEED, 2400, 0));
            wolf.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH, 2400, 1));
        }
    }

    /** Xóa cả chunk đang nhắm (trừ bedrock và khối chứa dữ liệu) sau 5 giây mưa TNT. Hoàn tác được. */
    void chunk(Player player, Location target) {
        int strike = newStrike();
        World world = target.getWorld();
        int cx = target.getBlockX() >> 4, cz = target.getBlockZ() >> 4;
        Random random = new Random();
        for (int i = 0; i < 80; i++) {
            Location at = new Location(world, (cx << 4) + random.nextDouble() * 16, target.getY() + 35,
                (cz << 4) + random.nextDouble() * 16);
            if (loaded(at)) spawn(at, player, strike, 90).setYield(2f);
        }
        new BukkitRunnable() {
            @Override public void run() {
                Map<Block, BlockData> crater = craters.get(strike);
                if (crater == null || !world.isChunkLoaded(cx, cz)) return;
                org.bukkit.Chunk chunk = world.getChunkAt(cx, cz);
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                    for (int y = world.getMinHeight(); y < world.getMaxHeight(); y++) {
                        Block block = chunk.getBlock(x, y, z);
                        Material type = block.getType();
                        if (type.isAir() || type == Material.BEDROCK || block.getState(false) instanceof TileState) continue;
                        crater.putIfAbsent(block, block.getBlockData());
                        block.setType(Material.AIR, false);
                    }
            }
        }.runTaskLater(plugin, 100L);
    }

    void markStasis(Player player) {
        stasis.put(player.getUniqueId(), player.getLocation());
        player.sendMessage(net.kyori.adventure.text.Component.text("Đã ghi điểm Stasis. Quăng cần rồi thu về để quay lại.",
            net.kyori.adventure.text.format.NamedTextColor.GREEN));
    }

    boolean hasStasis(Player player) { return stasis.containsKey(player.getUniqueId()); }

    void recall(Player player) {
        Location at = stasis.remove(player.getUniqueId());
        if (at == null) return;
        player.teleport(at);
        at.getWorld().playSound(at, Sound.ENTITY_PLAYER_TELEPORT, 1f, 1f);
    }

    private static Player nearest(Location from, Player except, double range) {
        Player best = null;
        double distance = range * range;
        for (Player p : from.getWorld().getPlayers()) {
            if (p.equals(except) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR
                    || p.getGameMode() == GameMode.CREATIVE) continue;
            double d = p.getLocation().distanceSquared(from);
            if (d < distance) { distance = d; best = p; }
        }
        return best;
    }

    private long delay() {
        return Math.max(1, Math.min(200, plugin.getConfig().getInt("unstable.orbitals.delay-ticks", 10)));
    }

    private TNTPrimed spawn(Location at, Player source, int strike, int fuse) {
        float power = (float) Math.max(1.0, Math.min(10.0, plugin.getConfig().getDouble("unstable.orbitals.power", 4.0)));
        TNTPrimed tnt = at.getWorld().spawn(at, TNTPrimed.class);
        tnt.setVelocity(new Vector(0, 0, 0));
        tnt.setFuseTicks(fuse);
        tnt.setYield(power);
        tnt.setSource(source);
        tnt.getPersistentDataContainer().set(strikeKey, PersistentDataType.INTEGER, strike);
        return tnt;
    }

    /** Số tick để TNT rơi hết một độ cao (trọng lực 0.04, cản 0.98). */
    private static int fallTicks(double height) {
        double velocity = 0, fallen = 0;
        int ticks = 0;
        while (fallen < height) {
            velocity = (velocity + 0.04) * 0.98;
            fallen += velocity;
            ticks++;
        }
        return ticks;
    }

    private static boolean loaded(Location at) {
        return at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
    }

    private static void beam(Location target, int height) {
        for (int y = 0; y <= height; y += 2)
            target.getWorld().spawnParticle(Particle.END_ROD, target.clone().add(0, y, 0), 3, 0.1, 0.5, 0.1, 0);
        target.getWorld().playSound(target, Sound.BLOCK_BEACON_ACTIVATE, 3f, 0.6f);
    }

    private int newStrike() {
        int id = ++nextStrike;
        craters.put(id, new HashMap<>());
        while (craters.size() > HISTORY) craters.remove(craters.keySet().iterator().next());
        return id;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStrikeExplode(EntityExplodeEvent event) {
        Integer strike = event.getEntity().getPersistentDataContainer().get(strikeKey, PersistentDataType.INTEGER);
        if (strike == null) return;
        // Rương, shulker, spawner... không bị phá, nên hoàn tác chỉ cần lưu BlockData.
        event.blockList().removeIf(block -> block.getState(false) instanceof TileState);
        Map<Block, BlockData> crater = craters.get(strike);
        if (crater != null) for (Block block : event.blockList()) crater.putIfAbsent(block, block.getBlockData());
    }

    /** Dựng lại hố của đợt bắn gần nhất; trả về số khối đã khôi phục. */
    int undo() {
        List<Integer> ids = new ArrayList<>(craters.keySet());
        Collections.reverse(ids);
        for (int id : ids) {
            Map<Block, BlockData> crater = craters.remove(id);
            if (crater.isEmpty()) continue;
            crater.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<Block, BlockData> e) -> e.getKey().getY()))
                .forEach(e -> e.getKey().setBlockData(e.getValue(), false));
            return crater.size();
        }
        return 0;
    }
}
