package vn.panel;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ServerPanel extends JavaPlugin implements Listener {

    enum Cat {
        HOME("Trang chủ", Material.OAK_DOOR), COMBAT("Chiến đấu", Material.IRON_SWORD),
        WORLD("Thế giới", Material.GRASS_BLOCK), PLAYERS("Người chơi", Material.PLAYER_HEAD),
        BOTS("Bot", Material.ZOMBIE_HEAD);
        final String title; final Material icon;
        Cat(String t, Material i) { title = t; icon = i; }
    }

    enum Feature {
        NO_ELYTRA(Cat.COMBAT, Material.ELYTRA, "Cấm elytra", "Không thể bay lượn"),
        NO_BED(Cat.COMBAT, Material.RED_BED, "Cấm nổ giường", "Ở Nether và End"),
        NO_CRYSTAL(Cat.COMBAT, Material.END_CRYSTAL, "Cấm crystal và anchor", "Không thể kích nổ"),
        NO_MACE(Cat.COMBAT, Material.MACE, "Cấm mace", "Mace không gây sát thương"),
        NO_TOTEM(Cat.COMBAT, Material.TOTEM_OF_UNDYING, "Cấm totem", "Totem không cứu mạng"),
        NO_PVP(Cat.COMBAT, Material.SHIELD, "Tắt PvP", "Người chơi không đánh nhau"),
        COMBAT_LOG(Cat.COMBAT, Material.IRON_DOOR, "Combat log", "Thoát khi giao chiến sẽ chết", "giây", 10, 15, 30, 60),
        PEARL(Cat.COMBAT, Material.ENDER_PEARL, "Hồi chiêu ngọc ender", "Chờ giữa 2 lần ném", "giây", 5, 10, 20, 30),
        DAMAGE_CAP(Cat.COMBAT, Material.ANVIL, "Giới hạn sát thương", "Trước khi tính giáp", "máu", 10, 14, 20, 30),

        NO_CREEPER(Cat.WORLD, Material.CREEPER_HEAD, "Creeper không phá", "Nổ không mất block"),
        NO_TNT(Cat.WORLD, Material.TNT, "TNT không phá", "Nổ không mất block"),
        NO_ENDERMAN(Cat.WORLD, Material.ENDER_EYE, "Enderman không bưng", "Giữ nguyên địa hình"),
        NO_PHANTOM(Cat.WORLD, Material.PHANTOM_MEMBRANE, "Tắt phantom", "Phantom không xuất hiện"),
        NO_TRAMPLE(Cat.WORLD, Material.FARMLAND, "Chống giẫm ruộng", "Đất trồng không bị hỏng"),
        NO_RAIN(Cat.WORLD, Material.SUNFLOWER, "Không mưa", "Trời luôn quang"),
        LOCK_NETHER(Cat.WORLD, Material.NETHERRACK, "Khóa Nether", "Không qua cổng Nether"),
        LOCK_END(Cat.WORLD, Material.END_STONE, "Khóa End", "Không qua cổng End"),

        KEEP_INV(Cat.PLAYERS, Material.CHEST, "Giữ đồ khi chết", "Giữ cả kinh nghiệm"),
        HEADS(Cat.PLAYERS, Material.PLAYER_HEAD, "Rớt đầu người chơi", "Khi bị người khác giết"),
        DEATH_POS(Cat.PLAYERS, Material.COMPASS, "Báo tọa độ chết", "Chỉ người chết thấy"),
        NO_HUNGER(Cat.PLAYERS, Material.COOKED_BEEF, "Không đói", "Thanh đói không giảm"),
        NO_FALL(Cat.PLAYERS, Material.FEATHER, "Không sát thương rơi", "Rơi không mất máu"),
        NIGHT_VISION(Cat.PLAYERS, Material.GOLDEN_CARROT, "Nhìn trong đêm", "Hiệu ứng cho mọi người"),
        WELCOME(Cat.PLAYERS, Material.OAK_SIGN, "Lời chào", "Chào người vào server");

        final Cat cat; final Material icon; final String title, info, unit; final int[] values;
        Feature(Cat c, Material i, String t, String d) { this(c, i, t, d, null); }
        Feature(Cat c, Material i, String t, String d, String u, int... v) {
            cat = c; icon = i; title = t; info = d; unit = u; values = v;
        }
    }

    static final class Panel implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Object> slots = new HashMap<>();
        @Override public Inventory getInventory() { return inv; }
    }

    static final class View {
        Cat cat = Cat.HOME;
        int page, filter; // 0 tất cả, 1 bật, 2 tắt, 3 yêu thích
        String search = "";
    }

    private static final int[] CAT_SLOTS = {0, 9, 18, 27, 36};
    private static final String[] FILTERS = {"Tất cả", "Đang bật", "Đang tắt", "Yêu thích"};
    private final Map<UUID, View> views = new HashMap<>();
    private final Set<UUID> searching = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> tagged = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
    }

    private boolean on(Feature f) { return getConfig().getBoolean("features." + f.name() + ".on"); }

    private int value(Feature f) { return getConfig().getInt("features." + f.name() + ".value", f.values[1]); }

    private Set<String> favorites(Player p) {
        return new HashSet<>(getConfig().getStringList("favorites." + p.getUniqueId()));
    }

    private Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ---------- Giao diện ----------

    @Override
    public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command cmd,
                             String label, String[] args) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private void put(Panel panel, int slot, Object action, Material type, String name,
                     boolean glow, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(text(name, NamedTextColor.LIGHT_PURPLE));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) lines.add(text(l, NamedTextColor.GRAY));
        meta.lore(lines);
        meta.setEnchantmentGlintOverride(glow);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        panel.inv.setItem(slot, item);
        if (action != null) panel.slots.put(slot, action);
    }

    private void open(Player p) {
        View v = views.computeIfAbsent(p.getUniqueId(), k -> new View());
        Set<String> fav = favorites(p);
        long active = Arrays.stream(Feature.values()).filter(this::on).count();
        Panel panel = new Panel();
        String title = v.search.isEmpty() ? v.cat.title : "Tìm: " + v.search;
        panel.inv = Bukkit.createInventory(panel, 54, Component.text("Panel » " + title));

        for (int i = 0; i < Cat.values().length; i++) {
            Cat c = Cat.values()[i];
            put(panel, CAT_SLOTS[i], c, c.icon, c.title, c == v.cat, "Bấm để mở");
        }
        for (int row = 0; row < 6; row++) put(panel, row * 9 + 1, null, Material.GRAY_STAINED_GLASS_PANE, " ", false);

        put(panel, 4, null, Material.BEACON, "Server Panel", false,
            active + "/" + Feature.values().length + " chức năng đang bật",
            String.format("TPS %.1f", Math.min(20.0, getServer().getTPS()[0])),
            getServer().getOnlinePlayers().size() + " người online");
        put(panel, 7, "search", Material.SPYGLASS, "Tìm chức năng", false,
            "Bấm rồi gõ vào chat", "Chuột phải: xóa tìm kiếm");
        put(panel, 8, "close", Material.BARRIER, "Đóng", false);

        List<Object> list = new ArrayList<>();
        if (v.cat == Cat.BOTS && v.search.isEmpty()) {
            var section = getConfig().getConfigurationSection("bot-buttons");
            if (section != null) list.addAll(section.getKeys(false));
        } else {
            for (Feature f : Feature.values()) {
                boolean match;
                if (!v.search.isEmpty()) match = (f.title + " " + f.info).toLowerCase().contains(v.search);
                else if (v.cat == Cat.HOME) match = fav.contains(f.name());
                else match = f.cat == v.cat;
                if (v.filter == 1) match &= on(f);
                if (v.filter == 2) match &= !on(f);
                if (v.filter == 3) match &= fav.contains(f.name());
                if (match) list.add(f);
            }
        }

        int perPage = 28;
        int pages = Math.max(1, (list.size() + perPage - 1) / perPage);
        v.page = Math.min(v.page, pages - 1);
        for (int i = v.page * perPage, n = 0; i < list.size() && n < perPage; i++, n++) {
            int slot = (n / 7 + 1) * 9 + 2 + n % 7;
            if (list.get(i) instanceof Feature f) {
                List<String> lore = new ArrayList<>(List.of(f.info,
                    on(f) ? "● ĐANG BẬT" : "○ ĐANG TẮT"));
                if (f.values.length > 0) lore.add("Mức: " + value(f) + " " + f.unit);
                lore.add("Trái: bật/tắt");
                if (f.values.length > 0) lore.add("Phải: đổi mức");
                lore.add("Shift: " + (fav.contains(f.name()) ? "bỏ yêu thích" : "yêu thích"));
                put(panel, slot, f, f.icon, (fav.contains(f.name()) ? "★ " : "") + f.title,
                    on(f), lore.toArray(String[]::new));
            } else {
                String name = (String) list.get(i);
                put(panel, slot, "bot:" + name, Material.ZOMBIE_HEAD, name, false,
                    "/" + getConfig().getString("bot-buttons." + name));
            }
        }
        if (list.isEmpty()) {
            put(panel, 22, null, Material.PAPER, "Chưa có gì ở đây", false,
                "Shift + bấm một chức năng để yêu thích");
        }

        put(panel, 47, "prev", Material.ARROW, "Trang trước", false);
        put(panel, 49, "filter", Material.HOPPER, "Lọc: " + FILTERS[v.filter], false, "Bấm để đổi");
        put(panel, 51, "next", Material.ARROW, "Trang sau", false, "Trang " + (v.page + 1) + "/" + pages);
        p.openInventory(panel.inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Panel panel)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("panel.admin")) return;
        Object action = panel.slots.get(e.getRawSlot());
        if (action == null) return;
        View v = views.computeIfAbsent(p.getUniqueId(), k -> new View());
        boolean shift = e.isShiftClick(), right = e.isRightClick();

        getServer().getScheduler().runTask(this, () -> {
            if (action instanceof Cat c) {
                v.cat = c; v.page = 0; v.search = ""; v.filter = 0;
            } else if (action instanceof Feature f) {
                if (shift) {
                    Set<String> fav = favorites(p);
                    if (!fav.remove(f.name())) fav.add(f.name());
                    getConfig().set("favorites." + p.getUniqueId(), new ArrayList<>(fav));
                } else if (right && f.values.length > 0) {
                    int i = 0;
                    while (i < f.values.length && f.values[i] != value(f)) i++;
                    getConfig().set("features." + f.name() + ".value", f.values[(i + 1) % f.values.length]);
                } else {
                    getConfig().set("features." + f.name() + ".on", !on(f));
                    applyNow(f);
                }
                saveConfig();
            } else if (action.equals("search")) {
                if (right) { v.search = ""; }
                else {
                    p.closeInventory();
                    searching.add(p.getUniqueId());
                    p.sendMessage(text("Gõ từ cần tìm vào chat:", NamedTextColor.YELLOW));
                    return;
                }
            } else if (action.equals("close")) { p.closeInventory(); return; }
            else if (action.equals("prev")) v.page = Math.max(0, v.page - 1);
            else if (action.equals("next")) v.page++;
            else if (action.equals("filter")) { v.filter = (v.filter + 1) % FILTERS.length; v.page = 0; }
            else if (action instanceof String s && s.startsWith("bot:")) {
                p.closeInventory();
                p.performCommand(getConfig().getString("bot-buttons." + s.substring(4), "vexbot"));
                return;
            }
            open(p);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Panel) e.setCancelled(true);
    }

    @EventHandler
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (!searching.remove(p.getUniqueId())) return;
        e.setCancelled(true);
        String query = PlainTextComponentSerializer.plainText().serialize(e.message()).trim().toLowerCase();
        getServer().getScheduler().runTask(this, () -> {
            View v = views.computeIfAbsent(p.getUniqueId(), k -> new View());
            v.search = query; v.page = 0; v.filter = 0;
            open(p);
        });
    }

    // ---------- Chức năng ----------

    private void applyNow(Feature f) {
        if (f == Feature.NO_RAIN && on(f)) getServer().getWorlds().forEach(w -> w.setStorm(false));
        if (f == Feature.NIGHT_VISION) getServer().getOnlinePlayers().forEach(this::nightVision);
    }

    private void nightVision(Player p) {
        if (on(Feature.NIGHT_VISION)) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION,
                PotionEffect.INFINITE_DURATION, 0, true, false));
        } else {
            PotionEffect current = p.getPotionEffect(PotionEffectType.NIGHT_VISION);
            if (current != null && current.isInfinite()) p.removePotionEffect(PotionEffectType.NIGHT_VISION);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        nightVision(e.getPlayer());
        if (on(Feature.WELCOME)) {
            e.getPlayer().sendMessage(text("Chào mừng " + e.getPlayer().getName() + "!", NamedTextColor.GOLD));
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        getServer().getScheduler().runTaskLater(this, () -> nightVision(e.getPlayer()), 2L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (on(Feature.NO_ELYTRA) && e.isGliding() && e.getEntity() instanceof Player) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        var block = e.getClickedBlock();
        if (block == null) return;
        if (e.getAction() == Action.PHYSICAL) {
            if (on(Feature.NO_TRAMPLE) && block.getType() == Material.FARMLAND) e.setCancelled(true);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        World.Environment env = block.getWorld().getEnvironment();
        if ((on(Feature.NO_BED) && Tag.BEDS.isTagged(block.getType()) && env != World.Environment.NORMAL)
            || (on(Feature.NO_CRYSTAL) && block.getType() == Material.RESPAWN_ANCHOR
                && env != World.Environment.NETHER)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (on(Feature.NO_CRYSTAL) && e.getEntity() instanceof EnderCrystal) e.setCancelled(true);
        if (on(Feature.NO_FALL) && e.getEntity() instanceof Player
                && e.getCause() == EntityDamageEvent.DamageCause.FALL) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity source = e.getDamager();
        if (source instanceof Projectile pr && pr.getShooter() instanceof Entity s) source = s;
        if (on(Feature.NO_MACE) && source instanceof LivingEntity l && e.getDamager() == source
                && l.getEquipment() != null
                && l.getEquipment().getItemInMainHand().getType() == Material.MACE) {
            e.setCancelled(true);
            return;
        }
        if (!(e.getEntity() instanceof Player victim)) return;
        if (source instanceof Player attacker && !attacker.equals(victim)) {
            if (on(Feature.NO_PVP)) { e.setCancelled(true); return; }
            if (on(Feature.COMBAT_LOG)) {
                long until = System.currentTimeMillis() + value(Feature.COMBAT_LOG) * 1000L;
                tagged.put(attacker.getUniqueId(), until);
                tagged.put(victim.getUniqueId(), until);
                attacker.sendActionBar(text("Đang giao chiến, đừng thoát!", NamedTextColor.RED));
                victim.sendActionBar(text("Đang giao chiến, đừng thoát!", NamedTextColor.RED));
            }
        }
        if (on(Feature.DAMAGE_CAP)) e.setDamage(Math.min(e.getDamage(), value(Feature.DAMAGE_CAP)));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        searching.remove(p.getUniqueId());
        Long until = tagged.remove(p.getUniqueId());
        if (on(Feature.COMBAT_LOG) && until != null && until > System.currentTimeMillis()
                && e.getReason() == PlayerQuitEvent.QuitReason.DISCONNECTED) {
            p.setHealth(0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (on(Feature.NO_TOTEM) && e.getEntity() instanceof Player) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPearl(PlayerLaunchProjectileEvent e) {
        if (on(Feature.PEARL) && e.getProjectile() instanceof EnderPearl) {
            getServer().getScheduler().runTask(this,
                () -> e.getPlayer().setCooldown(Material.ENDER_PEARL, value(Feature.PEARL) * 20));
        }
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        if ((on(Feature.NO_CREEPER) && e.getEntity() instanceof Creeper)
            || (on(Feature.NO_TNT) && e.getEntity() instanceof TNTPrimed)) {
            e.blockList().clear();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockChange(EntityChangeBlockEvent e) {
        if (on(Feature.NO_ENDERMAN) && e.getEntity() instanceof Enderman) e.setCancelled(true);
        if (on(Feature.NO_TRAMPLE) && e.getBlock().getType() == Material.FARMLAND) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (on(Feature.NO_PHANTOM) && e.getEntity() instanceof Phantom
                && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onWeather(WeatherChangeEvent e) {
        if (on(Feature.NO_RAIN) && e.toWeatherState()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        var cause = e.getCause();
        if ((on(Feature.LOCK_NETHER) && cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL)
            || (on(Feature.LOCK_END) && cause == PlayerTeleportEvent.TeleportCause.END_PORTAL)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (on(Feature.NO_HUNGER) && e.getEntity() instanceof Player p
                && e.getFoodLevel() < p.getFoodLevel()) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        tagged.remove(p.getUniqueId());
        if (on(Feature.KEEP_INV)) {
            e.setKeepInventory(true);
            e.setKeepLevel(true);
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
        if (on(Feature.HEADS) && p.getKiller() != null && !p.getKiller().equals(p)) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(p);
            head.setItemMeta(meta);
            p.getWorld().dropItemNaturally(p.getLocation(), head);
        }
        if (on(Feature.DEATH_POS)) {
            Location l = p.getLocation();
            p.sendMessage(text("Bạn chết tại " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ()
                + " (" + l.getWorld().getName() + ")", NamedTextColor.YELLOW));
        }
    }
}
