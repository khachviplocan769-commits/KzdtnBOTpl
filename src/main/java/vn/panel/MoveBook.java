package vn.panel;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Ghi động tác của người chơi (đi, nhìn, vung tay, ngồi, món đang cầm) để bot dùng lại; lưu ở moves.yml. */
final class MoveBook implements Listener {
    /** Một tick đã ghi; vị trí và hướng tính theo chỗ đứng, hướng nhìn lúc bắt đầu. */
    record Frame(double x, double y, double z, float yaw, float pitch, boolean swing, boolean sneak, Material held) { }

    private static final int MAX_TICKS = 600;

    private static final class Session {
        final String name;
        final Location start;
        final List<Frame> frames = new ArrayList<>();
        Session(String name, Location start) { this.name = name; this.start = start; }
    }

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<UUID, Session> recording = new HashMap<>();
    private final Set<UUID> swung = new HashSet<>();

    MoveBook(JavaPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "moves.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    String start(Player player, String requested) {
        UUID id = player.getUniqueId();
        String name = requested.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (name.isEmpty()) {
            int number = 1;
            while (names(id).contains("move" + number)) number++;
            name = "move" + number;
        }
        Session session = new Session(name, player.getLocation().clone());
        recording.put(id, session);
        swung.remove(id);
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (recording.get(id) != session) { task.cancel(); return; }
            Location now = player.getLocation();
            if (!player.isOnline() || !now.getWorld().equals(session.start.getWorld())
                    || session.frames.size() >= MAX_TICKS) {
                String result = stop(player);
                if (player.isOnline()) player.sendMessage(result);
                task.cancel();
                return;
            }
            Vector offset = now.toVector().subtract(session.start.toVector())
                .rotateAroundY(Math.toRadians(session.start.getYaw()));
            session.frames.add(new Frame(offset.getX(), offset.getY(), offset.getZ(),
                now.getYaw() - session.start.getYaw(), now.getPitch(), swung.remove(id), player.isSneaking(),
                player.getInventory().getItemInMainHand().getType()));
        }, 1L, 1L);
        return "Đang ghi động tác '" + name + "' (tối đa 30 giây). Gõ /kz record stop để dừng.";
    }

    String stop(Player player) {
        Session session = recording.remove(player.getUniqueId());
        if (session == null) return "Bạn chưa ghi động tác nào.";
        if (session.frames.size() < 2) return "Động tác quá ngắn, chưa lưu.";
        add(player.getUniqueId(), session.name, session.frames);
        return "Đã lưu '" + session.name + "' (" + session.frames.size() + " tick).";
    }

    void add(UUID owner, String name, List<Frame> frames) {
        data.set(owner + "." + name, frames.stream().map(f -> String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.1f,%.1f,%b,%b,%s",
            f.x(), f.y(), f.z(), f.yaw(), f.pitch(), f.swing(), f.sneak(), f.held().name())).toList());
        save();
    }

    List<String> names(UUID owner) {
        var section = data.getConfigurationSection(owner.toString());
        return section == null ? List.of() : new ArrayList<>(section.getKeys(false));
    }

    List<Frame> get(UUID owner, String name) {
        List<Frame> frames = new ArrayList<>();
        for (String line : data.getStringList(owner + "." + name)) {
            String[] part = line.split(",");
            if (part.length != 8) continue;
            Material held = Material.getMaterial(part[7]);
            try {
                frames.add(new Frame(Double.parseDouble(part[0]), Double.parseDouble(part[1]), Double.parseDouble(part[2]),
                    Float.parseFloat(part[3]), Float.parseFloat(part[4]), Boolean.parseBoolean(part[5]),
                    Boolean.parseBoolean(part[6]), held == null ? Material.AIR : held));
            } catch (NumberFormatException ignored) { }
        }
        return frames;
    }

    boolean delete(UUID owner, String name) {
        if (!names(owner).contains(name)) return false;
        data.set(owner + "." + name, null);
        save();
        return true;
    }

    private void save() {
        try { data.save(file); }
        catch (IOException ex) { plugin.getLogger().warning("Không lưu được moves.yml: " + ex.getMessage()); }
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent event) {
        if (recording.containsKey(event.getPlayer().getUniqueId())) swung.add(event.getPlayer().getUniqueId());
    }
}
