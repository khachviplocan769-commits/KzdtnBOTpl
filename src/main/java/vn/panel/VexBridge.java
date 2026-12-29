package vn.panel;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Field;
import java.util.*;

/** Đọc team và bot của VexBot lúc chạy (không cần jar VexBot khi biên dịch), để tù và điều khiển được chúng. */
final class VexBridge {
    private static final Map<String, Boolean> ARMORED = new HashMap<>();
    private static final Map<UUID, ItemStack[]> STASH = new HashMap<>();
    private static final Map<String, String> MODES = new HashMap<>();

    private static Class<?> load(String name) throws ReflectiveOperationException {
        Plugin vex = Bukkit.getPluginManager().getPlugin("VexBot");
        if (vex == null) throw new ClassNotFoundException("VexBot");
        return Class.forName(name, true, vex.getClass().getClassLoader());
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object team(String name) throws ReflectiveOperationException {
        return load("vexbot.team.TeamManager").getMethod("get", String.class).invoke(null, name);
    }

    /** Team VexBot mà người chơi đang ở, hoặc null. */
    static String teamOf(String player) {
        try {
            var names = (Collection<?>) load("vexbot.team.TeamManager").getMethod("teamNames").invoke(null);
            for (Object name : names) {
                Object team = team((String) name);
                if (team != null && ((Collection<?>) field(team, "playerNames")).stream()
                        .anyMatch(member -> String.valueOf(member).equalsIgnoreCase(player))) return (String) name;
            }
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
        return null;
    }

    /** Thêm người chơi vào team VexBot (lệnh teamjoin của VexBot chỉ nhận bot). */
    static void addPlayer(String team, String player) {
        try {
            load("vexbot.team.TeamManager").getMethod("addPlayerToTeam", String.class, String.class)
                .invoke(null, team, player);
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    static void removePlayer(String team, String player) {
        try {
            load("vexbot.team.TeamManager").getMethod("removePlayerFromTeam", String.class, String.class)
                .invoke(null, team, player);
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    static void addBot(String team, String bot) {
        try {
            load("vexbot.team.TeamManager").getMethod("addBotsToTeam", String.class, Collection.class)
                .invoke(null, team, List.of(bot));
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    static void deleteTeam(String team) {
        try {
            load("vexbot.team.TeamManager").getMethod("delete", String.class).invoke(null, team);
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    private static Object api(String method, String name) throws ReflectiveOperationException {
        Object server = ((CraftServer) Bukkit.getServer()).getServer();
        var found = Arrays.stream(load("vexbot.api.VexBotApi").getMethods())
            .filter(m -> m.getName().equals(method)).findFirst().orElseThrow(NoSuchMethodException::new);
        return found.invoke(null, server, name);
    }

    /** Bot VexBot theo tên, hoặc null nếu chưa ra hay đã mất. */
    static Player bot(String name) {
        try {
            Object handle = api("resolveBot", name);
            return handle == null ? null : (Player) handle.getClass().getMethod("getBukkitEntity").invoke(handle);
        } catch (ReflectiveOperationException ex) {
            warn(ex);
            return null;
        }
    }

    static void despawn(String name) {
        try {
            if (bot(name) != null) api("despawnBot", name);
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    static void randomGear(Player bot) {
        try {
            load("vexbot.api.VexBotApi").getMethod("giveRandomGear", net.minecraft.server.level.ServerPlayer.class)
                .invoke(null, ((CraftPlayer) bot).getHandle());
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
    }

    /** Chạy lệnh VexBot dưới quyền server, trong một thế giới nhất định. */
    static void runIn(World world, String line, boolean quiet) {
        var server = ((CraftServer) Bukkit.getServer()).getServer();
        var source = server.createCommandSourceStack().withLevel(((CraftWorld) world).getHandle());
        if (quiet) source = source.withSuppressedOutput();
        server.getCommands().performPrefixedCommand(source, modern("vexbot " + line));
    }

    static List<Player> teamBots(String name) {
        List<Player> found = new ArrayList<>();
        try {
            Object team = team(name);
            if (team == null) return found;
            Object server = Bukkit.getServer().getClass().getMethod("getServer").invoke(Bukkit.getServer());
            var resolve = Arrays.stream(load("vexbot.api.VexBotApi").getMethods())
                .filter(m -> m.getName().equals("resolveBot")).findFirst().orElseThrow(NoSuchMethodException::new);
            for (Object bot : new ArrayList<>((Collection<?>) field(team, "botNames"))) {
                Object handle = resolve.invoke(null, server, String.valueOf(bot));
                if (handle != null) found.add((Player) handle.getClass().getMethod("getBukkitEntity").invoke(handle));
            }
        } catch (ReflectiveOperationException ex) {
            warn(ex);
        }
        return found;
    }

    private static void warn(Exception ex) {
        JavaPlugin.getProvidingPlugin(VexBridge.class).getLogger().warning("Không đọc được VexBot: " + ex);
    }

    /**
     * Gửi lệnh VexBot qua bộ lệnh của server, giống như gõ tay.
     * Bukkit dispatchCommand/performCommand báo "Incorrect argument" với một số lệnh của VexBot.
     */
    static void run(CommandSender sender, String line) {
        var server = ((CraftServer) Bukkit.getServer()).getServer();
        var source = sender instanceof Player p
            ? ((CraftPlayer) p).getHandle().createCommandSourceStack()
            : server.createCommandSourceStack();
        server.getCommands().performPrefixedCommand(source, modern("vexbot " + line));
    }

    /**
     * Kiểu cũ "teamfollow red stop" chỉ được VexBot đổi sang "team red follow stop" khi gõ tay,
     * nên lệnh do plugin gửi phải tự đổi trước.
     */
    private static String modern(String command) {
        try {
            Object rewritten = load("vexbot.command.LegacyCommands").getMethod("rewrite", String.class)
                .invoke(null, command);
            return rewritten == null ? command : (String) rewritten;
        } catch (ReflectiveOperationException ex) {
            return command; // bản VexBot cũ hơn dùng thẳng cú pháp cũ
        }
    }

    private static void command(String line) { run(Bukkit.getConsoleSender(), line); }

    /** Lần 1: mặc giáp và nhận buff. Lần 2: cởi giáp, tàng hình và thôi đánh. */
    static int horn(String team) {
        List<Player> members = teamBots(team);
        if (members.isEmpty()) return 0;
        boolean armored = !ARMORED.getOrDefault(team, false);
        ARMORED.put(team, armored);
        if (armored) {
            command("teamtargets " + team + " mode " + MODES.getOrDefault(team, "all"));
        } else {
            try {
                String mode = String.valueOf(field(team(team), "mode")).toLowerCase(Locale.ROOT);
                if (mode.contains("team")) mode = "teams";
                else if (mode.contains("specific")) mode = "specific";
                else if (mode.contains("all")) mode = "all";
                else mode = "none";
                MODES.put(team, mode);
            } catch (ReflectiveOperationException ex) {
                warn(ex);
            }
            command("teamfollow " + team + " stop");
            command("teamtargets " + team + " mode none");
        }
        for (Player bot : members) dress(bot, armored);
        return members.size();
    }

    private static void dress(Player bot, boolean armored) {
        var inventory = bot.getInventory();
        if (armored) {
            bot.removePotionEffect(PotionEffectType.INVISIBILITY);
            ItemStack[] stored = STASH.remove(bot.getUniqueId());
            ItemStack[] worn = inventory.getArmorContents();
            Material[] spare = {Material.NETHERITE_BOOTS, Material.NETHERITE_LEGGINGS,
                Material.NETHERITE_CHESTPLATE, Material.NETHERITE_HELMET};
            for (int i = 0; i < worn.length; i++) {
                if (worn[i] != null && !worn[i].getType().isAir()) continue;
                worn[i] = stored != null && stored[i] != null ? stored[i] : new ItemStack(spare[i]);
            }
            inventory.setArmorContents(worn);
            bot.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 90 * 20, 0));
            bot.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 90 * 20, 0));
            bot.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 90 * 20, 0));
        } else {
            // cất hẳn giáp đi để VexBot không tự mặc lại
            STASH.put(bot.getUniqueId(), inventory.getArmorContents().clone());
            inventory.setArmorContents(new ItemStack[4]);
            bot.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 180 * 20, 0));
        }
        bot.getWorld().spawnParticle(Particle.CLOUD, bot.getLocation().add(0, 1, 0), 20, 0.3, 0.5, 0.3, 0.02);
    }

    static boolean armored(String team) { return ARMORED.getOrDefault(team, false); }
}
