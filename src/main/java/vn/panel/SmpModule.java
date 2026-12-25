package vn.panel;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.Particle;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.WitherSkull;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.vehicle.VehicleBlockCollisionEvent;
import org.bukkit.event.vehicle.VehicleEntityCollisionEvent;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

final class SmpModule implements Listener {
    private final ServerPanel plugin;
    private final BotModule bots;
    private final File file;
    private final YamlConfiguration data;
    private final NamespacedKey itemKey;
    private final NamespacedKey minecartOwnerKey;
    private final Map<UUID, Long> abilityCooldowns
        = new HashMap<>();
    private final Map<UUID, UUID> activeMinecartOwners = new HashMap<>();
    // Một lần ném cần chỉ được xử lý tối đa một lần, kể cả khi Bukkit phát nhiều trạng thái thu dây.
    private final Map<UUID, String> orbitalCasts = new HashMap<>();
    private final Map<UUID, Location> stasisAnchors = new HashMap<>();
    private int activeOrbitalTntTasks;
    private int activeOrbitalMobs;
    private long orbitalBudgetTick = Long.MIN_VALUE;
    private int orbitalBudgetUsed;

    // Một ngân sách chung cho tất cả Orbital TNT task, không phải 40 TNT/task.
    private boolean reserveOrbitalSpawn() {
        long currentTick = Bukkit.getCurrentTick();
        if (currentTick != orbitalBudgetTick) {
            orbitalBudgetTick = currentTick;
            orbitalBudgetUsed = 0;
        }
        if (orbitalBudgetUsed >= orbitalSpawnPerTick()) return false;
        orbitalBudgetUsed++;
        return true;
    }
    private final Map<UUID, Deque<Location>> locationHistory = new HashMap<>();
    private static final String[] GLITCHES = { "BLINK", "REWIND", "SWAP", "BLUE_SCREEN", "DASH", "XRAY", "VIRUS", "PHASE", "CLONE", "GRAVITY", "FREEZE", "BOUNCE", "SHOCK", "INVISIBILITY", "HEAL", "FIREWALL", "PULL", "PUSH", "SILENCE", "RIFT", "TIME_STOP" };
    private static final String[] GEMS = { "ASTRA", "FIRE", "FLUX", "LIFE", "PUFF", "SPEED", "STRENGTH", "WEALTH" };
    private static final String[] INFUSIONS = { "EMERALD", "OCEAN", "SPEED", "FIRE", "INVISIBILITY", "THUNDER", "REGENERATION", "FROST", "FEATHER", "HASTE", "STRENGTH", "HEART" };
    private static final Map<String, Material> TRIM_TEMPLATES = Map.ofEntries(
        Map.entry("sentry", Material.SENTRY_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("vex", Material.VEX_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("wild", Material.WILD_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("coast", Material.COAST_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("dune", Material.DUNE_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("wayfinder", Material.WAYFINDER_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("raiser", Material.RAISER_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("shaper", Material.SHAPER_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("silence", Material.SILENCE_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("ward", Material.WARD_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("eye", Material.EYE_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("spire", Material.SPIRE_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("flow", Material.FLOW_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("bolt", Material.BOLT_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("tide", Material.TIDE_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("snout", Material.SNOUT_ARMOR_TRIM_SMITHING_TEMPLATE),
        Map.entry("rib", Material.RIB_ARMOR_TRIM_SMITHING_TEMPLATE), Map.entry("host", Material.HOST_ARMOR_TRIM_SMITHING_TEMPLATE)
    );
    private static final List<Material> SWORD_TYPES = List.of(Material.WOODEN_SWORD, Material.STONE_SWORD, Material.IRON_SWORD,
        Material.GOLDEN_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD);
    private static final List<Material> TRIM_MATERIALS = List.of(Material.AMETHYST_SHARD, Material.COPPER_INGOT,
        Material.DIAMOND, Material.EMERALD, Material.GOLD_INGOT, Material.IRON_INGOT, Material.LAPIS_LAZULI,
        Material.NETHERITE_INGOT, Material.QUARTZ, Material.REDSTONE);

    SmpModule(ServerPanel plugin, BotModule bots) {
        this.plugin = plugin;
        this.bots = bots;
        file = new File(plugin.getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        itemKey = new NamespacedKey(plugin, "smp_item");
        minecartOwnerKey = new NamespacedKey(plugin, "minecart_cannon_owner");
    }

    @EventHandler
    public void onPrepareTrimSmithing(PrepareSmithingEvent event) {
        ItemStack template = event.getInventory().getInputTemplate();
        ItemStack base = event.getInventory().getInputEquipment();
        if (template == null || base == null || !SWORD_TYPES.contains(base.getType())) return;
        String trim = TRIM_TEMPLATES.entrySet().stream()
            .filter(entry -> entry.getValue() == template.getType())
            .map(Map.Entry::getKey).findFirst().orElse(null);
        if (trim == null) return;
        if (!plugin.on(ServerPanel.Feature.TRIM)) { event.setResult(null); return; }
        ItemStack result = base.clone();
        ItemMeta meta = result.getItemMeta();
        meta.displayName(Component.text("Trim Sword: " + trim.toUpperCase(Locale.ROOT), NamedTextColor.AQUA));
        meta.lore(List.of(Component.text("Khuôn: " + trim.toUpperCase(Locale.ROOT), NamedTextColor.GRAY),
            Component.text("Chuột phải hoặc /ability để kích hoạt", NamedTextColor.YELLOW)));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, "trim_sword_" + trim);
        result.setItemMeta(meta);
        event.setResult(result);
    }

    void registerTrimRecipes() {
        for (var entry : TRIM_TEMPLATES.entrySet()) {
            String trim = entry.getKey();
            for (Material sword : SWORD_TYPES) {
                ItemStack result = new ItemStack(sword);
                ItemMeta meta = result.getItemMeta();
                meta.displayName(Component.text("Trim Sword: " + trim.toUpperCase(Locale.ROOT), NamedTextColor.AQUA));
                meta.lore(List.of(Component.text("Khuôn: " + trim.toUpperCase(Locale.ROOT), NamedTextColor.GRAY),
                    Component.text("Chuột phải hoặc /ability để kích hoạt", NamedTextColor.YELLOW)));
                meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, "trim_sword_" + trim);
                result.setItemMeta(meta);
                NamespacedKey key = new NamespacedKey(plugin, "trim_" + trim + "_" + sword.name().toLowerCase(Locale.ROOT));
                SmithingTransformRecipe recipe = new SmithingTransformRecipe(key, result,
                    new RecipeChoice.ExactChoice(new ItemStack(entry.getValue())),
                    new RecipeChoice.MaterialChoice(List.of(sword)),
                    new RecipeChoice.MaterialChoice(TRIM_MATERIALS), true);
                plugin.getServer().addRecipe(recipe);
            }
        }
    }

    boolean activateTrim(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!hand.hasItemMeta()) { player.sendMessage(Component.text("Cầm kiếm Trim rồi dùng /ability.", NamedTextColor.RED)); return false; }
        String id = hand.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (id == null || !id.startsWith("trim_sword_")) {
            player.sendMessage(Component.text("Kiếm đang cầm không có khuôn Trim.", NamedTextColor.RED));
            return false;
        }
        if (!plugin.on(ServerPanel.Feature.TRIM)) {
            player.sendMessage(Component.text("Trim SMP hiện đang tắt.", NamedTextColor.RED));
            return false;
        }
        long now = System.currentTimeMillis(), until = abilityCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < until) {
            player.sendActionBar(Component.text("Trim hồi chiêu: " + ((until - now + 999) / 1000) + " giây."));
            return false;
        }
        useTrim(player, id.substring("trim_sword_".length()));
        abilityCooldowns.put(player.getUniqueId(), now + plugin.value(ServerPanel.Feature.TRIM) * 1000L);
        return true;
    }

    private void useTrim(Player p, String trim) {
        List<Player> nearby = p.getNearbyEntities(10, 6, 10).stream().filter(Player.class::isInstance)
            .map(Player.class::cast).filter(t -> !t.equals(p)).toList();
        switch (trim.toLowerCase(Locale.ROOT)) {
            case "dune" -> nearby.forEach(t -> {
                t.setVelocity(p.getLocation().toVector().subtract(t.getLocation().toVector()).normalize().multiply(1.15).setY(.25));
                t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
            });
            case "silence" -> nearby.forEach(t -> {
                t.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 100, 0));
                t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 3));
                t.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 100, 1));
            });
            case "raiser" -> p.setVelocity(p.getLocation().getDirection().multiply(1.2).setY(1.25));
            case "rib" -> { p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 160, 1)); p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 100, 1)); }
            case "shaper" -> { p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 100, 0)); p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 160, 1)); }
            case "spire" -> p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 160, 3));
            case "host" -> {
                Player target = nearby.stream().findFirst().orElse(null);
                if (target != null) {
                    Vex vex = (Vex) p.getWorld().spawnEntity(p.getLocation().add(0, 1, 0), EntityType.VEX);
                    vex.setTarget(target);
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> { if (vex.isValid()) vex.remove(); }, 200L);
                } else p.sendMessage(Component.text("Không có mục tiêu trong tầm gọi Vex."));
            }
            case "wayfinder", "flow" -> p.setVelocity(p.getLocation().getDirection().multiply(trim.equalsIgnoreCase("flow") ? 2.0 : 1.35).setY(.35));
            case "ward" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 200, 1));
            case "eye" -> p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 400, 0));
            case "coast" -> { p.addPotionEffect(new PotionEffect(PotionEffectType.DOLPHINS_GRACE, 200, 1)); p.addPotionEffect(new PotionEffect(PotionEffectType.WATER_BREATHING, 400, 0)); }
            case "wild" -> p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 200, 2));
            case "sentry" -> { p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 160, 0)); p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 120, 0)); }
            case "tide" -> nearby.forEach(t -> t.setVelocity(t.getLocation().toVector().subtract(p.getLocation().toVector()).normalize().multiply(1.3).setY(.5)));
            case "vex" -> { p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 160, 2)); p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 80, 0)); }
            case "bolt" -> {
                Block target = p.getTargetBlockExact(24);
                if (target != null) {
                    Location strike = target.getLocation().add(.5, 1, .5);
                    p.getWorld().strikeLightningEffect(strike);
                    strike.getWorld().getNearbyEntities(strike, 4, 4, 4).stream()
                        .filter(LivingEntity.class::isInstance).map(LivingEntity.class::cast)
                        .filter(t -> !t.equals(p)).forEach(t -> t.damage(6, p));
                }
            }
            case "snout" -> p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 240, 2));
            default -> p.sendMessage(Component.text("Khuôn Trim chưa có kỹ năng.", NamedTextColor.RED));
        }
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 28, .5, .7, .5, .03);
        p.sendMessage(Component.text("Đã kích hoạt " + trim.toUpperCase(Locale.ROOT) + " Trim!", NamedTextColor.AQUA));
    }

    int get(UUID id, String key, int def) { return data.getInt(id + "." + key, def); }

    private void set(UUID id, String key, int value) {
        data.set(id + "." + key, value);
        try { data.save(file); }
        catch (IOException e) { plugin.getLogger().severe("Không lưu được data.yml: " + e.getMessage()); }
    }

    void setup(Player p) {
        UUID id = p.getUniqueId();
        if (plugin.on(ServerPanel.Feature.LEVEL) && !data.getBoolean(id + ".level_initialized", false)) {
            p.setLevel(plugin.value(ServerPanel.Feature.LEVEL));
            p.setExp(0f);
            p.setTotalExperience(0);
            data.set(id + ".level_initialized", true);
            saveData();
        }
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
            plugin.on(ServerPanel.Feature.RANKED) && rank > 0 ? (21 - rank) * plugin.value(ServerPanel.Feature.RANKED) : 0);
        modifier(p, Attribute.MAX_HEALTH, "level",
            plugin.on(ServerPanel.Feature.LEVEL) ? Math.max(2.0, Math.min(40, p.getLevel()) * 2.0) - 20.0 : 0);
        if (plugin.on(ServerPanel.Feature.BLISS)) p.sendActionBar(Component.text("Bliss Energy: " + get(id, "energy", 0) + "/10"));
        if (plugin.on(ServerPanel.Feature.LIFESTEAL) && get(id, "hearts", 10) <= 0) {
            data.set(id + ".eliminated", true);
            p.setGameMode(GameMode.SPECTATOR);
            saveData();
        }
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
        data.set(t.getUniqueId() + ".eliminated", false);
        saveData();
        setup(t);
        t.setGameMode(GameMode.SURVIVAL);
        t.teleport(t.getWorld().getSpawnLocation());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { setup(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        abilityCooldowns.remove(e.getPlayer().getUniqueId());
        orbitalCasts.remove(e.getPlayer().getUniqueId());
        stasisAnchors.remove(e.getPlayer().getUniqueId());
        locationHistory.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (plugin.on(ServerPanel.Feature.LEVEL) && p.getLevel() <= 0) p.setLevel(1);
            setup(p);
            if (plugin.on(ServerPanel.Feature.LIFESTEAL) && get(p.getUniqueId(), "hearts", 10) <= 0) {
                data.set(p.getUniqueId() + ".eliminated", true);
                saveData();
                p.setGameMode(GameMode.SPECTATOR);
            }
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getPlayer(), killer = victim.getKiller();
        UUID v = victim.getUniqueId();
        int strengthStep = plugin.on(ServerPanel.Feature.STRENGTH) ? plugin.value(ServerPanel.Feature.STRENGTH) : 0;
        if (strengthStep > 0) set(v, "strength", Math.max(-3, get(v, "strength", 0) - strengthStep));
        if (plugin.on(ServerPanel.Feature.BLISS)) set(v, "energy", Math.max(0, get(v, "energy", 0) - 1));
        int lostLevels = plugin.on(ServerPanel.Feature.LEVEL) ? Math.max(0, victim.getLevel()) : 0;
        if (plugin.on(ServerPanel.Feature.LEVEL)) {
            victim.setLevel(0);
            victim.setExp(0f);
            victim.setTotalExperience(0);
            e.setDroppedExp(0);
        }
        if (killer != null && !killer.equals(victim)) {
            UUID k = killer.getUniqueId();
            if (plugin.on(ServerPanel.Feature.LEVEL) && lostLevels > 0) {
                int gained = Math.min(lostLevels, Math.max(0, 40 - killer.getLevel()));
                killer.setLevel(killer.getLevel() + gained);
                killer.setExp(0f);
                killer.setTotalExperience(0);
                killer.sendMessage(Component.text("Bạn cướp được " + gained + " cấp Level SMP từ " + victim.getName() + ".", NamedTextColor.GREEN));
            }
            if (strengthStep > 0) set(k, "strength", Math.min(5, get(k, "strength", 0) + strengthStep));
            if (plugin.on(ServerPanel.Feature.BLISS)) set(k, "energy", Math.min(10, get(k, "energy", 0) + plugin.value(ServerPanel.Feature.BLISS)));
            if (plugin.on(ServerPanel.Feature.LIFESTEAL) && get(v, "hearts", 10) > 0) {
                int heartStep = plugin.value(ServerPanel.Feature.LIFESTEAL);
                set(v, "hearts", Math.max(0, get(v, "hearts", 10) - heartStep));
                set(k, "hearts", Math.min(20, get(k, "hearts", 10) + heartStep));
            }
            if (plugin.on(ServerPanel.Feature.RANKED)) {
                int vr = get(v, "rank", 0), kr = get(k, "rank", 0);
                if (vr > 0 && (kr == 0 || vr < kr)) { set(k, "rank", vr); set(v, "rank", kr); }
            }
            if (plugin.on(ServerPanel.Feature.GLITCH)) {
                long stored = Arrays.stream(killer.getInventory().getContents()).filter(Objects::nonNull).filter(this::normalizedGlitch).count();
                if (stored < plugin.value(ServerPanel.Feature.GLITCH) && ThreadLocalRandom.current().nextDouble() < 0.30) {
                    String glitch = GLITCHES[ThreadLocalRandom.current().nextInt(GLITCHES.length)].toLowerCase(Locale.ROOT);
                    killer.getInventory().addItem(createItem("glitch_" + glitch)).values().forEach(left -> killer.getWorld().dropItemNaturally(killer.getLocation(), left));
                    killer.sendMessage(Component.text("Bạn tìm được Glitch: " + glitch.toUpperCase(Locale.ROOT), NamedTextColor.LIGHT_PURPLE));
                }
            }
            if (plugin.on(ServerPanel.Feature.ORBITAL)) killer.sendMessage(Component.text("Orbital kill confirmed."));
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            setup(victim);
            if (killer != null && !killer.equals(victim)) setup(killer);
        });
    }

    ItemStack createItem(String id) {
        Material material = id.startsWith("nether_horn") || id.equals("formation_horn") || id.equals("null_horn") ? Material.GOAT_HORN
            : (id.equals("null_totem") || id.equals("stasis_totem")) ? Material.TOTEM_OF_UNDYING
            : id.startsWith("cannon_") || id.equals("stasis_rod") || id.equals("rain_rod") || id.equals("null_rod") || id.equals("minecart_cannon") ? Material.FISHING_ROD
            : id.startsWith("gem_") ? Material.AMETHYST_SHARD
            : id.startsWith("glitch_") ? Material.ECHO_SHARD : Material.BLAZE_POWDER;
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        // Orbital rod được tiêu hao thủ công khi thu cần; không làm nó gãy trước callback reel-in.
        String displayName = switch (id) {
            case "formation_horn" -> "Formation Horn";
            case "nether_horn", "nether_horn_war" -> "Nether War Horn";
            case "nether_horn_mini" -> "Mini Portal Horn";
            case "nether_horn_sky" -> "Sky Portal Horn";
            case "cannon_nuke" -> "Orbital Strike Cannon";
            case "cannon_stab" -> "Orbital Stab";
            case "cannon_wither" -> "Orbital Wither";
            case "cannon_dog" -> "Orbital Wolf";
            case "cannon_null_pearl" -> "Null Pearl Orbital";
            case "cannon_portal" -> "Portal Orbital";
            case "cannon_wind" -> "Wind Charge Orbital";
            case "cannon_soul" -> "Soul Keeper Orbital";
            case "cannon_mob" -> "Mob Orbital";
            case "cannon_railgun" -> "Orbital Rail Gun";
            case "cannon_mafia" -> "Mafia Rod";
            case "cannon_portal_stasis" -> "Portal Stasis";
            case "stasis_rod" -> "Stasis Rod";
            case "null_horn" -> "Null Horn";
            case "null_totem" -> "Null Totem";
            case "stasis_totem" -> "Stasis Totem";
            case "cannon_farlands" -> "Farlands Orbital Cannon";
            case "cannon_pearl_tnt" -> "Pearl Orbital TNT";
            case "rain_rod" -> "Rain Rod";
            case "null_rod" -> "Null Rod";
            case "minecart_cannon" -> "Minecart Cannon";
            default -> "SMP: " + id.toUpperCase(Locale.ROOT).replace('_', ' ');
        };
        meta.displayName(Component.text(displayName,
            id.contains("horn") ? NamedTextColor.GOLD : NamedTextColor.LIGHT_PURPLE));
        String usage = id.startsWith("cannon_")
            ? "Quăng cần câu, sau đó thu cần để kích hoạt."
            : id.equals("stasis_rod") ? "Chuột phải để đặt mốc; dùng lần nữa để quay lại."
            : id.equals("stasis_totem") ? "Chuột phải để tiêu Totem và quay về mốc Stasis đã đặt."
            : (id.equals("rain_rod") || id.equals("null_rod") || id.equals("minecart_cannon") || id.equals("null_totem"))
                ? "Chuột phải để kích hoạt · dùng một lần."
                : "Chuột phải để kích hoạt.";
        meta.lore(List.of(Component.text(usage, NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id.toLowerCase(Locale.ROOT));
        item.setItemMeta(meta);
        return item;
    }

    boolean give(Player target, String id) {
        String normalized = id.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("glitch_") && plugin.on(ServerPanel.Feature.GLITCH)) {
            long count = Arrays.stream(target.getInventory().getContents()).filter(Objects::nonNull)
                .filter(stack -> stack.hasItemMeta() && normalizedGlitch(stack)).count();
            if (count >= plugin.value(ServerPanel.Feature.GLITCH)) return false;
        }
        boolean valid = normalized.equals("formation_horn") || normalized.equals("rain_rod") || normalized.equals("null_rod") || normalized.equals("minecart_cannon")
            || normalized.equals("stasis_rod") || normalized.equals("stasis_totem") || normalized.equals("null_horn") || normalized.equals("null_totem")
            || normalized.matches("nether_horn(_(mini|sky|war))?")
            || normalized.matches("cannon_(nuke|stab|wither|dog|null_pearl|portal|wind|soul|mob|railgun|mafia|portal_stasis|farlands|pearl_tnt)")
            || Arrays.stream(GEMS).anyMatch(x -> normalized.equals("gem_" + x.toLowerCase(Locale.ROOT)))
            || Arrays.stream(GLITCHES).anyMatch(x -> normalized.equals("glitch_" + x.toLowerCase(Locale.ROOT)))
            || Arrays.stream(INFUSIONS).anyMatch(x -> normalized.equals("infuse_" + x.toLowerCase(Locale.ROOT)));
        if (!valid) return false;
        target.getInventory().addItem(createItem(normalized)).values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        return true;
    }

    private boolean normalizedGlitch(ItemStack stack) {
        String stored = stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        return stored != null && stored.startsWith("glitch_");
    }

    boolean setInfusions(Player player, String primary, String support) {
        if (!plugin.on(ServerPanel.Feature.INFUSE)) return false;
        String p = primary.toUpperCase(Locale.ROOT), s = support.toUpperCase(Locale.ROOT);
        if (!Arrays.asList(INFUSIONS).contains(p) || !Arrays.asList(INFUSIONS).contains(s) || p.equals(s)) return false;
        data.set(player.getUniqueId() + ".infuse.primary", p);
        data.set(player.getUniqueId() + ".infuse.support", s);
        saveData();
        player.sendMessage(Component.text("Primary: " + p + " | Support: " + s, NamedTextColor.GREEN));
        return true;
    }

    void spark(Player player) {
        if (!plugin.on(ServerPanel.Feature.INFUSE)) { player.sendMessage(Component.text("Infuse SMP chưa bật.", NamedTextColor.RED)); return; }
        long now = System.currentTimeMillis();
        long until = abilityCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < until) { player.sendMessage(Component.text("Spark hồi chiêu: " + ((until-now+999)/1000) + " giây.")); return; }
        String primary = data.getString(player.getUniqueId() + ".infuse.primary", "SPEED");
        String support = data.getString(player.getUniqueId() + ".infuse.support", "HEART");
        useInfusion(player, primary);
        useInfusion(player, support);
        player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, player.getLocation().add(0,1,0), 60, .8,.8,.8,.08);
        abilityCooldowns.put(player.getUniqueId(), now + plugin.value(ServerPanel.Feature.INFUSE) * 1000L);
    }

    void modeChanged() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (!plugin.on(ServerPanel.Feature.LIFESTEAL) && data.getBoolean(id + ".eliminated", false)) {
                data.set(id + ".eliminated", false);
                if (player.getGameMode() == GameMode.SPECTATOR) player.setGameMode(GameMode.SURVIVAL);
            }
            setup(player);
        }
        saveData();
    }

    void tick() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            Deque<Location> history = locationHistory.computeIfAbsent(player.getUniqueId(), key -> new ArrayDeque<>());
            history.addLast(player.getLocation().clone());
            while (history.size() > 10) history.removeFirst();
            if (plugin.on(ServerPanel.Feature.BLISS)) {
                player.sendActionBar(Component.text("Bliss Energy: " + get(player.getUniqueId(), "energy", 0) + "/10", NamedTextColor.LIGHT_PURPLE));
                ItemStack held = player.getInventory().getItemInMainHand();
                if (held.hasItemMeta()) {
                    String gem = held.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
                    if (gem != null && gem.startsWith("gem_")) applyGemPassive(player, gem.substring(4));
                }
            }
            if (!plugin.on(ServerPanel.Feature.INFUSE)) continue;
            String primary = data.getString(player.getUniqueId() + ".infuse.primary", "SPEED");
            String support = data.getString(player.getUniqueId() + ".infuse.support", "HEART");
            applyInfusionPassive(player, primary);
            applyInfusionPassive(player, support);
        }
    }

    private void applyGemPassive(Player player, String gem) {
        PotionEffectType type = switch (gem.toUpperCase(Locale.ROOT)) {
            case "ASTRA" -> PotionEffectType.SLOW_FALLING;
            case "FIRE" -> PotionEffectType.FIRE_RESISTANCE;
            case "FLUX", "SPEED" -> PotionEffectType.SPEED;
            case "LIFE" -> PotionEffectType.REGENERATION;
            case "PUFF" -> PotionEffectType.JUMP_BOOST;
            case "STRENGTH" -> PotionEffectType.STRENGTH;
            case "WEALTH" -> PotionEffectType.HASTE;
            default -> null;
        };
        if (type != null && !player.hasPotionEffect(type)) player.addPotionEffect(new PotionEffect(type, 40, 0, true, false, true));
    }

    private void applyInfusionPassive(Player player, String infusion) {
        PotionEffectType type = switch (infusion.toUpperCase(Locale.ROOT)) {
            case "EMERALD", "HASTE" -> PotionEffectType.HASTE;
            case "OCEAN" -> PotionEffectType.WATER_BREATHING;
            case "SPEED" -> PotionEffectType.SPEED;
            case "FIRE" -> PotionEffectType.FIRE_RESISTANCE;
            case "INVISIBILITY" -> PotionEffectType.INVISIBILITY;
            case "THUNDER" -> PotionEffectType.RESISTANCE;
            case "REGENERATION", "HEART" -> PotionEffectType.REGENERATION;
            case "FROST" -> PotionEffectType.SLOW_FALLING;
            case "FEATHER" -> PotionEffectType.JUMP_BOOST;
            case "STRENGTH" -> PotionEffectType.STRENGTH;
            default -> null;
        };
        if (type != null && !player.hasPotionEffect(type)) player.addPotionEffect(new PotionEffect(type, 40, 0, true, false, true));
    }

    private void saveData() {
        try { data.save(file); }
        catch (IOException e) { plugin.getLogger().severe("Không lưu được data.yml: " + e.getMessage()); }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMovement(PlayerMoveEvent e) {
        if (e.getTo() == null || (e.getFrom().getBlockX() == e.getTo().getBlockX()
                && e.getFrom().getBlockY() == e.getTo().getBlockY()
                && e.getFrom().getBlockZ() == e.getTo().getBlockZ())) return;
        Deque<Location> history = locationHistory.computeIfAbsent(e.getPlayer().getUniqueId(), key -> new ArrayDeque<>());
        history.addLast(e.getFrom().clone());
        while (history.size() > 10) history.removeFirst();
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlitchPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player player) || !plugin.on(ServerPanel.Feature.GLITCH)) return;
        ItemStack item = e.getItem().getItemStack();
        if (!item.hasItemMeta() || !normalizedGlitch(item)) return;
        long count = Arrays.stream(player.getInventory().getContents()).filter(Objects::nonNull)
            .filter(this::normalizedGlitch).count();
        if (count >= plugin.value(ServerPanel.Feature.GLITCH)) {
            e.setCancelled(true);
            player.sendActionBar(Component.text("Đã đầy ô chứa Glitch."));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAbilityUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (!(e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK)) return;
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta()) return;
        String id = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (id == null) return;
        Player p = e.getPlayer();
        // Orbital chỉ kích hoạt khi thu cần câu, không phải lúc nhấp chuột nhìn block.
        if (id.startsWith("cannon_")) return;
        boolean horn = id.startsWith("nether_horn") || "formation_horn".equals(id) || "null_horn".equals(id);
        if (horn) {
            // Giữ vanilla item-use để Goat Horn phát tiếng thổi.
            e.setUseInteractedBlock(Event.Result.DENY);
        } else {
            e.setCancelled(true);
        }
        if (id.startsWith("trim_sword_")) { activateTrim(p); return; }
        if ("formation_horn".equals(id)) {
            if (!plugin.on(ServerPanel.Feature.HORN)) { p.sendMessage(Component.text("Horn hiện đang tắt trong Panel > Horns.", NamedTextColor.RED)); return; }
            if (bots.useGoatHornForFormation()) {
                p.sendActionBar(Component.text("Panel đang chọn Goat Horn làm kèn tập hợp.", NamedTextColor.YELLOW));
            } else bots.gatherTeam(p);
            return;
        }
        if (!activeFor(id)) { p.sendMessage(Component.text("Vật phẩm này không thuộc SMP đang hoạt động.", NamedTextColor.RED)); return; }
        if (id.equals("stasis_rod")) {
            Location anchor = stasisAnchors.remove(p.getUniqueId());
            if (anchor == null) {
                stasisAnchors.put(p.getUniqueId(), p.getLocation().clone());
                p.sendMessage(Component.text("Stasis: đã lưu vị trí. Dùng Stasis Rod lần nữa để quay lại.", NamedTextColor.LIGHT_PURPLE));
                p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 35, .5, .8, .5, .05);
            } else {
                if (anchor.getWorld() == null || !anchor.getWorld().equals(p.getWorld()) || !anchor.getWorld().isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)) {
                    p.sendMessage(Component.text("Stasis: khu vực cũ chưa được tải hoặc thuộc thế giới khác.", NamedTextColor.RED));
                    stasisAnchors.put(p.getUniqueId(), anchor);
                    return;
                }
                p.teleport(anchor);
                p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 45, .6, .8, .6, .06);
                p.sendMessage(Component.text("Stasis: đã quay về mốc đã lưu.", NamedTextColor.GREEN));
            }
            return;
        }
        if (id.equals("stasis_totem")) {
            Location anchor = stasisAnchors.get(p.getUniqueId());
            if (anchor == null || anchor.getWorld() == null || !anchor.getWorld().equals(p.getWorld())
                    || !anchor.getWorld().isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)) {
                p.sendMessage(Component.text("Stasis Totem cần một mốc Stasis hợp lệ trong cùng thế giới.", NamedTextColor.RED));
                return;
            }
            stasisAnchors.remove(p.getUniqueId());
            p.teleport(anchor);
            consumeRod(p, item);
            p.getWorld().spawnParticle(Particle.REVERSE_PORTAL, p.getLocation().add(0, 1, 0), 55, .7, .9, .7, .06);
            p.sendMessage(Component.text("Stasis Totem đã kích hoạt: bạn quay về mốc đã lưu.", NamedTextColor.GREEN));
            return;
        }
        if (id.equals("null_horn") || id.equals("null_totem")) {
            long until = abilityCooldowns.getOrDefault(p.getUniqueId(), 0L);
            if (System.currentTimeMillis() < until) {
                p.sendActionBar(Component.text("Null Horn hồi chiêu: " + ((until - System.currentTimeMillis() + 999) / 1000) + "s"));
                return;
            }
            bots.summonNullArmy(p);
            if (id.equals("null_totem")) consumeRod(p, item);
            else abilityCooldowns.put(p.getUniqueId(), System.currentTimeMillis() + 5000L);
            return;
        }
        long now = System.currentTimeMillis();
        boolean oneUseRod = id.startsWith("cannon_") || id.equals("rain_rod") || id.equals("null_rod") || id.equals("minecart_cannon");
        long until = abilityCooldowns.getOrDefault(p.getUniqueId(), 0L);
        int cooldown = id.startsWith("nether_horn") ? plugin.value(ServerPanel.Feature.HORN)
            : id.startsWith("infuse_") ? plugin.value(ServerPanel.Feature.INFUSE) : 5;
        // Các rod kiểu Unstable dùng một lần; không có cooldown riêng.
        if (!oneUseRod && now < until) { p.sendActionBar(Component.text("Hồi chiêu: " + ((until-now+999)/1000) + "s")); return; }
        if (id.equals("rain_rod")) {
            int seconds = Math.max(30, Math.min(3600,
                plugin.getConfig().getInt("unstable.rods.rain-duration-seconds", 600)));
            World world = p.getWorld();
            world.setThundering(false);
            world.setStorm(true);
            world.setWeatherDuration(seconds * 20);
            world.setThunderDuration(0);
            p.sendMessage(Component.text("Rain Rod: trời sẽ mưa trong " + seconds + " giây.", NamedTextColor.AQUA));
            consumeRod(p, p.getInventory().getItemInMainHand());
        } else if (id.equals("null_rod")) {
            bots.summonNullArmy(p);
            consumeRod(p, p.getInventory().getItemInMainHand());
        } else if (id.equals("minecart_cannon")) {
            useMinecartCannon(p);
            consumeRod(p, p.getInventory().getItemInMainHand());
        } else if (id.startsWith("gem_")) {
            UUID uuid = p.getUniqueId();
            if (get(uuid, "energy", 0) < 3) { p.sendMessage(Component.text("Cần ít nhất 3 Bliss Energy.")); return; }
            set(uuid, "energy", get(uuid, "energy", 0) - 3);
            useGem(p, id.substring(4));
        } else if (id.startsWith("glitch_")) useGlitch(p, id.substring(7));
        else if (id.startsWith("infuse_")) useInfusion(p, id.substring(7));
        else if (id.startsWith("nether_horn")) {
            int type = switch (id) {
                case "nether_horn_mini" -> 1;
                case "nether_horn_sky" -> 2;
                default -> 3;
            };
            Block aimedBlock = p.getTargetBlockExact(32);
            if (aimedBlock == null) {
                p.sendMessage(Component.text("Hãy ngắm thẳng vào một block trong phạm vi 32 block rồi dùng Nether Horn.", NamedTextColor.RED));
                return;
            }
            bots.summonNetherArmy(p, type, aimedBlock.getLocation());
        }
        if (!oneUseRod) abilityCooldowns.put(p.getUniqueId(), now + cooldown * 1000L);
    }

    private void consumeRod(Player player, ItemStack rod) {
        if (rod == null || rod.getType().isAir()) return;
        if (rod.getAmount() <= 1) rod.setAmount(0);
        else rod.setAmount(rod.getAmount() - 1);
        player.updateInventory();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHalfHeartProtection(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !plugin.on(ServerPanel.Feature.HALF_HEART)) return;
        if (holdsTotem(player)) return; // Totem vanilla phải được phép kích hoạt bình thường.
        if (player.getHealth() - event.getFinalDamage() > 1.0) return;
        event.setCancelled(true);
        player.setHealth(1.0);
        player.setNoDamageTicks(Math.max(player.getNoDamageTicks(), 10));
        player.sendActionBar(Component.text("Unstable: bạn được giữ lại ở nửa tim!", NamedTextColor.GOLD));
    }

    private boolean holdsTotem(Player player) {
        return player.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
            || player.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    @EventHandler(ignoreCancelled = true)
    public void onOrbitalReel(PlayerFishEvent e) {
        Player player = e.getPlayer();
        UUID playerId = player.getUniqueId();
        PlayerFishEvent.State state = e.getState();

        // Ghi nhận đúng loại cần tại thời điểm bắt đầu ném; không cho đổi cần giữa chừng để kích hoạt.
        if (state == PlayerFishEvent.State.FISHING) {
            ItemStack castRod = findOrbitalRod(player);
            if (castRod == null) orbitalCasts.remove(playerId);
            else {
                String castId = castRod.getItemMeta().getPersistentDataContainer()
                    .get(itemKey, PersistentDataType.STRING);
                if (castId != null && castId.startsWith("cannon_") && activeFor(castId)) {
                    orbitalCasts.put(playerId, castId);
                } else orbitalCasts.remove(playerId);
            }
            return;
        }

        if (state != PlayerFishEvent.State.REEL_IN
                && state != PlayerFishEvent.State.CAUGHT_FISH
                && state != PlayerFishEvent.State.CAUGHT_ENTITY
                && state != PlayerFishEvent.State.IN_GROUND
                && state != PlayerFishEvent.State.FAILED_ATTEMPT) return;

        // remove() vừa lấy ID vừa khóa cast: các event tiếp theo của cùng lần ném sẽ bị bỏ qua.
        String id = orbitalCasts.remove(playerId);
        if (id == null || !activeFor(id)) return;

        ItemStack rod = findOrbitalRodById(player, id);
        if (rod == null) return;
        useCannon(player, id.substring("cannon_".length()));
        rod.setAmount(0);
        player.updateInventory();
    }

    private ItemStack findOrbitalRod(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (isOrbitalRod(main)) return main;
        ItemStack off = player.getInventory().getItemInOffHand();
        return isOrbitalRod(off) ? off : null;
    }

    private ItemStack findOrbitalRodById(Player player, String expectedId) {
        for (ItemStack item : List.of(
                player.getInventory().getItemInMainHand(),
                player.getInventory().getItemInOffHand())) {
            if (isOrbitalRod(item) && expectedId.equals(item.getItemMeta()
                    .getPersistentDataContainer().get(itemKey, PersistentDataType.STRING))) {
                return item;
            }
        }
        return null;
    }

    private boolean isOrbitalRod(ItemStack item) {
        if (item == null || item.getType() != Material.FISHING_ROD || !item.hasItemMeta()) return false;
        String id = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        return id != null && id.startsWith("cannon_");
    }

    private boolean activeFor(String id) {
        if (id.startsWith("cannon_") || id.equals("stasis_rod") || id.equals("stasis_totem") || id.equals("null_horn") || id.equals("null_totem")) return plugin.on(ServerPanel.Feature.ORBITAL);
        if (id.equals("rain_rod") || id.equals("null_rod") || id.equals("minecart_cannon")) return plugin.on(ServerPanel.Feature.CUSTOM_ITEMS);
        if (id.startsWith("nether_horn") || id.equals("formation_horn")) return plugin.on(ServerPanel.Feature.HORN);
        if (id.startsWith("gem_")) return plugin.on(ServerPanel.Feature.BLISS);
        if (id.startsWith("glitch_")) return plugin.on(ServerPanel.Feature.GLITCH);
        if (id.startsWith("infuse_")) return plugin.on(ServerPanel.Feature.INFUSE);
        if (id.startsWith("trim_sword_")) return plugin.on(ServerPanel.Feature.TRIM);
        return false;
    }

    private void useGem(Player p, String gem) {
        switch (gem.toUpperCase(Locale.ROOT)) {
            case "ASTRA" -> p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 60, 1));
            case "FIRE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 400, 0));
            case "FLUX" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 300, 2));
            case "LIFE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 2));
            case "PUFF" -> p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 300, 3));
            case "SPEED" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 400, 3));
            case "STRENGTH" -> p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 300, 1));
            case "WEALTH" -> p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 400, 2));
            default -> { return; }
        }
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 30, .5, .7, .5, .03);
    }

    private void useGlitch(Player p, String glitch) {
        switch (glitch.toUpperCase(Locale.ROOT)) {
            case "BLINK", "DASH", "RIFT" -> p.teleport(p.getLocation().add(p.getLocation().getDirection().multiply(glitch.equalsIgnoreCase("BLINK") ? 8 : 4)));
            case "REWIND" -> {
                Deque<Location> history = locationHistory.get(p.getUniqueId());
                if (history != null && !history.isEmpty()) p.teleport(history.peekFirst());
            }
            case "BLUE_SCREEN", "SILENCE" -> p.getNearbyEntities(8, 6, 8).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> t.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 100, 0)));
            case "SWAP" -> p.getNearbyEntities(12, 8, 12).stream().filter(Player.class::isInstance).map(Player.class::cast).findFirst().ifPresent(t -> { Location l=p.getLocation().clone(); p.teleport(t.getLocation()); t.teleport(l); });
            case "XRAY" -> p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 400, 0));
            case "VIRUS" -> p.getNearbyEntities(6, 4, 6).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> t.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 160, 1)));
            case "PHASE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 160, 0));
            case "CLONE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 120, 2));
            case "GRAVITY" -> p.getNearbyEntities(8, 8, 8).forEach(t -> t.setVelocity(new Vector(0, .8, 0)));
            case "FREEZE", "TIME_STOP" -> p.getNearbyEntities(8, 6, 8).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> { t.setWalkSpeed(0); plugin.getServer().getScheduler().runTaskLater(plugin, () -> { if (t.isOnline()) t.setWalkSpeed(.2f); }, 60L); });
            case "BOUNCE" -> p.setVelocity(new Vector(0, 1.5, 0));
            case "SHOCK" -> p.getNearbyEntities(6, 4, 6).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> t.damage(4, p));
            case "INVISIBILITY" -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 300, 0));
            case "HEAL" -> p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + 8));
            case "FIREWALL" -> p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 300, 0));
            case "PULL" -> p.getNearbyEntities(10, 6, 10).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> t.setVelocity(p.getLocation().toVector().subtract(t.getLocation().toVector()).normalize().multiply(1.4)));
            case "PUSH" -> p.getNearbyEntities(8, 6, 8).stream().filter(Player.class::isInstance).map(Player.class::cast).forEach(t -> t.setVelocity(t.getLocation().toVector().subtract(p.getLocation().toVector()).normalize().multiply(1.5)));
            default -> { }
        }
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 40, .5, .7, .5, .2);
    }

    private void useInfusion(Player p, String infusion) {
        switch (infusion.toUpperCase(Locale.ROOT)) {
            case "EMERALD" -> p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 400, 1));
            case "OCEAN" -> p.addPotionEffect(new PotionEffect(PotionEffectType.DOLPHINS_GRACE, 400, 0));
            case "SPEED" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 400, 1));
            case "FIRE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 400, 0));
            case "INVISIBILITY" -> p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 200, 0));
            case "THUNDER" -> p.getWorld().strikeLightningEffect(p.getTargetBlockExact(32) == null ? p.getLocation().add(p.getLocation().getDirection().multiply(8)) : p.getTargetBlockExact(32).getLocation());
            case "REGENERATION" -> p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 1));
            case "FROST" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 300, 1));
            case "FEATHER" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 400, 0));
            case "HASTE" -> p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 400, 2));
            case "STRENGTH" -> p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 300, 1));
            case "HEART" -> p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 400, 2));
            default -> { return; }
        }
        p.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, p.getLocation().add(0, 1, 0), 35, .5, .7, .5, .04);
    }

    String orbitalPattern(String type) {
        String pattern = plugin.getConfig().getString("unstable.orbitals.patterns." + type.toLowerCase(Locale.ROOT), "RINGS");
        try { return OrbitalPattern.valueOf(pattern.toUpperCase(Locale.ROOT)).name(); }
        catch (IllegalArgumentException ex) { return OrbitalPattern.RINGS.name(); }
    }

    String cycleOrbitalPattern(String type) {
        OrbitalPattern[] patterns = OrbitalPattern.values();
        OrbitalPattern current;
        try { current = OrbitalPattern.valueOf(orbitalPattern(type)); }
        catch (IllegalArgumentException ex) { current = OrbitalPattern.RINGS; }
        OrbitalPattern next = patterns[(current.ordinal() + 1) % patterns.length];
        plugin.getConfig().set("unstable.orbitals.patterns." + type.toLowerCase(Locale.ROOT), next.name());
        plugin.saveConfig();
        return next.name();
    }

    private enum OrbitalPattern { RINGS, DOUBLE_RINGS, FLOWER, ORIGINAL, EVEN }

    int orbitalTntCount() {
        return Math.max(100, Math.min(1000, plugin.getConfig().getInt("unstable.orbitals.tnt-count", 500)));
    }

    int orbitalRingCount() {
        return Math.max(6, Math.min(40, plugin.getConfig().getInt("unstable.orbitals.ring-count", 20)));
    }

    int cycleOrbitalTntCount() {
        int[] values = {100, 250, 500, 750, 1000};
        int current = orbitalTntCount(), index = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) index = i;
        int next = values[(index + 1) % values.length];
        plugin.getConfig().set("unstable.orbitals.tnt-count", next);
        plugin.saveConfig();
        return next;
    }

    int cycleOrbitalRingCount() {
        int[] values = {6, 10, 20, 30, 40};
        int current = orbitalRingCount(), index = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) index = i;
        int next = values[(index + 1) % values.length];
        plugin.getConfig().set("unstable.orbitals.ring-count", next);
        plugin.saveConfig();
        return next;
    }

    int orbitalSpawnPerTick() {
        // Giới hạn cứng để tránh cấu hình cao tạo quá nhiều TNT trong một tick.
        return Math.max(1, Math.min(40, plugin.getConfig().getInt("unstable.orbitals.spawn-per-tick", 40)));
    }

    int cycleOrbitalSpawnPerTick() {
        int[] values = {10, 20, 30, 40};
        int current = orbitalSpawnPerTick(), index = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) index = i;
        int next = values[(index + 1) % values.length];
        plugin.getConfig().set("unstable.orbitals.spawn-per-tick", next);
        plugin.saveConfig();
        return next;
    }

    private List<Vector> orbitalOffsets(String pattern) {
        int count = orbitalTntCount();
        int rings = orbitalRingCount();
        List<Vector> offsets = new ArrayList<>(count);
        String selected = pattern == null ? "RINGS" : pattern.toUpperCase(Locale.ROOT);

        switch (selected) {
            case "DOUBLE_RINGS" -> {
                int pointsPerRing = (count + 1) / 2;
                for (int i = 0; i < count; i++) {
                    int ring = i & 1;
                    int point = i / 2;
                    double radius = ring == 0 ? 3.5 : 7.0;
                    double angle = Math.PI * 2.0 * point / pointsPerRing + ring * Math.PI / pointsPerRing;
                    offsets.add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                }
            }
            case "FLOWER" -> {
                // Phân bố theo cánh hoa; số điểm luôn đúng bằng cấu hình TNT.
                for (int i = 0; i < count; i++) {
                    double angle = Math.PI * 2.0 * i / count;
                    double petal = 0.5 + 0.5 * Math.cos(8.0 * angle);
                    double radius = 2.0 + petal * 6.0;
                    offsets.add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                }
            }
            case "EVEN" -> {
                // Lưới vuông cân tâm, mở rộng theo căn bậc hai của tổng TNT.
                int side = (int) Math.ceil(Math.sqrt(count));
                double center = (side - 1) / 2.0;
                for (int i = 0; i < count; i++) {
                    int x = i % side;
                    int z = i / side;
                    offsets.add(new Vector((x - center) * 2.5, 0, (z - center) * 2.5));
                }
            }
            case "ORIGINAL" -> {
                // Mẫu ngẫu nhiên trải rộng theo quy mô đợt, tránh dồn 1.000 TNT vào một điểm.
                double radius = Math.max(5.0, Math.sqrt(count) * 0.48);
                for (int i = 0; i < count; i++) {
                    double angle = ThreadLocalRandom.current().nextDouble(0.0, Math.PI * 2.0);
                    double distance = Math.sqrt(ThreadLocalRandom.current().nextDouble()) * radius;
                    offsets.add(new Vector(Math.cos(angle) * distance, 0, Math.sin(angle) * distance));
                }
            }
            case "RINGS" -> {
                // Fairyzz layout: concentric rings expanding by four blocks per ring.
                int pointsPerRing = (count + rings - 1) / rings;
                for (int i = 0; i < count; i++) {
                    int ring = i % rings;
                    int point = i / rings;
                    double radius = (ring + 1) * 4.0;
                    double angle = Math.PI * 2.0 * point / pointsPerRing + ring * 0.11;
                    offsets.add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                }
            }
            default -> {
                int pointsPerRing = (count + rings - 1) / rings;
                for (int i = 0; i < count; i++) {
                    int ring = i % rings;
                    int point = i / rings;
                    double radius = (ring + 1) * 4.0;
                    double angle = Math.PI * 2.0 * point / pointsPerRing + ring * 0.11;
                    offsets.add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                }
            }
        }
        return offsets;
    }

    private void addOrbitalRing(List<Vector> offsets, double radius, int points) {
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0 * i / points;
            offsets.add(new Vector(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
        }
    }

    private void spawnOrbitalTnt(Player player, Location target, String pattern, int height, int fuse, float yield) {
        spawnOrbitalTnt(player, target, pattern, height, fuse, yield, false);
    }

    private void spawnOrbitalTnt(Player player, Location target, String pattern, int height,
                                 int fuse, float yield, boolean centerCharge) {
        World world = target.getWorld();
        if (world == null) return;
        if (activeOrbitalTntTasks >= 2) {
            player.sendMessage("§cOrbital đang có 2 đợt TNT hoạt động. Hãy đợi một đợt kết thúc.");
            return;
        }
        List<Vector> offsets = orbitalOffsets(pattern);
        if (centerCharge) offsets.add(0, new Vector(0, 0, 0));
        int perTick = Math.max(1, Math.min(40, orbitalSpawnPerTick()));
        activeOrbitalTntTasks++;
        new org.bukkit.scheduler.BukkitRunnable() {
            private int index;
            private boolean released;
            private void finish() {
                if (released) return;
                released = true;
                activeOrbitalTntTasks = Math.max(0, activeOrbitalTntTasks - 1);
                cancel();
            }
            @Override
            public void run() {
                try {
                    if (!player.isOnline() || !player.getWorld().equals(world)) {
                        finish();
                        return;
                    }
                    int spawnedThisTick = 0;
                    while (index < offsets.size() && spawnedThisTick < perTick) {
                        Vector offset = offsets.get(index);
                        Location at = target.clone().add(offset).add(0, height, 0);
                        if (at.getY() < world.getMinHeight() + 1
                                || at.getY() >= world.getMaxHeight() - 1
                                || !world.getWorldBorder().isInside(at)
                                || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                            index++;
                            continue;
                        }
                        if (!reserveOrbitalSpawn()) break;
                        index++;
                        TNTPrimed tnt = world.spawn(at, TNTPrimed.class);
                        tnt.setFuseTicks(fuse + ((index - 1) / perTick) * 2);
                        tnt.setYield(yield);
                        tnt.setSource(player);
                        spawnedThisTick++;
                    }
                    if (index >= offsets.size()) finish();
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("Orbital Nuke task stopped safely: " + ex.getMessage());
                    finish();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void useMinecartCannon(Player player) {
        World world = player.getWorld();
        Block targetBlock = player.getTargetBlockExact(96);
        Location target = targetBlock == null
            ? player.getLocation().add(player.getLocation().getDirection().multiply(36))
            : targetBlock.getLocation().add(0.5, 1.0, 0.5);

        List<Location> portals = new ArrayList<>(50);
        Location origin = player.getLocation().clone();
        for (int i = 0; i < 50; i++) {
            double angle = Math.PI * 2.0 * i / 50.0;
            Location portal = origin.clone().add(Math.cos(angle) * 13.0, 20.0, Math.sin(angle) * 13.0);
            portals.add(portal);
            if (world.isChunkLoaded(portal.getBlockX() >> 4, portal.getBlockZ() >> 4)) {
                world.spawnParticle(Particle.PORTAL, portal, 34, 0.65, 1.0, 0.65, 0.08);
                world.spawnParticle(Particle.REVERSE_PORTAL, portal, 12, 0.45, 0.8, 0.45, 0.04);
                world.playSound(portal, Sound.BLOCK_PORTAL_TRAVEL, 0.35f, 0.75f);
            }
        }

        int duration = Math.max(5, Math.min(45,
            plugin.getConfig().getInt("unstable.rods.minecart-duration-seconds", 45)));
        int perSecond = Math.max(1, Math.min(30,
            plugin.getConfig().getInt("unstable.rods.minecarts-per-second", 30)));
        int maxActive = Math.max(20, Math.min(200,
            plugin.getConfig().getInt("unstable.rods.minecart-max-active", 120)));
        player.sendMessage(Component.text("Minecart Cannon: 50 cổng đã mở. Bắn " + perSecond
            + " TNT minecart/giây trong " + duration + " giây.", NamedTextColor.GOLD));

        new org.bukkit.scheduler.BukkitRunnable() {
            private int elapsedTicks;
            private int spawnAccumulator;
            private int spawned;

            @Override
            public void run() {
                if (!player.isOnline() || !player.getWorld().equals(world) || elapsedTicks >= duration * 20) {
                    player.sendMessage(Component.text("Minecart Cannon kết thúc · đã phóng " + spawned + " minecart.",
                        NamedTextColor.GOLD));
                    cancel();
                    return;
                }

                spawnAccumulator += perSecond;
                while (spawnAccumulator >= 20) {
                    spawnAccumulator -= 20;
                    if (activeMinecartOwners.size() >= maxActive) continue;
                    Location portal = portals.get(ThreadLocalRandom.current().nextInt(portals.size()));
                    if (!world.isChunkLoaded(portal.getBlockX() >> 4, portal.getBlockZ() >> 4)) continue;
                    Entity entity = world.spawnEntity(portal, EntityType.TNT_MINECART);
                    if (!(entity instanceof ExplosiveMinecart cart)) {
                        entity.remove();
                        continue;
                    }
                    cart.getPersistentDataContainer().set(minecartOwnerKey, PersistentDataType.STRING,
                        player.getUniqueId().toString());
                    Vector direction = target.toVector().subtract(portal.toVector());
                    if (direction.lengthSquared() < 0.01) direction = player.getLocation().getDirection();
                    cart.setVelocity(direction.normalize().multiply(1.8));
                    cart.setFuseTicks(80);
                    activeMinecartOwners.put(cart.getUniqueId(), player.getUniqueId());
                    UUID cartId = cart.getUniqueId();
                    plugin.getServer().getScheduler().runTaskLater(plugin,
                        () -> activeMinecartOwners.remove(cartId), 84L);
                    spawned++;
                }
                elapsedTicks++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMinecartBlockCollision(VehicleBlockCollisionEvent event) {
        if (event.getVehicle() instanceof ExplosiveMinecart cart
                && cart.getPersistentDataContainer().has(minecartOwnerKey, PersistentDataType.STRING)) {
            cart.explode();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMinecartEntityCollision(VehicleEntityCollisionEvent event) {
        if (event.getVehicle() instanceof ExplosiveMinecart cart
                && cart.getPersistentDataContainer().has(minecartOwnerKey, PersistentDataType.STRING)) {
            cart.explode();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectMinecartOwnerAndArmy(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof ExplosiveMinecart cart)) return;
        String rawOwner = cart.getPersistentDataContainer().get(minecartOwnerKey, PersistentDataType.STRING);
        if (rawOwner == null) return;
        try {
            if (bots.isOwnedEntity(UUID.fromString(rawOwner), event.getEntity())) event.setCancelled(true);
        } catch (IllegalArgumentException ignored) {
            // Minecart metadata không hợp lệ: không áp dụng bảo vệ sai chủ sở hữu.
        }
    }

    private void spawnOrbitalStab(Player player, Location target) {
        World world = target.getWorld();
        if (world == null) return;
        if (activeOrbitalTntTasks >= 2) {
            player.sendMessage("§cOrbital đang có 2 đợt TNT hoạt động. Hãy đợi một đợt kết thúc.");
            return;
        }

        // Fairyzz Stab: khoan một cột TNT liên tục từ mặt đất xuống tận bedrock.
        Location ground = target.clone();
        while (ground.getBlockY() > world.getMinHeight() + 1 && ground.getBlock().isPassable()) {
            ground.subtract(0, 1, 0);
        }
        ground.add(0, 1, 0);

        List<Location> column = new ArrayList<>();
        for (int y = ground.getBlockY(); y >= world.getMinHeight() + 1; y -= 2) {
            column.add(new Location(world, ground.getX() + 0.3, y, ground.getZ() + 0.3));
            column.add(new Location(world, ground.getX() - 0.3, y, ground.getZ() - 0.3));
        }

        int perTick = Math.max(1, Math.min(40, orbitalSpawnPerTick()));
        activeOrbitalTntTasks++;
        new org.bukkit.scheduler.BukkitRunnable() {
            private int index;
            private boolean released;
            private void finish() {
                if (released) return;
                released = true;
                activeOrbitalTntTasks = Math.max(0, activeOrbitalTntTasks - 1);
                cancel();
            }
            @Override public void run() {
                try {
                    if (!player.isOnline() || !player.getWorld().equals(world)) {
                        finish();
                        return;
                    }
                    int spawned = 0;
                    while (index < column.size() && spawned < perTick) {
                        Location at = column.get(index);
                        if (at.getY() < world.getMinHeight() + 1
                                || at.getY() >= world.getMaxHeight() - 1
                                || !world.getWorldBorder().isInside(at)
                                || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                            index++;
                            continue;
                        }
                        if (!reserveOrbitalSpawn()) break;
                        index++;
                        TNTPrimed tnt = world.spawn(at, TNTPrimed.class);
                        tnt.setFuseTicks(0);
                        tnt.setYield(8.0f);
                        tnt.setSource(player);
                        spawned++;
                    }
                    if (index >= column.size()) finish();
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("Orbital Stab task stopped safely: " + ex.getMessage());
                    finish();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void spawnOrbitalWither(Player player, Location target) {
        World world = target.getWorld();
        if (world == null) return;

        // Fairyzz Wither Cannon: bắn loạt skull từ trên cao trong 30 giây,
        // khóa mục tiêu gần nhất trong bán kính 48 block và tuyệt đối bỏ qua người bắn.
        UUID casterId = player.getUniqueId();
        int interval = 8;
        int durationTicks = 600;
        int skullsPerWave = 3;
        double trackRangeSquared = 48.0 * 48.0;
        double speed = 1.2;
        boolean charged = true;

        new org.bukkit.scheduler.BukkitRunnable() {
            private int elapsed;
            private UUID preyId;
            private Location huntFrom = target.clone();

            @Override
            public void run() {
                if (!player.isOnline() || !player.getWorld().equals(world) || elapsed >= durationTicks) {
                    cancel();
                    return;
                }

                Player prey = null;
                if (preyId != null) {
                    Player locked = Bukkit.getPlayer(preyId);
                    if (isOrbitalWitherTarget(locked, casterId)) {
                        prey = locked;
                    } else {
                        preyId = null;
                    }
                }
                if (prey == null) {
                    double nearest = trackRangeSquared;
                    for (Player candidate : world.getPlayers()) {
                        if (!isOrbitalWitherTarget(candidate, casterId)) continue;
                        double distance = candidate.getLocation().distanceSquared(huntFrom);
                        if (distance < nearest) {
                            nearest = distance;
                            prey = candidate;
                        }
                    }
                    if (prey != null) preyId = prey.getUniqueId();
                }

                Location aim = prey != null ? prey.getLocation().clone().add(0, 1, 0) : target;
                if (prey != null) huntFrom = prey.getLocation().clone();
                for (int i = 0; i < skullsPerWave; i++) {
                    double spreadX = ThreadLocalRandom.current().nextDouble(-8.0, 8.0);
                    double spreadZ = ThreadLocalRandom.current().nextDouble(-8.0, 8.0);
                    Location spawn = aim.clone().add(spreadX, 28.0, spreadZ);
                    if (spawn.getY() < world.getMinHeight() + 1
                            || spawn.getY() >= world.getMaxHeight() - 1
                            || !world.getWorldBorder().isInside(spawn)
                            || !world.isChunkLoaded(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4)) continue;

                    Vector direction = prey == null
                        ? new Vector(0, -1, 0)
                        : aim.toVector().subtract(spawn.toVector());
                    if (direction.lengthSquared() < 0.001) direction = new Vector(0, -1, 0);
                    direction.normalize();

                    WitherSkull skull = world.spawn(spawn, WitherSkull.class);
                    skull.setShooter(player);
                    skull.setCharged(charged);
                    skull.setYield(1.0f);
                    skull.setBounce(false);
                    skull.setInvulnerable(true);
                    skull.setVelocity(direction.multiply(speed));
                }
                elapsed += interval;
            }
        }.runTaskTimer(plugin, 0L, interval);
    }

    private boolean isOrbitalWitherTarget(Player candidate, UUID casterId) {
        return candidate != null && candidate.isOnline() && candidate.isValid()
            && !candidate.isDead() && candidate.getHealth() > 0.0
            && candidate.getGameMode() != GameMode.SPECTATOR
            && !candidate.getUniqueId().equals(casterId);
    }

    private void useCannon(Player p, String type) {
        Block targetBlock = p.getTargetBlockExact(96);
        Location target = targetBlock == null
            ? p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(32))
            : targetBlock.getLocation().add(0.5, 1.0, 0.5);
        switch (type.toLowerCase(Locale.ROOT)) {
            case "nuke" -> spawnOrbitalTnt(p, target, orbitalPattern("nuke"), 80, 160, 6.0f, true);
            case "stab" -> spawnOrbitalStab(p, target);
            case "wither" -> spawnOrbitalWither(p, target);
            case "null_pearl" -> bots.summonNetherArmy(p, 3, target);
            case "farlands" -> spawnOrbitalTnt(p, target, orbitalPattern("nuke"), 80, 160, 6.0f, true);
            case "pearl_tnt" -> spawnOrbitalTnt(p, target, "FLOWER", 24, 50, 4.0f);
            case "portal" -> useMinecartCannon(p);
            case "wind" -> {
                World world = target.getWorld();
                int affected = 0;
                for (Entity entity : world.getNearbyEntities(target, 9, 7, 9)) {
                    if (!(entity instanceof LivingEntity living) || entity.equals(p)) continue;
                    Vector away = entity.getLocation().toVector().subtract(target.toVector());
                    if (away.lengthSquared() < 0.01) away = p.getLocation().getDirection();
                    living.setVelocity(away.normalize().multiply(1.25).setY(1.15));
                    affected++;
                }
                world.spawnParticle(Particle.CLOUD, target, 90, 3.0, 1.5, 3.0, .18);
                world.playSound(target, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.4f, .55f);
                p.sendMessage("§bWind Orbital: đã hất văng " + affected + " thực thể.");
            }
            case "soul" -> {
                World world = target.getWorld();
                Player victim = world.getNearbyEntities(target, 12, 8, 12,
                        entity -> entity instanceof Player other && !other.equals(p))
                    .stream().filter(Player.class::isInstance).map(Player.class::cast).findFirst().orElse(null);
                int count = Math.max(2, Math.min(12, plugin.getConfig().getInt("unstable.orbitals.soul-count", 6)));
                List<Entity> spawned = new ArrayList<>();
                for (int n = 0; n < count; n++) {
                    double angle = Math.PI * 2.0 * n / count;
                    Location at = target.clone().add(Math.cos(angle) * 2.5, 1, Math.sin(angle) * 2.5);
                    if (at.getY() < world.getMinHeight() + 1 || at.getY() >= world.getMaxHeight() - 1
                            || !world.getWorldBorder().isInside(at)
                            || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
                    if (activeOrbitalMobs >= 40) break;
                    Vex vex = world.spawn(at, Vex.class);
                    if (victim != null) vex.setTarget(victim);
                    spawned.add(vex);
                    activeOrbitalMobs++;
                }
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    spawned.forEach(entity -> { if (entity.isValid()) entity.remove(); });
                    activeOrbitalMobs = Math.max(0, activeOrbitalMobs - spawned.size());
                }, 600L);
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, target, 80, 1.5, 1.0, 1.5, .04);
                world.playSound(target, Sound.BLOCK_PORTAL_TRAVEL, 1.0f, .8f);
            }
            case "mob" -> {
                World world = target.getWorld();
                Player victim = world.getNearbyEntities(target, 14, 8, 14,
                        entity -> entity instanceof Player other && !other.equals(p))
                    .stream().filter(Player.class::isInstance).map(Player.class::cast).findFirst().orElse(null);
                int count = Math.max(1, Math.min(3, plugin.getConfig().getInt("unstable.orbitals.warden-count", 2)));
                List<Entity> spawned = new ArrayList<>();
                for (int n = 0; n < count; n++) {
                    Location at = target.clone().add(n - (count - 1) / 2.0, 0, 0);
                    if (at.getY() < world.getMinHeight() + 1 || at.getY() >= world.getMaxHeight() - 1
                            || !world.getWorldBorder().isInside(at)
                            || !world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
                    if (activeOrbitalMobs >= 40) break;
                    Warden warden = world.spawn(at, Warden.class);
                    if (victim != null) warden.setTarget(victim);
                    spawned.add(warden);
                    activeOrbitalMobs++;
                }
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    spawned.forEach(entity -> { if (entity.isValid()) entity.remove(); });
                    activeOrbitalMobs = Math.max(0, activeOrbitalMobs - spawned.size());
                }, 1200L);
                world.spawnParticle(Particle.SCULK_SOUL, target, 60, 1.2, .8, 1.2, .05);
            }
            case "railgun" -> {
                Vector direction = target.toVector().subtract(p.getEyeLocation().toVector());
                if (direction.lengthSquared() < .01) direction = p.getLocation().getDirection();
                Arrow arrow = target.getWorld().spawn(p.getEyeLocation().add(direction.clone().normalize().multiply(1.2)), Arrow.class);
                arrow.setShooter(p);
                arrow.setCritical(true);
                arrow.setDamage(18.0);
                arrow.setVelocity(direction.normalize().multiply(4.0));
                target.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THROW, 1.0f, .65f);
            }
            case "mafia" -> {
                Player victim = target.getWorld().getNearbyEntities(target, 5, 4, 5,
                        entity -> entity instanceof Player other && !other.equals(p))
                    .stream().filter(Player.class::isInstance).map(Player.class::cast).findFirst().orElse(null);
                if (victim == null) { p.sendMessage("§cMafia Rod: không có mục tiêu người chơi gần điểm ngắm."); break; }
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 6));
                victim.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 100, 1));
                victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0));
                victim.setVelocity(new Vector(0, -.35, 0));
                victim.getWorld().spawnParticle(Particle.SMOKE, victim.getLocation().add(0, 1, 0), 45, .7, .8, .7, .03);
            }
            case "portal_stasis" -> {
                World world = target.getWorld();
                world.spawnParticle(Particle.PORTAL, target, 100, 1.0, 1.5, 1.0, .08);
                world.playSound(target, Sound.BLOCK_PORTAL_TRAVEL, 1.2f, .8f);
                Player victim = world.getNearbyEntities(target, 5, 4, 5,
                        entity -> entity instanceof Player other && !other.equals(p))
                    .stream().filter(Player.class::isInstance).map(Player.class::cast).findFirst().orElse(null);
                if (victim != null) {
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 5));
                    victim.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 60, 0));
                }
            }
            case "dog" -> {
                World world = target.getWorld();
                Player victim = null;
                double nearest = 48.0 * 48.0;
                for (Player candidate : world.getPlayers()) {
                    if (candidate.equals(p) || !candidate.isOnline() || candidate.isDead()
                            || candidate.getGameMode() == GameMode.SPECTATOR) continue;
                    double distance = candidate.getLocation().distanceSquared(target);
                    if (distance < nearest) {
                        nearest = distance;
                        victim = candidate;
                    }
                }

                // Fairyzz Dog Cannon: 50 sói đã thuần hóa, Speed II, Strength II và giáp sói.
                int count = Math.max(1, Math.min(50,
                    plugin.getConfig().getInt("unstable.orbitals.dog-count", 50)));
                int spawned = 0;
                for (int i = 0; i < count; i++) {
                    double angle = ThreadLocalRandom.current().nextDouble(0.0, Math.PI * 2.0);
                    double distance = Math.sqrt(ThreadLocalRandom.current().nextDouble()) * 5.0;
                    double x = target.getX() + Math.cos(angle) * distance;
                    double z = target.getZ() + Math.sin(angle) * distance;
                    Location spawn = new Location(world, x, target.getY(), z);

                    while (spawn.getBlockY() > world.getMinHeight() + 1
                            && spawn.getBlock().isPassable()) {
                        spawn.subtract(0, 1, 0);
                    }
                    spawn.add(0, 1, 0);
                    if (spawn.getY() >= world.getMaxHeight() - 1
                            || !world.getWorldBorder().isInside(spawn)
                            || !world.isChunkLoaded(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4)
                            || spawn.getBlock().isLiquid()) continue;

                    Wolf wolf = world.spawn(spawn, Wolf.class);
                    wolf.setTamed(true);
                    wolf.setOwner(p);
                    wolf.setSitting(false);
                    wolf.setCollarColor(DyeColor.RED);
                    if (wolf.getEquipment() != null) {
                        wolf.getEquipment().setItem(EquipmentSlot.BODY, new ItemStack(Material.WOLF_ARMOR));
                    }
                    wolf.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 2400, 1));
                    wolf.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 2400, 1));
                    if (victim != null) wolf.setTarget(victim);
                    spawned++;
                }
                p.sendMessage("§cDog Cannon: đã triệu hồi " + spawned + "/50 sói chiến đấu.");
                if (spawned == 0) p.sendMessage("§cKhông thể triệu hồi Dog Cannon tại vị trí mục tiêu.");
            }
            default -> { }
        }
        p.getWorld().spawnParticle(Particle.FLAME, p.getLocation().add(0, 1, 0), 40, .5, .5, .5, .08);
    }
}
