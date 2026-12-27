package vn.panel;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Orientable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;

/** Các cảnh dựng bằng bot: cổng Nether, Soul Keepers, null totem, vương quốc, bot không khí, cai ngục, khán giả. */
final class Scenes implements Listener {
    private static final UUID NOBODY = new UUID(0, 0);
    private static final int ARMY = 10, KEEPERS = 8, NULLS = 6;

    private final JavaPlugin plugin;
    private final BotModule bots;
    private final Random random = new Random();
    /** Tăng mỗi lần dọn sạch, để các tác vụ đang chạy tự dừng. */
    private int generation;

    Scenes(JavaPlugin plugin, BotModule bots) {
        this.plugin = plugin;
        this.bots = bots;
    }

    void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickTotems, 10L, 10L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickAmbient, 40L, 40L);
    }

    /** Dọn mọi cảnh và trả lại khối đã thay; bot do BotModule xoá. */
    void reset() {
        generation++;
        new ArrayList<>(gates).forEach(this::restore);
        squads.clear();
        ambient.clear();
        spectators.clear();
        warden = null;
    }

    private void every(long delay, long period, java.util.function.BooleanSupplier step) {
        int started = generation;
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (started != generation || !step.getAsBoolean()) task.cancel();
        }, delay, period);
    }

    // ---------- Cổng Nether ----------

    static final class Gate {
        final Map<Block, BlockData> old = new LinkedHashMap<>();
        Location centre, mouth;
        Vector forward;
        boolean closing;
    }

    private final Set<Gate> gates = new LinkedHashSet<>();
    private final Map<Block, Gate> gateBlocks = new HashMap<>();

    private static Vector cardinal(Vector look) {
        if (Math.abs(look.getX()) < 0.01 && Math.abs(look.getZ()) < 0.01) return new Vector(0, 0, 1);
        return Math.abs(look.getX()) >= Math.abs(look.getZ())
            ? new Vector(Math.signum(look.getX()), 0, 0) : new Vector(0, 0, Math.signum(look.getZ()));
    }

    /** Cổng 4x5, khung dưới chìm vào mặt đất, cách mục tiêu `distance` ô theo hướng `facing`. */
    Gate openGate(Location target, Vector facing, int distance) {
        Gate gate = new Gate();
        gate.forward = cardinal(facing);
        boolean alongX = gate.forward.getX() != 0;
        Vector right = alongX ? new Vector(0, 0, 1) : new Vector(1, 0, 0);
        Location base = target.getBlock().getLocation().add(gate.forward.clone().multiply(distance)).add(0, -1, 0);
        BlockData portal = Bukkit.createBlockData(Material.NETHER_PORTAL);
        ((Orientable) portal).setAxis(alongX ? Axis.Z : Axis.X);
        BlockData obsidian = Bukkit.createBlockData(Material.OBSIDIAN);
        for (int u = -1; u <= 2; u++) {
            for (int y = 0; y <= 4; y++) {
                Block block = base.clone().add(right.clone().multiply(u)).add(0, y, 0).getBlock();
                if (gateBlocks.containsKey(block) || block.getType() == Material.BEDROCK
                        || block.getState(false) instanceof TileState) continue;
                gate.old.put(block, block.getBlockData());
                gateBlocks.put(block, gate);
                block.setBlockData(u == -1 || u == 2 || y == 0 || y == 4 ? obsidian : portal, false);
            }
        }
        gate.centre = base.clone().add(0.5, 1, 0.5).add(right.clone().multiply(0.5));
        gate.mouth = gate.centre.clone().subtract(gate.forward);
        gate.mouth.setDirection(gate.forward.clone().multiply(-1));
        gates.add(gate);
        base.getWorld().playSound(base, Sound.BLOCK_PORTAL_TRIGGER, 1.2f, 0.8f);
        return gate;
    }

    private void restore(Gate gate) {
        if (!gates.remove(gate)) return;
        gate.old.keySet().forEach(gateBlocks::remove);
        gate.old.forEach((block, data) -> block.setBlockData(data, false));
    }

    /** Cho TNT nổ tung cổng rồi trả lại địa hình; bật "portal keep" thì cổng ở lại. */
    private void finishGate(Gate gate) {
        if (gate.closing || !gates.contains(gate) || plugin.getConfig().getBoolean("portal.keep", false)) return;
        gate.closing = true;
        Location at = gate.centre.clone().add(0, 1, 0);
        TNTPrimed tnt = at.getWorld().spawn(at, TNTPrimed.class);
        tnt.setGravity(false);
        tnt.setVelocity(new Vector());
        tnt.setFuseTicks(200); // chỉ để nhìn, không bao giờ nổ thật
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            tnt.remove();
            if (!gates.contains(gate)) return;
            restore(gate);
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 2);
            at.getWorld().spawnParticle(Particle.BLOCK, at, 120, 1, 1.5, 1, Material.OBSIDIAN.createBlockData());
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2f, 1f);
        }, 30L);
    }

    int clearGates() {
        int count = gates.size();
        new ArrayList<>(gates).forEach(this::restore);
        return count;
    }

    private boolean nearGate(Location at) {
        if (gateBlocks.isEmpty()) return false;
        Block block = at.getBlock();
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++)
            if (gateBlocks.containsKey(block.getRelative(x, y, z))) return true;
        return false;
    }

    // Cổng đang mở không bị tắt, không bị nổ/đập, và không đưa ai xuống Nether.
    @EventHandler(ignoreCancelled = true)
    public void onPhysics(BlockPhysicsEvent e) {
        if (!gateBlocks.isEmpty() && gateBlocks.containsKey(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(gateBlocks::containsKey); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) { e.blockList().removeIf(gateBlocks::containsKey); }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (gateBlocks.containsKey(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent e) {
        if (nearGate(e.getFrom())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        if (nearGate(e.getFrom())) e.setCancelled(true);
    }

    // ---------- Portal Army / Stasis / Soul Keepers ----------

    private BotModule.Team teamAgainst(Entity other) {
        BotModule.Team theirs = bots.teamOf(other);
        return theirs != BotModule.Team.RED ? BotModule.Team.RED : BotModule.Team.BLUE;
    }

    /** Kiếm ở ô đầu, cầm sẵn trên tay, mặc đủ giáp. */
    private void arm(BotModule.Bot bot) {
        bot.mob.getInventory().setItem(0, new ItemStack(bot.sword));
        bot.mob.getInventory().setHeldItemSlot(0);
        bot.apples = 2;
        bots.wear(bot);
    }

    private BotModule.Bot soldier(String prefix, Location at, Player owner, BotModule.Team team) {
        BotModule.Bot bot = bots.spawnNpc(bots.randomBotName(prefix), at, owner, team, BotModule.Gear.NETHERITE);
        if (bot == null) return null;
        bot.npc = true;
        arm(bot);
        at.getWorld().spawnParticle(Particle.PORTAL, at.clone().add(0, 1, 0), 80, 0.4, 0.8, 0.4, 0.5);
        return bot;
    }

    private void vanish(BotModule.Bot bot) {
        if (!bots.alive(bot)) return;
        bot.mob.getWorld().spawnParticle(Particle.PORTAL, bot.mob.getLocation().add(0, 1, 0), 60, 0.3, 0.8, 0.3, 0.5);
        bots.delete(bot);
    }

    private static boolean gone(UUID id) {
        return !(Bukkit.getEntity(id) instanceof LivingEntity living) || living.isDead();
    }

    /** Bạn hiện ra trước mặt mục tiêu, quân chui ra khỏi cổng rồi cổng bị TNT phá. */
    List<BotModule.Bot> army(Player owner, LivingEntity target) {
        Gate gate = openGate(target.getLocation(), target.getLocation().getDirection(), 5);
        owner.teleport(gate.mouth);
        UUID prey = target.getUniqueId();
        BotModule.Team team = teamAgainst(target);
        List<BotModule.Bot> army = new ArrayList<>();
        int[] spawned = {0}, after = {0}, leaving = {0};
        every(20L, 10L, () -> {
            if (spawned[0] < ARMY && owner.isOnline()) {
                BotModule.Bot bot = soldier("Nether", gate.mouth, owner, team);
                if (bot == null) spawned[0] = ARMY;
                else { bot.prey = prey; army.add(bot); spawned[0]++; }
                return true;
            }
            if (++after[0] == 4) finishGate(gate);
            if (after[0] < 4) return true;
            if (leaving[0] == 0 && !gone(prey) && owner.isOnline() && after[0] < 240) return true;
            army.forEach(b -> b.prey = NOBODY);
            if (++leaving[0] < 6) return true;
            army.forEach(this::vanish);
            return false;
        });
        return army;
    }

    /** Chỉ mình bạn qua cổng; cổng đóng sau 3 giây. */
    void stasis(Player owner, LivingEntity target) {
        Gate gate = openGate(target.getLocation(), target.getLocation().getDirection(), 4);
        owner.teleport(gate.mouth);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> finishGate(gate), 60L);
    }

    private boolean victim(Entity entity, Player owner) {
        if (!(entity instanceof LivingEntity living) || living.isDead() || entity.equals(owner)) return false;
        BotModule.Bot bot = bots.botOf(entity);
        if (bot != null && (bot.npc || owner.getUniqueId().equals(bot.owner))) return false;
        BotModule.Team mine = bots.teamOf(owner);
        if (mine != null && mine == bots.teamOf(entity)) return false;
        if (entity instanceof Player p)
            return p.getGameMode() != GameMode.CREATIVE && p.getGameMode() != GameMode.SPECTATOR;
        return entity instanceof Monster;
    }

    private UUID nearestVictim(Location around, double range, Player owner, BotModule.Team team) {
        Entity best = null;
        double distance = range * range;
        for (Entity entity : around.getWorld().getNearbyEntities(around, range, range / 2, range)) {
            double d = entity.getLocation().distanceSquared(around);
            if (d < distance && victim(entity, owner) && bots.teamOf(entity) != team) { best = entity; distance = d; }
        }
        return best == null ? NOBODY : best.getUniqueId();
    }

    /** Cổng mở tại chỗ ngắm, Soul Keepers chui ra đánh; xong thì mở cổng thứ hai, rút về và TNT phá cổng. */
    void soulKeepers(Player owner, Location target) {
        Gate gate = openGate(target, owner.getLocation().getDirection(), 0);
        BotModule.Team team = bots.teamOf(owner) == BotModule.Team.GREEN ? BotModule.Team.YELLOW : BotModule.Team.GREEN;
        List<BotModule.Bot> keepers = new ArrayList<>();
        int[] spawned = {0}, time = {0}, quiet = {0}, leaving = {0};
        Gate[] exit = {null};
        every(20L, 10L, () -> {
            time[0]++;
            if (spawned[0] < KEEPERS) {
                BotModule.Bot bot = soldier("Keeper", gate.mouth, owner, team);
                if (bot == null) spawned[0] = KEEPERS;
                else { bot.prey = NOBODY; keepers.add(bot); spawned[0]++; }
            } else if (spawned[0]++ == KEEPERS + 4) finishGate(gate);
            keepers.removeIf(b -> !bots.alive(b));
            if (exit[0] == null) {
                boolean fighting = false;
                for (BotModule.Bot b : keepers) {
                    if (gone(b.prey)) b.prey = nearestVictim(b.mob.getLocation(), 32, owner, team);
                    fighting |= !b.prey.equals(NOBODY);
                }
                quiet[0] = fighting ? 0 : quiet[0] + 1;
                boolean done = spawned[0] >= KEEPERS && (time[0] > 240 || quiet[0] > 20
                    || keepers.isEmpty());
                if (!done) return true;
                if (keepers.isEmpty()) { finishGate(gate); return false; }
                finishGate(gate);
                exit[0] = openGate(target.clone().add(gate.forward.clone().multiply(4)), gate.forward, 0);
                keepers.forEach(b -> b.prey = NOBODY);
                return true;
            }
            leaving[0]++;
            for (BotModule.Bot b : keepers) {
                if (b.mob.getLocation().distanceSquared(exit[0].centre) <= 4 || leaving[0] > 30) vanish(b);
                else b.moveTarget = exit[0].centre.clone();
            }
            if (keepers.stream().anyMatch(bots::alive)) return true;
            finishGate(exit[0]);
            return false;
        });
    }

    // ---------- Null totem ----------

    private static final class Squad {
        final List<BotModule.Bot> nulls = new ArrayList<>();
        boolean revealed;
        long revealedUntil, lastHeld, respawnAt;
    }

    private final Map<UUID, Squad> squads = new HashMap<>();

    ItemStack nullTotem() {
        ItemStack totem = new ItemStack(Material.TOTEM_OF_UNDYING);
        ItemMeta meta = totem.getItemMeta();
        meta.displayName(net.kyori.adventure.text.Component.text("Null Totem"));
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "null_totem"), PersistentDataType.BYTE, (byte) 1);
        totem.setItemMeta(meta);
        return totem;
    }

    private boolean isTotem(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer()
            .has(new NamespacedKey(plugin, "null_totem"), PersistentDataType.BYTE);
    }

    private boolean holdsTotem(Player p) {
        return isTotem(p.getInventory().getItemInMainHand()) || isTotem(p.getInventory().getItemInOffHand());
    }

    private Location beside(Location at) {
        Location spot = at.clone().add(random.nextDouble() * 6 - 3, 0, random.nextDouble() * 6 - 3);
        return spot.getBlock().isPassable() ? spot : at.clone();
    }

    private void hide(BotModule.Bot bot) {
        bot.passive = true;
        bot.prey = NOBODY;
        bot.mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false));
        bot.mob.setInvulnerable(true);
        bot.mob.setCollidable(false);
        bot.mob.getInventory().clear();
    }

    private void reveal(BotModule.Bot bot, BotModule.Team team) {
        bot.passive = false;
        bot.mob.removePotionEffect(PotionEffectType.INVISIBILITY);
        bot.mob.setInvulnerable(false);
        bot.mob.setCollidable(true);
        bots.setTeam(bot, team);
        arm(bot);
        bot.mob.getWorld().playSound(bot.mob.getLocation(), Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 1f);
    }

    private void tickTotems() {
        long now = System.currentTimeMillis();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!holdsTotem(p)) continue;
            Squad squad = squads.computeIfAbsent(p.getUniqueId(), id -> new Squad());
            squad.lastHeld = now;
            squad.nulls.removeIf(b -> !bots.alive(b));
            if (!squad.nulls.isEmpty() || now < squad.respawnAt) continue;
            squad.revealed = false;
            squad.respawnAt = now + 60_000L;
            for (int i = 0; i < NULLS; i++) {
                BotModule.Bot bot = bots.spawnNpc(bots.randomBotName("Null"), beside(p.getLocation()), p,
                    teamAgainst(p), BotModule.Gear.NETHERITE);
                if (bot == null) break;
                bot.npc = true;
                hide(bot);
                squad.nulls.add(bot);
            }
        }
        squads.entrySet().removeIf(entry -> {
            Squad squad = entry.getValue();
            Player owner = plugin.getServer().getPlayer(entry.getKey());
            squad.nulls.removeIf(b -> !bots.alive(b));
            if (owner == null || now - squad.lastHeld > 10_000L) {
                squad.nulls.forEach(this::vanish);
                return true;
            }
            if (squad.revealed && now > squad.revealedUntil) {
                squad.revealed = false;
                squad.nulls.forEach(this::hide);
            }
            for (BotModule.Bot b : squad.nulls) {
                if (squad.revealed) {
                    if (gone(b.prey)) b.prey = nearestVictim(owner.getLocation(), 16, owner, b.team);
                    continue;
                }
                if (!b.mob.getWorld().equals(owner.getWorld()) || b.mob.getLocation().distanceSquared(owner.getLocation()) > 36)
                    b.mob.teleport(beside(owner.getLocation()));
                b.mob.getWorld().spawnParticle(Particle.PORTAL, b.mob.getLocation().add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0.2);
            }
            return false;
        });
    }

    /** Cầm totem mà đánh trúng ai thì quân null hiện ra, mặc giáp và lao vào. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity target)) return;
        Squad squad = squads.get(p.getUniqueId());
        if (squad == null || !holdsTotem(p)) return;
        strike(p, target);
    }

    void strike(Player owner, LivingEntity target) {
        Squad squad = squads.get(owner.getUniqueId());
        BotModule.Bot hit = bots.botOf(target);
        if (squad == null || hit != null && squad.nulls.contains(hit)) return;
        BotModule.Team team = teamAgainst(target);
        squad.nulls.removeIf(b -> !bots.alive(b));
        for (BotModule.Bot b : squad.nulls) {
            if (!squad.revealed) reveal(b, team);
            b.prey = target.getUniqueId();
        }
        squad.revealed = true;
        squad.revealedUntil = System.currentTimeMillis() + 30_000L;
    }

    // ---------- Vương quốc ----------

    private static final Map<String, List<String>> KINGDOMS = new LinkedHashMap<>();
    static {
        KINGDOMS.put("null", List.of("Null_Commander", "Null_General", "Null_Captain", "Null_Knight", "Null_Scout", "Null_Soldier"));
        KINGDOMS.put("soulkeepers", List.of("Keeper_Agal", "Keeper_Vinder", "Keeper_Sword", "Keeper_Hunter", "Keeper_Archer", "Keeper_Watch"));
        KINGDOMS.put("guards", List.of("Guard_Captain", "Guard_North", "Guard_South", "Guard_East", "Guard_West", "Guard_Rookie"));
    }

    private static final class Pick {
        BotModule.Gear gear = BotModule.Gear.NETHERITE;
        BotModule.Level level = BotModule.Level.HARD;
        String team = "blue", kit = "default";
    }

    private final Map<UUID, Pick> picks = new HashMap<>();

    List<String> kingdomNames() {
        Set<String> names = new LinkedHashSet<>(KINGDOMS.keySet());
        var section = plugin.getConfig().getConfigurationSection("kingdoms");
        if (section != null) names.addAll(section.getKeys(false));
        return new ArrayList<>(names);
    }

    /** /kz kingdom <tên> [netherite|diamond|iron] [độ khó] [đội] [myinv|none|tên kit] */
    void kingdomCommand(Player p, String[] args) {
        if (args.length < 2 || !kingdomNames().contains(args[1].toLowerCase(Locale.ROOT))) {
            p.sendMessage("/kz kingdom <" + String.join("|", kingdomNames())
                + "> [netherite|diamond|iron] [easy|normal|hard|perfect] [đội] [myinv|none|tên kit]");
            return;
        }
        Pick pick = picks.computeIfAbsent(p.getUniqueId(), id -> new Pick());
        for (int i = 2; i < args.length; i++) {
            String word = args[i].toLowerCase(Locale.ROOT);
            var gear = Arrays.stream(BotModule.Gear.values()).filter(g -> g.name().equalsIgnoreCase(word)).findFirst();
            var level = Arrays.stream(BotModule.Level.values()).filter(l -> l.name().equalsIgnoreCase(word)).findFirst();
            if (gear.isPresent()) pick.gear = gear.get();
            else if (level.isPresent()) pick.level = level.get();
            else if (bots.getTeam(word) != null) pick.team = word;
            else pick.kit = args[i];
        }
        summon(p, args[1].toLowerCase(Locale.ROOT));
    }

    List<String> members(String kingdom) {
        List<String> members = plugin.getConfig().getStringList("kingdoms." + kingdom);
        return members.isEmpty() ? KINGDOMS.getOrDefault(kingdom, List.of()) : members;
    }

    /** Gọi cả vương quốc, người gọi làm thủ lĩnh: bot đi theo và nghe lệnh /kz. */
    int summon(Player leader, String kingdom) {
        Pick pick = picks.computeIfAbsent(leader.getUniqueId(), id -> new Pick());
        List<String> members = plugin.getConfig().getStringList("kingdoms." + kingdom);
        if (members.isEmpty()) members = KINGDOMS.getOrDefault(kingdom, List.of());
        BotModule.Team team = bots.getTeam(pick.team);
        if (team == null) team = BotModule.Team.BLUE;
        bots.follow(leader);
        int count = 0;
        for (String name : members) {
            BotModule.Bot bot = bots.spawnNpc(name, beside(leader.getLocation()), leader, team, pick.gear);
            if (bot == null) break;
            bot.level = pick.level;
            bot.techLevel = pick.level;
            count++;
            switch (pick.kit.toLowerCase(Locale.ROOT)) {
                case "none" -> { }
                case "default" -> arm(bot);
                case "myinv" -> {
                    bot.mob.getInventory().setContents(Arrays.stream(leader.getInventory().getContents())
                        .map(item -> item == null ? null : item.clone()).toArray(ItemStack[]::new));
                    for (ItemStack item : bot.mob.getInventory().getStorageContents())
                        if (item != null && item.getType().name().endsWith("_SWORD")) { bot.sword = item.getType(); break; }
                }
                default -> { if (!bots.giveBotKit(bot, pick.kit)) arm(bot); }
            }
        }
        leader.sendMessage("Đã gọi " + count + " bot của " + kingdom);
        return count;
    }

    List<BotModule.SettingEntry> kingdomEntries(Player p) {
        Pick pick = picks.computeIfAbsent(p.getUniqueId(), id -> new Pick());
        List<BotModule.SettingEntry> list = new ArrayList<>();
        list.add(new BotModule.SettingEntry("Vương quốc · Giáp: " + pick.gear.name(), "Bấm để đổi.", null, () ->
            pick.gear = BotModule.Gear.values()[(pick.gear.ordinal() + 1) % BotModule.Gear.values().length]));
        list.add(new BotModule.SettingEntry("Vương quốc · Độ khó: " + pick.level.name(), "Bấm để đổi.", null, () ->
            pick.level = BotModule.Level.values()[(pick.level.ordinal() + 1) % BotModule.Level.values().length]));
        list.add(new BotModule.SettingEntry("Vương quốc · Đội: " + pick.team, "Bấm để đổi.", null, () -> {
            List<String> teams = List.of("blue", "red", "green", "yellow");
            pick.team = teams.get((teams.indexOf(pick.team) + 1) % teams.size());
        }));
        list.add(new BotModule.SettingEntry("Vương quốc · Đồ: " + pick.kit, "default, myinv (đồ của bạn), none, hoặc kit.", null, () -> {
            List<String> choices = new ArrayList<>(List.of("default", "myinv", "none"));
            choices.addAll(bots.kitNames());
            pick.kit = choices.get((choices.indexOf(pick.kit) + 1) % choices.size());
        }));
        for (String kingdom : kingdomNames())
            list.add(new BotModule.SettingEntry("Gọi vương quốc " + kingdom, "Bạn là thủ lĩnh.", null, () -> summon(p, kingdom)));
        return list;
    }

    // ---------- Bot không khí ----------

    private static final class Crowd {
        Location centre;
        int size;
        final List<BotModule.Bot> members = new ArrayList<>();
    }

    private final Map<UUID, Crowd> ambient = new HashMap<>();

    /** Bot đi lại, đánh nhau, chết rồi có bot khác vào; size = 0 để tắt. */
    void ambient(Player p, int size) {
        Crowd old = ambient.remove(p.getUniqueId());
        if (old != null) old.members.forEach(this::vanish);
        if (size <= 0) return;
        Crowd crowd = new Crowd();
        crowd.centre = p.getLocation().clone();
        crowd.size = Math.min(20, size);
        ambient.put(p.getUniqueId(), crowd);
    }

    private void tickAmbient() {
        for (var entry : new ArrayList<>(ambient.entrySet())) {
            Player owner = plugin.getServer().getPlayer(entry.getKey());
            Crowd crowd = entry.getValue();
            crowd.members.removeIf(b -> !bots.alive(b));
            if (owner == null) {
                crowd.members.forEach(this::vanish);
                ambient.remove(entry.getKey());
                continue;
            }
            if (crowd.members.size() < crowd.size) {
                BotModule.Bot bot = bots.spawnNpc(bots.randomBotName("Player"), beside(crowd.centre), owner,
                    random.nextBoolean() ? BotModule.Team.RED : BotModule.Team.BLUE,
                    random.nextBoolean() ? BotModule.Gear.IRON : BotModule.Gear.DIAMOND);
                if (bot != null) {
                    bot.npc = true;
                    bot.prey = NOBODY;
                    arm(bot);
                    crowd.members.add(bot);
                }
            }
            for (BotModule.Bot bot : crowd.members) {
                if (!gone(bot.prey)) continue;
                bot.prey = NOBODY;
                List<BotModule.Bot> others = crowd.members.stream().filter(o -> o.team != bot.team).toList();
                if (!others.isEmpty() && random.nextInt(8) == 0)
                    bot.prey = others.get(random.nextInt(others.size())).mob.getUniqueId();
                else if (random.nextInt(3) == 0)
                    bot.moveTarget = crowd.centre.clone().add(random.nextInt(21) - 10, 0, random.nextInt(21) - 10);
            }
        }
    }

    // ---------- Khán giả đấu trường ----------

    private final List<BotModule.Bot> spectators = new ArrayList<>();

    void spectators(Player owner, Location centre) {
        clearSpectators();
        for (int i = 0; i < 10; i++) {
            double angle = Math.PI * 2 * i / 10;
            Location at = centre.clone().add(Math.cos(angle) * 9, 0, Math.sin(angle) * 9);
            if (!at.getBlock().isPassable()) continue;
            at.setDirection(centre.toVector().subtract(at.toVector()));
            BotModule.Bot bot = bots.spawnNpc(bots.randomBotName("Fan"), at, owner, BotModule.Team.YELLOW, BotModule.Gear.IRON);
            if (bot == null) break;
            bot.npc = true;
            bot.passive = true;
            bot.mob.setInvulnerable(true);
            spectators.add(bot);
        }
    }

    void clearSpectators() {
        spectators.forEach(this::vanish);
        spectators.clear();
    }

    // ---------- Cai ngục ----------

    private BotModule.Bot warden;

    private List<Block> doors(Location cell) {
        List<Block> found = new ArrayList<>();
        Block centre = cell.getBlock();
        for (int x = -5; x <= 5; x++) for (int y = -1; y <= 3; y++) for (int z = -5; z <= 5; z++) {
            Block block = centre.getRelative(x, y, z);
            if (block.getBlockData() instanceof Openable) found.add(block);
        }
        return found;
    }

    private static void setOpen(List<Block> doors, boolean open) {
        for (Block door : doors) {
            if (!(door.getBlockData() instanceof Openable data)) continue;
            data.setOpen(open);
            door.setBlockData(data, false);
            door.getWorld().playSound(door.getLocation(), open ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 1f);
        }
    }

    private BotModule.Bot warden(Location at) {
        if (warden != null && bots.alive(warden)) {
            warden.mob.teleport(at);
            return warden;
        }
        warden = bots.spawnNpc(bots.randomBotName("Warden"), at, null, BotModule.Team.YELLOW, BotModule.Gear.NETHERITE);
        if (warden != null) {
            warden.npc = true;
            warden.prey = NOBODY;
            arm(warden);
        }
        return warden;
    }

    /** Cai ngục tới mở cửa phòng giam, hết giờ thì đóng lại. Trả về false nếu quanh phòng không có cửa. */
    boolean freeTime(Location cell, long ticks) {
        List<Block> doors = doors(cell);
        if (doors.isEmpty()) return false;
        Location door = doors.get(0).getLocation().add(0.5, 0, 0.5);
        Location outside = door.clone().add(cardinal(door.toVector().subtract(cell.toVector())).multiply(3));
        BotModule.Bot guard = warden(outside.getBlock().isPassable() ? outside : door);
        if (guard != null) guard.moveTarget = door;
        int started = generation;
        var scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskLater(plugin, () -> { if (started == generation) setOpen(doors, true); }, 40L);
        scheduler.runTaskLater(plugin, () -> {
            setOpen(doors, false);
            if (guard != null) vanish(guard);
        }, ticks);
        return true;
    }

    /** Tù nhân phá khối: cai ngục mở cửa, vào xử rồi đóng cửa đi ra. */
    void alarm(Player prisoner, Location cell) {
        if (warden != null && bots.alive(warden) && prisoner.getUniqueId().equals(warden.prey)) return;
        List<Block> doors = doors(cell);
        setOpen(doors, true);
        Location at = doors.isEmpty() ? cell : doors.get(0).getLocation().add(0.5, 0, 0.5);
        BotModule.Bot guard = warden(at);
        if (guard == null) return;
        guard.prey = prisoner.getUniqueId();
        UUID id = prisoner.getUniqueId();
        int[] time = {0};
        every(10L, 10L, () -> {
            if (bots.alive(guard) && !gone(id) && ++time[0] < 60) return true;
            setOpen(doors, false);
            vanish(guard);
            return false;
        });
    }
}
