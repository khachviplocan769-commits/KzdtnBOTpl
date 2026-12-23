package vn.panel;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.io.File;
import java.io.IOException;
import java.util.*;

final class SmpModule implements Listener {
    private final ServerPanel plugin;
    private final File file;
    private final YamlConfiguration data;

    SmpModule(ServerPanel plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    int get(UUID id, String key, int def) { return data.getInt(id + "." + key, def); }

    private void set(UUID id, String key, int value) {
        data.set(id + "." + key, value);
        try { data.save(file); }
        catch (IOException e) { plugin.getLogger().severe("Không lưu được data.yml: " + e.getMessage()); }
    }

    void setup(Player p) {
        UUID id = p.getUniqueId();
        if (plugin.on(ServerPanel.Feature.RANKED) && get(id, "rank", 0) == 0) {
            Set<Integer> used = new HashSet<>();
            for (String k : data.getKeys(false)) used.add(data.getInt(k + ".rank"));
            for (int r = 1; r <= 20; r++) {
                if (!used.contains(r)) { set(id, "rank", r); break; }
            }
        }
        int rank = get(id, "rank", 0);
        modifier(p, Attribute.ATTACK_DAMAGE, "strength",
            plugin.on(ServerPanel.Feature.STRENGTH) ? get(id, "strength", 0) : 0);
        modifier(p, Attribute.MAX_HEALTH, "lifesteal",
            plugin.on(ServerPanel.Feature.LIFESTEAL) ? (get(id, "hearts", 10) - 10) * 2 : 0);
        modifier(p, Attribute.MAX_HEALTH, "ranked",
            plugin.on(ServerPanel.Feature.RANKED) && rank > 0 ? 21 - rank : 0);
    }

    private void modifier(Player p, Attribute attribute, String name, double amount) {
        var inst = p.getAttribute(attribute);
        if (inst == null) return;
        NamespacedKey key = new NamespacedKey(plugin, name);
        inst.removeModifier(key);
        if (amount != 0) inst.addModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_NUMBER));
    }

    void revive(Player t) {
        set(t.getUniqueId(), "hearts", 3);
        setup(t);
        t.setGameMode(GameMode.SURVIVAL);
        t.teleport(t.getWorld().getSpawnLocation());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { setup(e.getPlayer()); }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (plugin.on(ServerPanel.Feature.LIFESTEAL) && get(p.getUniqueId(), "hearts", 10) <= 0) {
                p.setGameMode(GameMode.SPECTATOR);
            }
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getPlayer(), killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        UUID v = victim.getUniqueId(), k = killer.getUniqueId();
        if (plugin.on(ServerPanel.Feature.STRENGTH)) {
            set(v, "strength", Math.max(-3, get(v, "strength", 0) - 1));
            set(k, "strength", Math.min(5, get(k, "strength", 0) + 1));
        }
        if (plugin.on(ServerPanel.Feature.LIFESTEAL) && get(v, "hearts", 10) > 0) {
            set(v, "hearts", get(v, "hearts", 10) - 1);
            set(k, "hearts", Math.min(20, get(k, "hearts", 10) + 1));
        }
        if (plugin.on(ServerPanel.Feature.RANKED)) {
            int vr = get(v, "rank", 0), kr = get(k, "rank", 0);
            if (vr > 0 && (kr == 0 || vr < kr)) { set(k, "rank", vr); set(v, "rank", kr); }
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> { setup(killer); setup(victim); });
    }
}
