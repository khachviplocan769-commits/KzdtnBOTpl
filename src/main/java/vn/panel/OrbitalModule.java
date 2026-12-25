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

/** Orbital Nuke (mưa TNT nhiều vòng) và Orbital Stab (khoan thẳng xuống), kèm hoàn tác hố nổ. */
final class OrbitalModule implements Listener {
    private static final int HISTORY = 10;

    private final ServerPanel plugin;
    private final NamespacedKey strikeKey;
    /** Khối đã mất của từng đợt bắn, đợt mới nhất nằm cuối. */
    private final LinkedHashMap<Integer, Map<Block, BlockData>> craters = new LinkedHashMap<>();
    private int nextStrike;

    OrbitalModule(ServerPanel plugin) {
        this.plugin = plugin;
        strikeKey = new NamespacedKey(plugin, "orbital_strike");
    }

    Location target(Player player) {
        int range = Math.max(32, Math.min(256, plugin.getConfig().getInt("unstable.orbitals.range", 200)));
        Block block = player.getTargetBlockExact(range);
        return block == null
            ? player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(32))
            : block.getLocation().add(0.5, 1.0, 0.5);
    }

    void nuke(Player player, Location target, List<Vector> offsets, int perTick) {
        int strike = newStrike();
        int height = Math.max(10, Math.min(120, plugin.getConfig().getInt("unstable.orbitals.height", 50)));
        int fuse = fallTicks(height) + 1;
        beam(target, height);
        boolean animated = plugin.getConfig().getBoolean("unstable.orbitals.animated", true);
        // Kiểu animated: TNT treo trên tâm rồi cùng bung ra thành hình, rơi và nổ đồng loạt.
        int hover = animated ? 30 : 0;
        double reach = (1 - Math.pow(0.98, fuse)) / 0.02; // quãng ngang đi được trên mỗi đơn vị vận tốc
        new BukkitRunnable() {
            private int index;
            @Override public void run() {
                for (int spawned = 0; index < offsets.size() && spawned < perTick; spawned++) {
                    Vector offset = offsets.get(index++);
                    Location at = target.clone().add(0, height, 0);
                    if (!animated) at.add(offset);
                    if (!loaded(at)) continue;
                    TNTPrimed tnt = spawn(at, player, strike, fuse + hover);
                    if (!animated) continue;
                    tnt.setGravity(false);
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (!tnt.isValid()) return;
                        tnt.setGravity(true);
                        tnt.setVelocity(new Vector(offset.getX() / reach, 0, offset.getZ() / reach));
                    }, hover);
                }
                if (index >= offsets.size()) cancel();
            }
        }.runTaskTimer(plugin, delay(), 1L);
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

    /** Xuyên tức thì từ mục tiêu xuống đáy thế giới; obsidian và khối siêu cứng chặn lại. */
    void stab(Player player, Location target) {
        int strike = newStrike();
        World world = target.getWorld();
        beam(target, 50);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (int y = target.getBlockY() - 1; y >= world.getMinHeight(); y -= 2) {
                Location at = new Location(world, target.getBlockX() + 0.5, y, target.getBlockZ() + 0.5);
                if (!loaded(at) || blocked(at)) break;
                spawn(at, player, strike, 1).setGravity(false);
            }
        }, delay());
    }

    private boolean blocked(Location at) {
        for (int up = 0; up <= 1; up++) {
            if (at.getBlockY() + up >= at.getWorld().getMaxHeight()) continue;
            if (at.getBlock().getRelative(0, up, 0).getType().getBlastResistance() >= 1000f) return true;
        }
        return false;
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
