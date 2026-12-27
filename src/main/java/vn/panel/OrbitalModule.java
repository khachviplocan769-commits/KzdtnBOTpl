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
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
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
    private final NamespacedKey totemKey;
    /** Khối đã mất của từng đợt bắn, đợt mới nhất nằm cuối. */
    private final LinkedHashMap<Integer, Map<Block, BlockData>> craters = new LinkedHashMap<>();
    private int nextStrike;
    private final Map<Long, Integer> tickets = new HashMap<>();
    private final Map<UUID, Location> stasis = new HashMap<>();

    OrbitalModule(ServerPanel plugin) {
        this.plugin = plugin;
        strikeKey = new NamespacedKey(plugin, "orbital_strike");
        totemKey = new NamespacedKey(plugin, "totem_stasis");
    }

    private org.bukkit.configuration.file.FileConfiguration cfg() { return plugin.getConfig(); }

    Location target(Player player) {
        int range = 500; // tầm ngắm như OrbitalRailgun
        Block block = player.getTargetBlockExact(range);
        return block == null
            ? player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(32))
            : block.getLocation().add(0.5, 1.0, 0.5);
    }

    /**
     * Theo NukeStrike của Fairyzz: TNT hiện lơ lửng trên mục tiêu, sau 1,5 giây bung thành các vòng cách nhau 4 ô
     * (mỗi vòng bỏ ngẫu nhiên 20-35%), rơi xuống và cùng nổ.
     */
    static final int MAX_RINGS = 40;

    /** wanted = 0 thì dùng số vòng trong config. */
    void nuke(Player player, Location target, int wanted) {
        int strike = newStrike();
        int rings = Math.max(1, Math.min(MAX_RINGS, wanted > 0 ? wanted : cfg().getInt("unstable.orbitals.ring-count", 10)));
        double x0 = target.getBlockX(), z0 = target.getBlockZ();
        Location center = new Location(target.getWorld(), x0 + 0.5,
            target.getBlockY() + cfg().getInt("unstable.orbitals.nuke-height", 74), z0 + 0.5);
        if (!loaded(center)) return;
        beam(target, 50);
        double spacing = Math.max(1, Math.min(6, cfg().getDouble("unstable.orbitals.nuke-spacing", 4)));
        float power = (float) Math.max(1, Math.min(10, cfg().getDouble("unstable.orbitals.nuke-power", 6)));
        double width = rings * spacing;
        if (cfg().getBoolean("unstable.orbitals.double-rings", false)) { // cùng độ rộng, gấp đôi số vòng
            rings = Math.min(MAX_RINGS, rings * 2);
            spacing = width / rings;
        }
        if (width > 40) keepTicking(center, (int) Math.ceil(width));
        List<TNTPrimed> all = new ArrayList<>();
        all.add(hovering(center, player, strike)); // quả giữa rơi thẳng
        List<Vector> velocities = new ArrayList<>();
        velocities.add(new Vector(0, 0, 0));
        Random random = new Random();
        for (int ring = 1; ring <= rings; ring++) {
            double radius = ring * spacing;
            int full = 40 + ring * 2;
            int remove = Math.min((int) (full * (0.20 + random.nextDouble() * 0.15)), full - 10);
            List<Integer> indices = new ArrayList<>();
            for (int i = 0; i < full; i++) indices.add(i);
            Collections.shuffle(indices, random);
            for (int i : indices.subList(0, full - remove)) {
                double angle = Math.toRadians(i * (360.0 / full) + ring * 10);
                double dx = Math.round((x0 + radius * Math.cos(angle)) * 10) / 10.0 + 0.5 - center.getX();
                double dz = Math.round((z0 + radius * Math.sin(angle)) * 10) / 10.0 + 0.5 - center.getZ();
                all.add(hovering(center, player, strike));
                velocities.add(new Vector(dx / 30.0, 0, dz / 30.0));
            }
        }
        for (TNTPrimed tnt : all) tnt.setYield(power);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (int i = 0; i < all.size(); i++) {
                TNTPrimed tnt = all.get(i);
                if (tnt.isDead()) continue;
                tnt.setVelocity(velocities.get(i));
                tnt.setGravity(true);
            }
        }, 30L);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (TNTPrimed tnt : all) if (!tnt.isDead()) tnt.setFuseTicks(1);
        }, 160L);
    }

    /** Nuke lớn bay xa hơn vùng mô phỏng quanh người chơi: giữ các chunk hoạt động cho tới khi nổ xong. */
    private void keepTicking(Location center, int radius) {
        World world = center.getWorld();
        List<Long> held = new ArrayList<>();
        int cx = center.getBlockX() >> 4, cz = center.getBlockZ() >> 4, r = (radius >> 4) + 1;
        for (int x = cx - r; x <= cx + r; x++) for (int z = cz - r; z <= cz + r; z++) {
            long key = org.bukkit.Chunk.getChunkKey(x, z);
            held.add(key);
            int chunkX = x, chunkZ = z;
            if (tickets.merge(key, 1, Integer::sum) == 1)
                world.getChunkAtAsync(x, z).thenAccept(chunk -> {
                    if (tickets.containsKey(key)) world.addPluginChunkTicket(chunkX, chunkZ, plugin);
                });
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (long key : held)
                if (tickets.merge(key, -1, Integer::sum) <= 0) {
                    tickets.remove(key);
                    world.removePluginChunkTicket((int) key, (int) (key >> 32), plugin);
                }
        }, 240L);
    }

    private TNTPrimed hovering(Location at, Player source, int strike) {
        TNTPrimed tnt = spawn(at, source, strike, 10_000);
        tnt.setGravity(false);
        tnt.setYield(6f);
        tnt.setInvulnerable(true);
        return tnt;
    }

    /** Theo StabStrike của Fairyzz: hai TNT mỗi 2 ô từ mặt đất xuống đáy thế giới, nổ ngay. */
    void stab(Player player, Location target) {
        int strike = newStrike();
        Location ground = ground(target);
        World world = ground.getWorld();
        beam(target, 50);
        for (int y = ground.getBlockY(); y >= world.getMinHeight(); y -= 2) {
            Location base = new Location(world, ground.getX(), y, ground.getZ());
            if (!loaded(base)) return;
            for (double offset : new double[]{0.3, -0.3}) {
                Location at = base.clone().add(offset, 0, offset);
                if (!at.getBlock().isLiquid()) spawn(at, player, strike, 0);
            }
        }
    }

    /** Mưa ngọc Ender rồi khoan TNT thẳng xuống đáy thế giới. Hoàn tác được. */
    void drill(Player player, Location target) {
        int strike = newStrike();
        Location ground = ground(target);
        World world = ground.getWorld();
        if (!loaded(ground)) return;
        beam(target, 50);
        int pearls = Math.max(0, Math.min(1000, cfg().getInt("unstable.orbitals.drill-pearls", 300)));
        Random random = new Random();
        List<org.bukkit.entity.Entity> rain = new ArrayList<>();
        for (int i = 0; i < pearls; i++) // không có người ném nên không dịch chuyển ai
            rain.add(world.spawn(ground.clone().add(random.nextDouble() * 10 - 5, 15 + random.nextDouble() * 25,
                random.nextDouble() * 10 - 5), org.bukkit.entity.EnderPearl.class));
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> rain.forEach(org.bukkit.entity.Entity::remove), 100L);
        new BukkitRunnable() {
            private int y = ground.getBlockY() - 1;
            @Override public void run() {
                if (y < world.getMinHeight()) { cancel(); return; }
                for (int[] o : new int[][]{{0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                    Location at = new Location(world, ground.getX() + o[0], y, ground.getZ() + o[1]);
                    if (loaded(at)) spawn(at, player, strike, 0);
                }
                y -= 3;
            }
        }.runTaskTimer(plugin, 40L, 2L);
    }

    private static Location ground(Location start) {
        Location at = start.clone();
        while (at.getY() > at.getWorld().getMinHeight() && at.getBlock().getType().isAir()) at.subtract(0, 1, 0);
        return at.add(0, 1, 0);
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
            wolf.getEquipment().setItem(org.bukkit.inventory.EquipmentSlot.BODY, new ItemStack(Material.WOLF_ARMOR));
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
        for (int i = 0; i < 250; i++) {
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

    /** Warden Cannon: 50 Warden lơ lửng trên mục tiêu rồi văng ra, nổi giận với mọi người trừ người bắn. */
    void warden(Player caster, Location target) {
        Location top = target.clone().add(0, 15, 0);
        if (!loaded(top)) return;
        beam(target, 15);
        List<org.bukkit.entity.Warden> wardens = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            org.bukkit.entity.Warden warden = top.getWorld().spawn(top, org.bukkit.entity.Warden.class);
            warden.setGravity(false);
            warden.setInvulnerable(true);
            wardens.add(warden);
        }
        Random random = new Random();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (org.bukkit.entity.Warden warden : wardens) {
                double angle = random.nextDouble() * Math.PI * 2, power = 0.3 + random.nextDouble() * 1.2;
                warden.setGravity(true);
                warden.setVelocity(new Vector(Math.cos(angle) * power, 0.4, Math.sin(angle) * power));
            }
        }, 30L);
        new BukkitRunnable() {
            private int runs;
            @Override public void run() {
                if (++runs > 30) { cancel(); return; }
                for (org.bukkit.entity.Warden warden : wardens) {
                    if (!warden.isValid()) continue;
                    if (runs == 3) warden.setInvulnerable(false); // đã chạm đất
                    warden.clearAnger(caster);
                    Player prey = nearest(warden.getLocation(), caster, 48);
                    if (prey != null) warden.setAnger(prey, 150);
                }
            }
        }.runTaskTimer(plugin, 40L, 40L);
    }

    /** Pearl Puller, lần kéo đầu: ghi lại mọi người trong chunk của người cầm. */
    List<UUID> chunkPlayers(Player caster) {
        org.bukkit.Chunk here = caster.getLocation().getChunk();
        return here.getWorld().getPlayers().stream()
            .filter(p -> !p.equals(caster) && !p.isDead() && p.getLocation().getChunk().equals(here))
            .map(Player::getUniqueId).toList();
    }

    /** Lần kéo thứ hai: mỗi người bị ghi có một ngọc Ender rơi xuống chỗ người bắn để kéo họ tới. */
    void pearls(Player caster, List<UUID> marked) {
        Random random = new Random();
        Location base = caster.getLocation();
        int cx = base.getBlockX() >> 4, cz = base.getBlockZ() >> 4;
        for (UUID id : marked) {
            Player victim = plugin.getServer().getPlayer(id);
            if (victim == null || !victim.getWorld().equals(base.getWorld())) continue;
            Location at = new Location(base.getWorld(), (cx << 4) + 1 + random.nextDouble() * 14, base.getY() + 20,
                (cz << 4) + 1 + random.nextDouble() * 14);
            org.bukkit.entity.EnderPearl pearl = base.getWorld().spawn(at, org.bukkit.entity.EnderPearl.class);
            pearl.setShooter(victim);
        }
    }

    void setStasis(Player player, Location at) { stasis.put(player.getUniqueId(), at); }

    /** Totem nhìn như thường; khi nổ sẽ đưa người cầm tới tọa độ đã đặt. */
    ItemStack totem(Location at) {
        ItemStack item = new ItemStack(Material.TOTEM_OF_UNDYING);
        var meta = item.getItemMeta();
        meta.displayName(net.kyori.adventure.text.Component.text("Totem stasis"));
        meta.getPersistentDataContainer().set(totemKey, PersistentDataType.STRING,
            at.getWorld().getName() + ";" + at.getX() + ";" + at.getY() + ";" + at.getZ());
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFatalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (player.getHealth() + player.getAbsorptionAmount() - event.getFinalDamage() > 0) return;
        ItemStack held = player.getInventory().getItemInOffHand();
        if (held.getType() != Material.TOTEM_OF_UNDYING) held = player.getInventory().getItemInMainHand();
        if (held.getType() != Material.TOTEM_OF_UNDYING || !held.hasItemMeta()) return;
        String stored = held.getItemMeta().getPersistentDataContainer().get(totemKey, PersistentDataType.STRING);
        if (stored == null) return;
        String[] part = stored.split(";");
        World world = plugin.getServer().getWorld(part[0]);
        Location at = new Location(world == null ? player.getWorld() : world,
            Double.parseDouble(part[1]), Double.parseDouble(part[2]), Double.parseDouble(part[3]));
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            player.teleport(at);
            at.getWorld().playSound(at, Sound.ENTITY_PLAYER_TELEPORT, 1f, 1f);
        }, 1L);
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
