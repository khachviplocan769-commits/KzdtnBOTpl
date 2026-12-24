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
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.*;

final class BotModule implements Listener, CommandExecutor {

    private final JavaPlugin plugin;

    BotModule(JavaPlugin plugin) { this.plugin = plugin; }

    private Server getServer() { return plugin.getServer(); }

    enum Team {
        RED(NamedTextColor.RED, Color.RED, Material.RED_WOOL),
        BLUE(NamedTextColor.BLUE, Color.BLUE, Material.BLUE_WOOL),
        GREEN(NamedTextColor.GREEN, Color.LIME, Material.LIME_WOOL),
        YELLOW(NamedTextColor.YELLOW, Color.YELLOW, Material.YELLOW_WOOL);
        final NamedTextColor text; final Color dye; final Material wool;
        Team(NamedTextColor t, Color d, Material w) { text = t; dye = d; wool = w; }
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

    enum Gear {
        IRON(Material.IRON_SWORD), DIAMOND(Material.DIAMOND_SWORD), NETHERITE(Material.NETHERITE_SWORD);
        final Material sword;
        Gear(Material s) { sword = s; }
        Material armor(String part) { return Material.valueOf(name() + "_" + part); }
    }

    static final class Settings {
        int count = 3;
        Team botTeam = Team.BLUE;
        Level level = Level.PERFECT;
        Gear gear = Gear.DIAMOND;
        boolean follow = true;
        boolean bow = true;
        String kit = "";
    }

    static final class Bot {
        FakeBot fake; Player mob; UUID owner; Team team; Level level;
        int cooldown, apples, eating, shootDelay, guard, seen, draw, strafe = 1;
        UUID revenge;
        Vector push;
        UUID threat;
        boolean bow;
        Material sword;
        Gear gear;
        ItemStack head, shirt;
            }

    private static final int MAX_BOTS = 100;
    private boolean war;
    private ToolModule tools;
    private final Map<UUID, Bot> bots = new HashMap<>();
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, Settings> settings = new HashMap<>();
    private final Random random = new Random();
    private int serial;
    private boolean friendlyFire = false;
    // không có = bình thường, true = mặc giáp, false = cởi giáp và tàng hình
    private final Map<Team, Boolean> hornState = new HashMap<>();

    void enable() {
        tools = new ToolModule(plugin);
        getServer().getPluginManager().registerEvents(tools, plugin);
        getServer().getPluginManager().registerEvents(this, plugin);
        getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    void disable() {
        bots.values().forEach(b -> b.fake.remove());
        bots.clear();
    }

    private Team teamOf(Entity e) {
        Bot bot = bots.get(e.getUniqueId());
        if (bot != null) return bot.team;
        if (e instanceof Player) return teams.getOrDefault(e.getUniqueId(), Team.RED);
        return null;
    }

    private Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ---------- Bot ----------

    private void summon(Player owner, Settings s) {
        summonAt(owner.getLocation(), owner, s);
    }

    private void summonAt(Location center, Player owner, Settings s) {
        int amount = Math.min(s.count, MAX_BOTS - bots.size());
        for (int i = 0; i < amount; i++) {
            Location loc = center.clone().add(random.nextDouble() * 4 - 2, 0, random.nextDouble() * 4 - 2);
            if (!loc.getBlock().isPassable()) loc = center;
            Bot bot = new Bot();
            bot.owner = owner == null ? new UUID(0, 0) : owner.getUniqueId();
            bot.team = s.botTeam;
            bot.level = s.level;
            bot.apples = s.level.apples;
            bot.bow = s.bow && setting("useBows");
            bot.sword = s.gear.sword;
            bot.gear = s.gear;
            bot.fake = FakeBot.spawn("Bot" + (++serial) + "_" + s.botTeam.name().charAt(0), loc, owner);
            bot.mob = bot.fake.player();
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
            bot.mob.getInventory().setItem(9, new ItemStack(Material.ARROW, 64));
            ItemStack[] kit = loadKit(s.kit);
            if (kit != null) {
                bot.mob.getInventory().setContents(kit);
                Material held = bot.mob.getInventory().getItemInMainHand().getType();
                if (held != Material.AIR) bot.sword = held;
            }
            Boolean state = hornState.get(bot.team);
            if (state != null) applyHorn(bot, state);
        }
    }

    private Set<String> kitNames() {
        var section = plugin.getConfig().getConfigurationSection("kits");
        return section == null ? Set.of() : section.getKeys(false);
    }

    private ItemStack[] loadKit(String name) {
        List<?> list = name.isEmpty() ? null : plugin.getConfig().getList("kits." + name);
        if (list == null) return null;
        return list.stream().map(o -> o instanceof ItemStack i ? i : null).toArray(ItemStack[]::new);
    }

    private void saveKit(Player p, String name) {
        plugin.getConfig().set("kits." + name, Arrays.asList(p.getInventory().getContents()));
        plugin.saveConfig();
    }

    private String nextKit(String current) {
        List<String> names = new ArrayList<>(kitNames());
        int i = names.indexOf(current) + 1;
        return i < names.size() ? names.get(i) : "";
    }

    private void wear(Bot bot) {
        var eq = bot.mob.getEquipment();
        eq.setHelmet(new ItemStack(bot.gear.armor("HELMET")));
        eq.setChestplate(new ItemStack(bot.gear.armor("CHESTPLATE")));
        eq.setLeggings(new ItemStack(bot.gear.armor("LEGGINGS")));
        eq.setBoots(new ItemStack(bot.gear.armor("BOOTS")));
    }

    private boolean setting(String key) { return plugin.getConfig().getBoolean("bot." + key); }

    private double number(String key, double def) { return plugin.getConfig().getDouble("bot." + key, def); }

    private void delete(Bot bot) {
        if (bots.remove(bot.mob.getUniqueId()) != null) bot.fake.remove();
    }

    private LivingEntity findEnemy(Bot bot) {
        LivingEntity best = null;
        double range = war ? 128 : 32;
        double bestDist = range * range;
        for (LivingEntity e : bot.mob.getWorld().getLivingEntities()) {
            if (e.equals(bot.mob) || e.isDead()) continue;
            Team t = teamOf(e);
            boolean revenge = setting("revengeMode") && e.getUniqueId().equals(bot.revenge);
            if (t != null && t == bot.team) continue;
            if (!revenge && !(war && bots.containsKey(e.getUniqueId()))) {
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
        for (Bot bot : new ArrayList<>(bots.values())) {
            Player mob = bot.mob;
            if (mob.isDead()) continue;
            if (bot.push != null) { mob.setVelocity(bot.push); bot.push = null; }
            control(bot);
            bot.fake.doTick();
        }
    }

    private void control(Bot bot) {
        Player mob = bot.mob;
        bot.cooldown--;
        bot.shootDelay--;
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
            bot.seen = 0;
            Player owner = getServer().getPlayer(bot.owner);
            Settings s = settings.get(bot.owner);
            if (owner != null && s != null && s.follow && owner.getWorld().equals(mob.getWorld())
                    && owner.getLocation().distanceSquared(mob.getLocation()) > 16) {
                face(bot, owner);
                walk(bot, 1f, 0f, swim, true);
            } else {
                bot.fake.input(0, 0, swim, false);
            }
            return;
        }

        face(bot, enemy);
        double dist = mob.getLocation().distance(enemy.getLocation());
        if (++bot.seen < bot.level.reaction) { bot.fake.input(0, 0, swim, false); return; }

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
                face(bot, enemy);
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
        boolean crit = dist <= range && bot.cooldown == 6 && random.nextDouble() < bot.level.crit;
        float forward = dist > range - 0.8 ? 1f : 0f;
        // không chạy nước rút lúc đang rơi thì đòn đánh mới chí mạng được
        walk(bot, forward, side, swim || hop || (crit && mob.isOnGround()), dist > range);

        if (bot.cooldown <= 0 && mob.getEyeLocation().distance(enemy.getEyeLocation()) <= range + 0.5
                && mob.hasLineOfSight(enemy)) {
            mob.swingMainHand();
            if (random.nextDouble() >= bot.level.miss) mob.attack(enemy);
            bot.cooldown = bot.level.cooldown;
        }
    }

    private void walk(Bot bot, float forward, float side, boolean jump, boolean sprint) {
        bot.fake.input(forward, side, jump || (bot.fake.bumped() && forward > 0), sprint && forward > 0);
    }

    private void face(Bot bot, LivingEntity target) { face(bot, target, 0); }

    private void face(Bot bot, LivingEntity target, float turn) {
        Vector d = target.getEyeLocation().toVector().subtract(bot.mob.getEyeLocation().toVector());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())) + turn;
        float pitch = turn == 0 ? (float) -Math.toDegrees(Math.atan2(d.getY(), Math.hypot(d.getX(), d.getZ()))) : 0;
        bot.fake.look(yaw, pitch);
    }

    private void hold(Player mob, Material type) {
        if (mob.getEquipment().getItemInMainHand().getType() != type) {
            mob.getEquipment().setItemInMainHand(new ItemStack(type));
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

    // ---------- Tù và (goat horn) ----------

    private void applyHorn(Bot bot, boolean armored) {
        var eq = bot.mob.getEquipment();
        if (armored) {
            bot.mob.removePotionEffect(PotionEffectType.INVISIBILITY);
            wear(bot);
            if (!setting("usePotions")) return;
            throwPotion(bot, Color.RED,
                    new PotionEffect(PotionEffectType.STRENGTH, 90 * 20, 0),
                    new PotionEffect(PotionEffectType.SPEED, 90 * 20, 0),
                    new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 90 * 20, 0));
        } else {
            eq.setHelmet(null);
            eq.setChestplate(null);
            eq.setLeggings(null);
            eq.setBoots(null);
            if (setting("usePotions")) throwPotion(bot, Color.GRAY,
                    new PotionEffect(PotionEffectType.INVISIBILITY, 180 * 20, 0));
        }
    }

    private void throwPotion(Bot bot, Color color, PotionEffect... effects) {
        ItemStack item = new ItemStack(Material.SPLASH_POTION);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setColor(color);
        for (PotionEffect effect : effects) meta.addCustomEffect(effect, true);
        item.setItemMeta(meta);
        bot.mob.swingMainHand();
        bot.mob.launchProjectile(SplashPotion.class, new Vector(0, -0.5, 0), p -> p.setItem(item));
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
        if (a != null && a == b && !friendlyFire) { e.setCancelled(true); return; }
        Bot victim = bots.get(e.getEntity().getUniqueId());
        if (victim == null) return;
        victim.revenge = attacker.getUniqueId();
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
        if (e.getPlayer().getName().matches("Bot\\d+_[RBGY]")) e.joinMessage(null);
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
        if (command.getName().equalsIgnoreCase("kbot")) return botCommand(sender, args);
        if (!(sender instanceof Player p)) return true;
        if (command.getName().equalsIgnoreCase("team")) {
            if (args.length != 1) return false;
            try {
                Team t = Team.valueOf(args[0].toUpperCase(Locale.ROOT));
                teams.put(p.getUniqueId(), t);
                p.sendMessage(text("Bạn đã vào đội " + t, t.text));
            } catch (IllegalArgumentException ex) {
                return false;
            }
            return true;
        }
        return true;
    }

    private boolean botCommand(CommandSender sender, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("spawn")) {
            Settings s = new Settings();
            try {
                if (args.length > 1) s.count = Math.max(1, Math.min(10, Integer.parseInt(args[1])));
                if (args.length > 2) s.botTeam = Team.valueOf(args[2].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return false;
            }
            if (sender instanceof Player p) summonAt(p.getLocation(), p, s);
            else summonAt(getServer().getWorlds().get(0).getSpawnLocation(), null, s);
            sender.sendMessage("Đang có " + bots.size() + " bot");
        } else if (args.length == 1 && args[0].equalsIgnoreCase("war")) {
            war = !war;
            sender.sendMessage("Đại chiến bot: " + (war ? "BẬT" : "TẮT"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("army")) {
            Settings s = new Settings();
            try {
                s.count = Math.max(1, Math.min(MAX_BOTS, Integer.parseInt(args[1])));
                s.botTeam = Team.valueOf(args[2].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return false;
            }
            if (!(sender instanceof Player p)) return false;
            summonAt(p.getLocation(), p, s);
            sender.sendMessage("Đang có " + bots.size() + " bot");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("kit") && args[2].matches("\\w+")) {
            if (!(sender instanceof Player p)) return false;
            if (args[1].equalsIgnoreCase("save")) {
                saveKit(p, args[2]);
                p.sendMessage("Đã lưu kit " + args[2]);
            } else if (args[1].equalsIgnoreCase("load")) {
                ItemStack[] kit = loadKit(args[2]);
                if (kit == null) p.sendMessage("Không có kit này");
                else p.getInventory().setContents(kit);
            } else return false;
        } else if (args.length == 1 && (args[0].equalsIgnoreCase("clear") || args[0].equalsIgnoreCase("kill"))) {
            new ArrayList<>(bots.values()).forEach(this::delete);
            sender.sendMessage("Đã xóa bot");
        } else if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
            sender.sendMessage("Số bot: " + bots.size());
            bots.values().forEach(b -> {
                Location l = b.mob.getLocation();
                sender.sendMessage(String.format("%s hp=%.1f pos=%.1f,%.1f,%.1f",
                        b.mob.getName(), b.mob.getHealth(), l.getX(), l.getY(), l.getZ()));
            });
        } else {
            return false;
        }
        return true;
    }

    record Entry(String label, String info, Runnable click) {}

    List<Entry> entries(Player p) {
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings());
        Team mine = teamOf(p);
        List<Entry> list = new ArrayList<>(List.of(
            new Entry("Triệu hồi (" + bots.size() + "/" + MAX_BOTS + ")", "Gọi bot theo cài đặt bên dưới", () -> summon(p, s)),
            new Entry("Số bot: " + s.count, "1-10", () -> s.count = s.count % 10 + 1),
            new Entry("Đội bot: " + s.botTeam, "Bấm để đổi", () -> s.botTeam = next(s.botTeam)),
            new Entry("Đội của bạn: " + mine, "Bấm để đổi", () -> teams.put(p.getUniqueId(), next(mine))),
            new Entry("Độ khó: " + s.level, "Bấm để đổi", () -> s.level = next(s.level)),
            new Entry("Trang bị: " + s.gear, "Bấm để đổi", () -> s.gear = next(s.gear)),
            new Entry("Dùng cung: " + (s.bow ? "BẬT" : "TẮT"), "Bắn khi địch ở xa", () -> s.bow = !s.bow),
            new Entry("Đi theo: " + (s.follow ? "BẬT" : "TẮT"), "Khi không có địch", () -> s.follow = !s.follow),
            new Entry("Đánh đồng đội: " + (friendlyFire ? "BẬT" : "TẮT"), "Cả server", () -> friendlyFire = !friendlyFire),
            new Entry("Lấy tù và", "Ra lệnh cho bot cùng đội", () -> p.getInventory().addItem(new ItemStack(Material.GOAT_HORN))),
            new Entry("Xóa bot của bạn", "Xóa hết bot bạn gọi", () -> new ArrayList<>(bots.values()).stream()
                .filter(x -> x.owner.equals(p.getUniqueId()))
                .forEach(this::delete)),
            new Entry("Đại chiến: " + (war ? "BẬT" : "TẮT"), "Các đội bot lao vào nhau", () -> war = !war),
            new Entry("Đạo quân 50 bot", "Theo đội bot đang chọn", () -> {
                int old = s.count;
                s.count = 50;
                summon(p, s);
                s.count = old;
            }),
            new Entry("Kit bot: " + (s.kit.isEmpty() ? "mặc định" : s.kit), "Tạo kit: /kbot kit save <tên>", () -> s.kit = nextKit(s.kit))));
        for (ToolModule.Tool t : ToolModule.Tool.values()) {
            list.add(new Entry(t.title, t.info, () -> tools.give(p, t)));
        }
        return list;
    }

    String teamName(Player p) { return teamOf(p).name(); }

    private <E extends Enum<E>> E next(E v) {
        E[] all = v.getDeclaringClass().getEnumConstants();
        return all[(v.ordinal() + 1) % all.length];
    }
}
