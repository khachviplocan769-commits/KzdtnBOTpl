package vn.panel;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

/** Cần câu đặc biệt: quăng cần tới chỗ cần đánh rồi giật. Chỉ admin dùng được. */
final class ToolModule implements Listener {

    enum Tool {
        NUKE("Cần Orbital Nuke", "Mưa TNT vòng tròn"),
        STAB("Cần Orbital Stab", "Khoan thẳng một cột sâu"),
        WIND("Cần Wind Orbital", "Thổi mọi thứ lên trời"),
        WARDEN("Cần Gọi Warden", "Gọi 3 warden"),
        VOID("Cần Mafia", "Móc trúng ai, người đó rơi xuống void"),
        STASIS("Cần Stasis", "Shift + giật: lưu chỗ đứng. Giật: quay về");

        final String title, info;
        Tool(String t, String i) { title = t; info = i; }
    }

    private final JavaPlugin plugin;
    private final NamespacedKey key;
    private final Map<UUID, Location> stasis = new HashMap<>();
    private final Map<UUID, Long> lastUse = new HashMap<>();

    ToolModule(JavaPlugin plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "tool");
    }

    void give(Player p, Tool tool) {
        ItemStack rod = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = rod.getItemMeta();
        meta.displayName(Component.text(tool.title));
        meta.lore(List.of(Component.text(tool.info)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, tool.name());
        rod.setItemMeta(meta);
        p.getInventory().addItem(rod);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        var state = e.getState();
        if (state == PlayerFishEvent.State.FISHING || state == PlayerFishEvent.State.BITE
                || state == PlayerFishEvent.State.LURED || e.getHand() == null) return;
        ItemStack item = p.getInventory().getItem(e.getHand());
        if (item == null || !item.hasItemMeta()) return;
        String id = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null || !p.hasPermission("panel.admin")) return;
        Tool tool = Tool.valueOf(id);
        long now = System.currentTimeMillis();
        if (now - lastUse.getOrDefault(p.getUniqueId(), 0L) < 1500) return;
        lastUse.put(p.getUniqueId(), now);

        Location target = e.getHook().getLocation();
        World world = target.getWorld();
        switch (tool) {
            case NUKE -> {
                for (int ring = 0; ring <= 4; ring++) {
                    int points = ring == 0 ? 1 : ring * 10;
                    for (int i = 0; i < points; i++) {
                        double angle = 2 * Math.PI * i / points;
                        tnt(target.clone().add(Math.cos(angle) * ring * 4, 30, Math.sin(angle) * ring * 4), 50, true);
                    }
                }
            }
            case STAB -> {
                for (double y = target.getY(); y > world.getMinHeight(); y -= 3) {
                    Location at = target.clone();
                    at.setY(y);
                    tnt(at, 20, false);
                }
            }
            case WIND -> {
                for (Entity entity : world.getNearbyEntities(target, 8, 8, 8)) {
                    if (entity instanceof LivingEntity) entity.setVelocity(entity.getVelocity().setY(4));
                }
                world.spawnParticle(Particle.GUST_EMITTER_LARGE, target, 3);
                world.playSound(target, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 2f, 1f);
            }
            case WARDEN -> {
                for (int i = 0; i < 3; i++) world.spawn(target.clone().add(i - 1, 1, 0), Warden.class);
            }
            case VOID -> {
                if (e.getCaught() instanceof LivingEntity victim) {
                    Location below = victim.getLocation();
                    below.setY(victim.getWorld().getMinHeight() - 10);
                    victim.teleport(below);
                }
            }
            case STASIS -> {
                if (p.isSneaking()) {
                    stasis.put(p.getUniqueId(), p.getLocation());
                    p.sendActionBar(Component.text("Đã lưu vị trí"));
                } else if (stasis.containsKey(p.getUniqueId())) {
                    p.teleport(stasis.get(p.getUniqueId()));
                }
            }
        }
    }

    private void tnt(Location at, int fuse, boolean gravity) {
        at.getWorld().spawn(at, TNTPrimed.class, t -> {
            t.setFuseTicks(fuse);
            t.setGravity(gravity);
            t.setVelocity(new org.bukkit.util.Vector());
            t.getPersistentDataContainer().set(key, PersistentDataType.STRING, "orbital");
        });
    }

    // bot.orbitalBreakBlocks: false thì chỉ gây sát thương, không phá map
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(key)
                && !plugin.getConfig().getBoolean("bot.orbitalBreakBlocks")) {
            e.blockList().clear();
        }
    }
}
