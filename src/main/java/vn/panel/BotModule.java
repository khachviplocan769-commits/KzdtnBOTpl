package vn.panel;

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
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

    // cooldown: tick giữa 2 đòn; crit: tỉ lệ nhảy chém; apples: số táo vàng
    enum Level {
        EASY(20, 0.1, 0, 1.0), NORMAL(14, 0.3, 2, 1.15), HARD(12, 0.6, 4, 1.3);
        final int cooldown; final double crit; final int apples; final double speed;
        Level(int c, double cr, int a, double s) { cooldown = c; crit = cr; apples = a; speed = s; }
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
        Level level = Level.NORMAL;
        Gear gear = Gear.DIAMOND;
        boolean follow = true;
        boolean bow = true;
    }

    static final class Bot {
        Zombie mob; UUID owner; Team team; Level level;
        int cooldown, apples, eating, shootDelay, guard, strafe = 1;
        UUID threat;
        boolean bow;
        Material sword;
        Gear gear;
        ItemStack head, shirt;
        boolean crit;
    }

    static final class Menu implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    private static final int MAX_BOTS = 40;
    private final Map<UUID, Bot> bots = new HashMap<>();
    private final Map<UUID, Team> teams = new HashMap<>();
    private final Map<UUID, Settings> settings = new HashMap<>();
    private final Random random = new Random();
    private boolean friendlyFire = false;
    // không có = bình thường, true = mặc giáp, false = cởi giáp và tàng hình
    private final Map<Team, Boolean> hornState = new HashMap<>();

    void enable() {
        getServer().getPluginManager().registerEvents(this, plugin);
        getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 2L);
    }

    void disable() {
        bots.values().forEach(b -> b.mob.remove());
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
        int amount = Math.min(s.count, MAX_BOTS - bots.size());
        for (int i = 0; i < amount; i++) {
            Location loc = owner.getLocation().add(random.nextDouble() * 4 - 2, 0, random.nextDouble() * 4 - 2);
            if (!loc.getBlock().isPassable()) loc = owner.getLocation();
            Bot bot = new Bot();
            bot.owner = owner.getUniqueId();
            bot.team = s.botTeam;
            bot.level = s.level;
            bot.apples = s.level.apples;
            bot.bow = s.bow;
            bot.sword = s.gear.sword;
            int number = bots.size() + 1;
            bot.mob = owner.getWorld().spawn(loc, Zombie.class, z -> {
                z.setAdult();
                z.setShouldBurnInDay(false);
                z.setPersistent(false);
                z.setRemoveWhenFarAway(false);
                z.setCanPickupItems(false);
                z.customName(text("Bot " + number + " [" + s.botTeam + "]", s.botTeam.text));
                z.setCustomNameVisible(true);
                z.getAttribute(Attribute.ARMOR).setBaseValue(0);
                z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(20);
                z.setHealth(20);
                var eq = z.getEquipment();
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                SkullMeta skull = (SkullMeta) head.getItemMeta();
                skull.setOwningPlayer(owner);
                head.setItemMeta(skull);
                ItemStack chest = new ItemStack(Material.LEATHER_CHESTPLATE);
                LeatherArmorMeta dye = (LeatherArmorMeta) chest.getItemMeta();
                dye.setColor(s.botTeam.dye);
                chest.setItemMeta(dye);
                eq.setHelmet(head);
                eq.setChestplate(chest);
                eq.setItemInMainHand(new ItemStack(s.gear.sword));
            });
            Bukkit.getMobGoals().removeAllGoals(bot.mob);
            bot.gear = s.gear;
            bot.head = bot.mob.getEquipment().getHelmet();
            bot.shirt = bot.mob.getEquipment().getChestplate();
            bots.put(bot.mob.getUniqueId(), bot);
            Boolean state = hornState.get(bot.team);
            if (state != null) applyHorn(bot, state);
        }
    }

    private LivingEntity findEnemy(Bot bot) {
        LivingEntity best = null;
        double bestDist = 32 * 32;
        for (LivingEntity e : bot.mob.getWorld().getLivingEntities()) {
            Team t = teamOf(e);
            if (t == null || t == bot.team || e.isDead()) continue;
            if (e instanceof Player p && (p.getGameMode() == GameMode.CREATIVE
                    || p.getGameMode() == GameMode.SPECTATOR)) continue;
            double d = e.getLocation().distanceSquared(bot.mob.getLocation());
            if (d < bestDist) { bestDist = d; best = e; }
        }
        return best;
    }

    // chạy mỗi 2 tick
    private void tick() {
        for (Bot bot : new ArrayList<>(bots.values())) {
            Zombie mob = bot.mob;
            if (!mob.isValid()) continue;
            bot.cooldown -= 2;
            bot.shootDelay -= 2;
            if (mob.isInWater()) mob.setVelocity(mob.getVelocity().setY(0.15));

            if (bot.guard > 0) {
                bot.guard -= 2;
                if (bot.guard > 0) {
                    guard(bot);
                    continue;
                }
                mob.getEquipment().setItemInOffHand(null);
            }

            if (bot.eating > 0) {
                bot.eating -= 2;
                if (bot.eating <= 0) {
                    mob.setHealth(Math.min(20, mob.getHealth() + 10));
                    mob.getEquipment().setItemInOffHand(null);
                }
            } else if (mob.getHealth() < 8 && bot.apples > 0) {
                bot.apples--;
                bot.eating = 32;
                mob.getEquipment().setItemInOffHand(new ItemStack(Material.GOLDEN_APPLE));
            }

            LivingEntity enemy = findEnemy(bot);
            if (enemy == null) {
                Player owner = getServer().getPlayer(bot.owner);
                Settings s = settings.get(bot.owner);
                if (owner != null && s != null && s.follow && owner.getWorld().equals(mob.getWorld())
                        && owner.getLocation().distanceSquared(mob.getLocation()) > 16) {
                    mob.getPathfinder().moveTo(owner, 1.2);
                } else {
                    mob.getPathfinder().stopPathfinding();
                }
                continue;
            }

            mob.lookAt(enemy);
            double dist = mob.getLocation().distance(enemy.getLocation());
            Vector toEnemy = enemy.getLocation().toVector().subtract(mob.getLocation().toVector()).setY(0);
            if (toEnemy.lengthSquared() > 0.01) toEnemy.normalize();

            if (bot.eating > 0) { // lùi lại khi ăn táo
                mob.getPathfinder().moveTo(mob.getLocation().subtract(toEnemy.clone().multiply(5)), 1.2);
                continue;
            }
            if (bot.bow && dist > 8 && mob.hasLineOfSight(enemy)) {
                hold(mob, Material.BOW);
                mob.getPathfinder().stopPathfinding();
                if (bot.shootDelay <= 0) {
                    Vector aim = enemy.getEyeLocation().toVector()
                            .subtract(mob.getEyeLocation().toVector());
                    aim.setY(aim.getY() + dist * 0.12); // bù độ rơi của tên
                    Arrow arrow = mob.launchProjectile(Arrow.class, aim.normalize().multiply(1.8));
                    arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
                    mob.swingMainHand();
                    bot.shootDelay = bot.level.cooldown * 3;
                }
                continue;
            }
            hold(mob, bot.sword);
            if (dist > 3) {
                mob.getPathfinder().moveTo(enemy, bot.level.speed);
                continue;
            }
            // cận chiến: đi vòng quanh đối thủ
            mob.getPathfinder().stopPathfinding();
            if (random.nextInt(8) == 0) bot.strafe = -bot.strafe;
            if (bot.level != Level.EASY && mob.isOnGround()) {
                Vector side = new Vector(-toEnemy.getZ(), 0, toEnemy.getX()).multiply(0.18 * bot.strafe);
                mob.setVelocity(side.setY(mob.getVelocity().getY()));
            }
            if (bot.cooldown <= 0 && mob.hasLineOfSight(enemy)) {
                if (!bot.crit && mob.isOnGround() && random.nextDouble() < bot.level.crit) {
                    bot.crit = true;
                    mob.setVelocity(mob.getVelocity().setY(0.42));
                    bot.cooldown = 6; // chém lúc đang rơi
                } else {
                    mob.swingMainHand();
                    mob.attack(enemy);
                    bot.crit = false;
                    bot.cooldown = bot.level.cooldown;
                }
            }
        }
    }

    private void hold(Zombie mob, Material type) {
        if (mob.getEquipment().getItemInMainHand().getType() != type) {
            mob.getEquipment().setItemInMainHand(new ItemStack(type));
        }
    }

    // đang giơ khiên: quay mặt về người bắn, tiến chậm, địch sát thì vẫn chém
    private void guard(Bot bot) {
        Zombie mob = bot.mob;
        if (!(getServer().getEntity(bot.threat) instanceof LivingEntity shooter)
                || shooter.isDead() || !shooter.getWorld().equals(mob.getWorld())) return;
        mob.lookAt(shooter);
        if (mob.getLocation().distanceSquared(shooter.getLocation()) > 9) {
            mob.getPathfinder().moveTo(shooter, 0.6);
        } else if (bot.cooldown <= 0) {
            mob.swingMainHand();
            mob.attack(shooter);
            bot.cooldown = bot.level.cooldown;
        }
    }

    private void raiseShields(Team team, LivingEntity shooter) {
        for (Bot bot : bots.values()) {
            if (bot.team != team || !bot.mob.getWorld().equals(shooter.getWorld())) continue;
            if (bot.mob.getLocation().distanceSquared(shooter.getLocation()) > 48 * 48) continue;
            bot.guard = 60; // 3 giây, bị bắn tiếp thì tính lại
            bot.threat = shooter.getUniqueId();
            bot.eating = 0;
            bot.crit = false;
            hold(bot.mob, bot.sword);
            bot.mob.getEquipment().setItemInOffHand(new ItemStack(Material.SHIELD));
            bot.mob.lookAt(shooter);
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
            bot.mob.setCustomNameVisible(true);
            eq.setHelmet(new ItemStack(bot.gear.armor("HELMET")));
            eq.setChestplate(new ItemStack(bot.gear.armor("CHESTPLATE")));
            eq.setLeggings(new ItemStack(bot.gear.armor("LEGGINGS")));
            eq.setBoots(new ItemStack(bot.gear.armor("BOOTS")));
            throwPotion(bot, Color.RED,
                    new PotionEffect(PotionEffectType.STRENGTH, 90 * 20, 0),
                    new PotionEffect(PotionEffectType.SPEED, 90 * 20, 0),
                    new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 90 * 20, 0));
        } else {
            eq.setHelmet(null);
            eq.setChestplate(null);
            eq.setLeggings(null);
            eq.setBoots(null);
            bot.mob.setCustomNameVisible(false);
            throwPotion(bot, Color.GRAY,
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
        if (victim != null && e.getDamager() instanceof AbstractArrow arrow
                && attacker instanceof LivingEntity shooter && a != null) {
            raiseShields(victim.team, shooter);
            Vector toArrow = arrow.getLocation().toVector()
                    .subtract(victim.mob.getLocation().toVector()).setY(0);
            Vector facing = victim.mob.getLocation().getDirection().setY(0);
            if (toArrow.dot(facing) > 0) { // tên tới từ phía trước thì đỡ được
                e.setCancelled(true);
                arrow.remove();
                victim.mob.getWorld().playSound(victim.mob.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
                return;
            }
        }
        Bot bot = bots.get(attacker.getUniqueId());
        if (bot != null && bot.crit && !bot.mob.isOnGround()) e.setDamage(e.getDamage() * 1.5);
    }

    @EventHandler
    public void onTarget(EntityTargetEvent e) {
        if (bots.containsKey(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (bots.remove(e.getEntity().getUniqueId()) != null) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent e) {
        bots.remove(e.getEntity().getUniqueId());
    }

    // ---------- Lệnh và menu ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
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
        open(p);
        return true;
    }

    private void button(Menu m, int slot, Material type, String name, String lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(text(name, NamedTextColor.LIGHT_PURPLE));
        meta.lore(List.of(text(lore, NamedTextColor.GRAY)));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        m.inv.setItem(slot, item);
    }

    void open(Player p) {
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings());
        Team mine = teamOf(p);
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, 27, Component.text("Unstable Bots"));
        button(m, 10, Material.ZOMBIE_HEAD, "Số bot: " + s.count, "Bấm để đổi (1-10)");
        button(m, 11, s.botTeam.wool, "Đội bot: " + s.botTeam, "Bấm để đổi");
        button(m, 12, Material.BLAZE_POWDER, "Độ khó: " + s.level, "Bấm để đổi");
        button(m, 13, s.gear.sword, "Trang bị: " + s.gear, "Bấm để đổi");
        button(m, 14, mine.wool, "Đội của bạn: " + mine, "Bấm để đổi");
        button(m, 15, Material.LEAD, "Đi theo: " + (s.follow ? "BẬT" : "TẮT"), "Khi không có địch");
        button(m, 16, Material.SHIELD, "Đánh đồng đội: " + (friendlyFire ? "BẬT" : "TẮT"), "Cả server");
        button(m, 19, Material.BOW, "Dùng cung: " + (s.bow ? "BẬT" : "TẮT"), "Bắn khi địch ở xa");
        button(m, 25, Material.GOAT_HORN, "Lấy tù và", "Thổi để ra lệnh cho bot cùng đội");
        button(m, 21, Material.EMERALD, "TRIỆU HỒI", "Đang có " + bots.size() + "/" + MAX_BOTS + " bot");
        button(m, 23, Material.BARRIER, "XÓA BOT CỦA BẠN", "Xóa hết bot bạn gọi");
        p.openInventory(m.inv);
    }

    private <E extends Enum<E>> E next(E v) {
        E[] all = v.getDeclaringClass().getEnumConstants();
        return all[(v.ordinal() + 1) % all.length];
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("panel.admin")) return;
        Settings s = settings.computeIfAbsent(p.getUniqueId(), k -> new Settings());
        switch (e.getRawSlot()) {
            case 10 -> s.count = s.count % 10 + 1;
            case 11 -> s.botTeam = next(s.botTeam);
            case 12 -> s.level = next(s.level);
            case 13 -> s.gear = next(s.gear);
            case 14 -> teams.put(p.getUniqueId(), next(teamOf(p)));
            case 15 -> s.follow = !s.follow;
            case 16 -> friendlyFire = !friendlyFire;
            case 19 -> s.bow = !s.bow;
            case 25 -> p.getInventory().addItem(new ItemStack(Material.GOAT_HORN));
            case 21 -> summon(p, s);
            case 23 -> new ArrayList<>(bots.values()).stream()
                    .filter(b -> b.owner.equals(p.getUniqueId()))
                    .forEach(b -> { bots.remove(b.mob.getUniqueId()); b.mob.remove(); });
            default -> { return; }
        }
        getServer().getScheduler().runTask(plugin, () -> open(p));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
