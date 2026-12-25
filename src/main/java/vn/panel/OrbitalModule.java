package vn.panel;

import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Cần orbital: /orbital nuke|stab, chuột phải để bắn vào khối đang nhìn. */
final class OrbitalModule implements CommandExecutor, Listener {
    private final NamespacedKey key;

    OrbitalModule(JavaPlugin plugin) {
        key = new NamespacedKey(plugin, "orbital");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.hasPermission("panel.admin")) return true;
        String type = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (!List.of("nuke", "stab").contains(type)) return false;
        ItemStack rod = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = rod.getItemMeta();
        meta.displayName(Component.text("Orbital " + type.toUpperCase(Locale.ROOT)));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type);
        rod.setItemMeta(meta);
        p.getInventory().addItem(rod);
        return true;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta()) return;
        String type = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (type == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.hasPermission("panel.admin")) return;
        Block target = p.getTargetBlockExact(200, FluidCollisionMode.NEVER);
        if (target == null) {
            p.sendMessage("Hãy nhìn vào một khối (tối đa 200 ô).");
            return;
        }
        item.setAmount(item.getAmount() - 1); // dùng một lần
        if (type.equals("nuke")) nuke(target.getLocation().add(0.5, 1, 0.5));
        else stab(target);
    }

    private void nuke(Location center) {
        World w = center.getWorld();
        tnt(center.clone().add(0, 30, 0));
        for (int ring = 1; ring <= 5; ring++) {
            int radius = ring * 4;
            int count = ring * 10;
            for (int i = 0; i < count; i++) {
                double a = Math.PI * 2 * i / count;
                tnt(center.clone().add(Math.cos(a) * radius, 30, Math.sin(a) * radius));
            }
        }
        w.playSound(center, Sound.ENTITY_TNT_PRIMED, 4f, 0.6f);
    }

    private void tnt(Location at) {
        at.getWorld().spawn(at, TNTPrimed.class, t -> t.setFuseTicks(70));
    }

    private void stab(Block target) {
        World w = target.getWorld();
        for (int y = target.getY(); y >= w.getMinHeight(); y--) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block b = w.getBlockAt(target.getX() + dx, y, target.getZ() + dz);
                    if (b.getType() != Material.BEDROCK && !b.getType().isAir()) b.setType(Material.AIR, false);
                }
            }
            if (y % 8 == 0) {
                w.spawnParticle(Particle.EXPLOSION_EMITTER, target.getX() + 0.5, y, target.getZ() + 0.5, 1);
            }
        }
        Location top = target.getLocation().add(0.5, 1, 0.5);
        w.createExplosion(top, 6f, false, true);
    }
}
