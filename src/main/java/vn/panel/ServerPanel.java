package vn.panel;

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.event.player.*;
import org.bukkit.event.weather.WeatherChangeEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.time.Duration;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.enchantments.Enchantment;

public final class ServerPanel extends JavaPlugin implements Listener, org.bukkit.command.TabCompleter, org.bukkit.plugin.messaging.PluginMessageListener {
    private static final String PANEL_CHANNEL = "kzdtnbotpl:panel";
    private static final String[][] PANEL_STRUCTURES = {
        {"arena_2v1000", "2v1000 Arena"},
        {"black_market", "Black Market"},
        {"bridge_village", "Bridge Village"},
        {"cindercrest_spawn", "Cindercrest Spawn"},
        {"nether_civilization", "Nether Civilization"}
    };

    enum Cat {
        ORBITALS("Orbitals", "item/lightning_rod"), HORNS("Horns", "item/goat_horn"),
        BOTS("Bots", "item/player_head"),
        BOT_TEAMS("Team Bots", "item/shield"),
        DIMENSIONS("Dimensions", "item/ender_eye"), STRUCTURES("Structures", "item/stone_bricks"),
        HOME("Home", "item/oak_door"), COMBAT("Combat", "item/iron_sword"), ITEMS("Items", "item/golden_apple"),
        WORLD("World", "item/wheat_seeds"), PLAYERS("Players", "item/name_tag"), STAFF("Staff", "item/spyglass"),
        PLUGINS("SMP Modes", "item/nether_star");
        final String title, sprite;
        Cat(String t, String s) { title = t; sprite = s; }
    }

    enum Feature {
        ATTRIBUTE_SWAP(Cat.COMBAT, Material.IRON_SWORD, "Hoán đổi thuộc tính", "Theo dõi swap vũ khí trong cùng tick"),
        NO_ELYTRA(Cat.COMBAT, Material.ELYTRA, "Cấm elytra", "Không được trang bị hoặc bay lượn"),
        NO_BREACH_SWAP_HIT(Cat.COMBAT, Material.MACE, "Cấm đổi chùy Breach", "Chặn hit Mace ngay tick vừa đổi slot"),
        NO_BED(Cat.COMBAT, Material.RED_BED, "Cấm nổ giường", "Ở Nether và End"),
        NO_CRYSTAL(Cat.COMBAT, Material.END_CRYSTAL, "Cấm Crystal & Neo", "Chặn đặt/nổ End Crystal và Respawn Anchor"),
        NO_MACE(Cat.COMBAT, Material.MACE, "Cấm mace", "Mace không gây sát thương"),
        NO_TOTEM(Cat.COMBAT, Material.TOTEM_OF_UNDYING, "Cấm totem", "Totem không cứu mạng"),
        NO_PVP(Cat.COMBAT, Material.SHIELD, "Tắt PvP", "Người chơi không đánh nhau"),
        COMBAT_LOG(Cat.COMBAT, Material.IRON_DOOR, "Combat log", "Thoát khi giao chiến sẽ chết", "giây", 10, 15, 30, 60),
        PEARL(Cat.COMBAT, Material.ENDER_PEARL, "Hồi chiêu ngọc ender", "Chờ giữa 2 lần ném", "giây", 5, 10, 20, 30),
        DAMAGE_CAP_SWORD(Cat.COMBAT, Material.DIAMOND_SWORD, "Giới hạn sát thương kiếm", "Sát thương tối đa từ kiếm", "HP", 4, 6, 8, 10, 12, 16),
        DAMAGE_CAP_SPEAR(Cat.COMBAT, Material.TRIDENT, "Giới hạn sát thương giáo", "Sát thương tối đa từ giáo/trident", "HP", 4, 6, 8, 10, 12, 16),
        DAMAGE_CAP_MACE(Cat.COMBAT, Material.MACE, "Giới hạn sát thương chùy", "Sát thương tối đa từ Mace", "HP", 4, 6, 8, 10, 12, 16),
        DAMAGE_CAP_BOW(Cat.COMBAT, Material.BOW, "Giới hạn sát thương cung", "Sát thương tối đa từ Bow", "HP", 4, 6, 8, 10, 12, 16),
        DAMAGE_CAP_CROSSBOW(Cat.COMBAT, Material.CROSSBOW, "Giới hạn sát thương nỏ", "Sát thương tối đa từ Crossbow", "HP", 4, 6, 8, 10, 12, 16),
        DAMAGE_CAP_EXPLOSION(Cat.COMBAT, Material.TNT, "Giới hạn sát thương nổ", "Sát thương tối đa từ vụ nổ", "HP", 4, 6, 8, 10, 12, 16),

        NO_CREEPER(Cat.WORLD, Material.CREEPER_HEAD, "Creeper không phá", "Nổ không mất block"),
        NO_TNT(Cat.WORLD, Material.TNT, "TNT không phá", "Nổ không mất block"),
        NO_ENDERMAN(Cat.WORLD, Material.ENDER_EYE, "Enderman không bưng", "Giữ nguyên địa hình"),
        NO_PHANTOM(Cat.WORLD, Material.PHANTOM_MEMBRANE, "Tắt phantom", "Phantom không xuất hiện"),
        NO_TRAMPLE(Cat.WORLD, Material.FARMLAND, "Chống giẫm ruộng", "Đất trồng không bị hỏng"),
        NO_RAIN(Cat.WORLD, Material.SUNFLOWER, "Không mưa", "Trời luôn quang"),
        LOCK_NETHER(Cat.DIMENSIONS, Material.NETHERRACK, "Khóa Nether", "Không qua cổng Nether"),
        LOCK_END(Cat.DIMENSIONS, Material.END_STONE, "Khóa End", "Không qua cổng End"),

        AFK_PROTECTION(Cat.PLAYERS, Material.CLOCK, "Bảo vệ AFK", "Miễn sát thương khi đứng yên", "phút", 1, 3, 5, 10, 15, 30),
        AFK_KICK(Cat.PLAYERS, Material.IRON_DOOR, "Kick AFK", "Tự kick khi AFK quá thời gian"),
        BACK(Cat.PLAYERS, Material.COMPASS, "Lệnh /back", "Quay lại vị trí chết hoặc trước khi dịch chuyển"),
        MENTIONS(Cat.PLAYERS, Material.NAME_TAG, "Nhắc tên trong chat", "Tô sáng tên và phát ping; /menti bật/tắt"),
        COORDS(Cat.PLAYERS, Material.MAP, "HUD tọa độ", "/coords bật/tắt tọa độ và hướng nhìn trên hotbar"),
        DEATH_CHEST(Cat.PLAYERS, Material.CHEST, "Rương khi chết", "Gom đồ rơi vào rương tại vị trí chết"),
        DOUBLE_ENDER(Cat.PLAYERS, Material.ENDER_CHEST, "Rương Ender đôi", "Kho Ender 54 ô riêng cho từng người chơi"),
        KEEP_INV(Cat.PLAYERS, Material.CHEST, "Giữ đồ khi chết", "Giữ cả kinh nghiệm"),
        HEADS(Cat.PLAYERS, Material.PLAYER_HEAD, "Rớt đầu người chơi", "Khi bị người khác giết"),
        DEATH_POS(Cat.PLAYERS, Material.COMPASS, "Báo tọa độ chết", "Chỉ người chết thấy"),
        NO_HUNGER(Cat.PLAYERS, Material.COOKED_BEEF, "Không đói", "Thanh đói không giảm"),
        HALF_HEART(Cat.PLAYERS, Material.TOTEM_OF_UNDYING, "Giữ lại nửa tim", "Đòn đánh chí mạng chỉ đưa người chơi về 0.5 tim; Totem vẫn kích hoạt bình thường"),
        NO_FALL(Cat.PLAYERS, Material.FEATHER, "Không sát thương rơi", "Rơi không mất máu"),
        NIGHT_VISION(Cat.PLAYERS, Material.GOLDEN_CARROT, "Nhìn trong đêm", "Hiệu ứng cho mọi người"),
        WELCOME(Cat.PLAYERS, Material.OAK_SIGN, "Lời chào", "Chào người vào server"),

        NO_NETHERITE(Cat.ITEMS, Material.NETHERITE_INGOT, "Cấm netherite", "Không nâng cấp đồ netherite"),
        NO_EGAP(Cat.ITEMS, Material.ENCHANTED_GOLDEN_APPLE, "Cấm táo vàng phù phép", "Không ăn được"),
        GAPPLE(Cat.ITEMS, Material.GOLDEN_APPLE, "Hồi chiêu táo vàng", "Chờ giữa 2 lần ăn", "giây", 5, 10, 20, 30),
        NO_DURABILITY(Cat.ITEMS, Material.DIAMOND_PICKAXE, "Đồ không hỏng", "Không mất độ bền"),
        NO_ENCHANT(Cat.ITEMS, Material.ENCHANTING_TABLE, "Cấm phù phép", "Không dùng bàn phù phép"),
        NO_CHORUS(Cat.ITEMS, Material.CHORUS_FRUIT, "Cấm chorus", "Không ăn được"),
        NO_SPLASH(Cat.ITEMS, Material.SPLASH_POTION, "Cấm thuốc ném", "Người chơi không ném được"),
        NO_SHULKER(Cat.ITEMS, Material.SHULKER_BOX, "Cấm shulker box", "Không đặt được"),
        NO_STORAGE(Cat.ITEMS, Material.CHEST, "Chống cất giữ", "Chặn vật phẩm trong danh sách khỏi kho chứa"),
        ANVIL_LIMIT(Cat.ITEMS, Material.ANVIL, "Bỏ lỗi đe quá đắt", "Bỏ giới hạn Too Expensive!"),
        BANNED_ITEMS(Cat.ITEMS, Material.BARRIER, "Cấm vật phẩm", "Không thể sở hữu vật phẩm trong danh sách"),
        BOOK_LIMIT(Cat.ITEMS, Material.WRITABLE_BOOK, "Giới hạn trang sách", "Giới hạn số trang và ký tự", "trang", 10, 25, 50, 100, 200),
        CRAFT_LIMIT(Cat.ITEMS, Material.CRAFTING_TABLE, "Giới hạn chế tạo", "Giới hạn chế tạo toàn server", "món", 16, 32, 64, 128, 256, 512),
        CUSTOM_ITEMS(Cat.ITEMS, Material.NETHER_STAR, "Vật phẩm tùy chỉnh", "Bật vật phẩm đặc biệt và lệnh phát"),
        CUSTOM_RECIPES(Cat.ITEMS, Material.KNOWLEDGE_BOOK, "Công thức tùy chỉnh", "Bật công thức tùy chỉnh từ cấu hình"),
        EASY_RECIPES(Cat.ITEMS, Material.GOLDEN_APPLE, "Công thức dễ", "Táo vàng 4 vàng, mạng nhện từ tơ"),
        ENCHANT_LIMIT(Cat.ITEMS, Material.ENCHANTING_TABLE, "Giới hạn phù phép", "Giới hạn cấp từng phù phép; 0 là cấm", "cấp", 0, 1, 2, 3, 4, 5, 10),
        EXTENDED_POTIONS(Cat.ITEMS, Material.BREWING_STAND, "Thuốc mở rộng", "Pha hiệu ứng không có sẵn trong vanilla"),
        BYPASS_ITEMS(Cat.ITEMS, Material.NETHER_STAR, "Vật phẩm bỏ qua", "Danh sách vật phẩm được miễn các luật Items"),
        ITEM_AMOUNT_LIMIT(Cat.ITEMS, Material.BUNDLE, "Giới hạn số lượng", "Tối đa mỗi loại vật phẩm trong túi", "món", 16, 32, 64, 128, 256, 512),
        CRAFT_ONCE(Cat.ITEMS, Material.CRAFTING_TABLE, "Chế tạo một lần", "Mỗi công thức chỉ chế tạo được một lần toàn server"),
        POTION_RULES(Cat.ITEMS, Material.POTION, "Luật thuốc", "Thời lượng hiệu ứng tùy chỉnh theo từng loại thuốc"),

        NO_FIRE(Cat.WORLD, Material.FLINT_AND_STEEL, "Lửa không lan", "Block không cháy lan"),
        LIQUID_PROTECTION(Cat.WORLD, Material.WATER_BUCKET, "Chống múc chất lỏng", "Chỉ người đặt mới được múc lại nước/lava", "giây", 30, 60, 300, 600, 1800),
        APPLE_DROP_RATE(Cat.WORLD, Material.APPLE, "Tỉ lệ rớt táo", "Phần trăm lá cây rớt táo", "%", 0, 5, 10, 25, 50, 75, 100),
        ARMOR_STAND_ARMS(Cat.WORLD, Material.ARMOR_STAND, "Giá đỡ giáp có tay", "Giá đỡ giáp mới đặt sẽ có tay"),
        AUTO_SMELT(Cat.WORLD, Material.FURNACE, "Tự nung", "Quặng đào được rơi thành nguyên liệu đã nung"),
        LOCK_BUILDING(Cat.WORLD, Material.BARRIER, "Khóa xây dựng", "Chặn tất cả người chơi đặt và phá block"),
        CHEAP_TRADES(Cat.WORLD, Material.EMERALD, "Giao dịch rẻ", "Giảm giá vật phẩm trao đổi với dân làng", "%", 10, 25, 50, 75, 90, 100),
        VILLAGER_PICKUP(Cat.WORLD, Material.VILLAGER_SPAWN_EGG, "Dân làng bấm được", "Thu dân làng thành vật phẩm và đặt lại, giữ nghề/giao dịch"),

        ANNOUNCE(Cat.STAFF, Material.BELL, "Thông báo /announce", "Tiêu đề, phụ đề và âm thanh toàn server"),
        ADMIN_GUARD(Cat.STAFF, Material.SHIELD, "Chống lạm dụng Admin", "Chỉ OP dùng lệnh quản trị và Creative"),
        ANTI_PING(Cat.STAFF, Material.CLOCK, "Chống giả mạo ping", "Kick khi ping vượt ngưỡng liên tục", "ms", 500, 750, 1000, 1500, 2000),
        CHAT_ANTISPAM(Cat.STAFF, Material.WRITABLE_BOOK, "Chống spam", "Giới hạn tin/10 giây và chặn lặp", "tin/10s", 3, 4, 5, 6, 8, 10),
        PROFANITY_FILTER(Cat.STAFF, Material.PAPER, "Chống chửi bậy", "Chặn từ cấm hoặc thay bằng dấu sao"),
        VPN_BLOCK(Cat.STAFF, Material.IRON_BARS, "Chống VPN", "Kiểm tra VPN/proxy qua IP-API khi đăng nhập"),
        BUCKET_SYNC_FIX(Cat.STAFF, Material.WATER_BUCKET, "Sửa lỗi xô nước", "Đồng bộ lại xô sau khi đổ nước/lava"),
        CHAT_LOCK(Cat.STAFF, Material.BARRIER, "Khóa chat", "Chỉ OP được chat"),
        CHAT_SLOW(Cat.STAFF, Material.CLOCK, "Chat chậm", "Chờ giữa 2 tin nhắn", "giây", 3, 5, 10, 30),
        MAINTENANCE(Cat.STAFF, Material.REDSTONE_TORCH, "Bảo trì", "Chỉ OP vào được"),
        SILENT_JOIN(Cat.STAFF, Material.FEATHER, "Ẩn thông báo vào/thoát", "Không hiện trong chat"),
        NO_BREAK(Cat.STAFF, Material.BEDROCK, "Cấm phá block", "Trừ OP"),
        NO_PLACE(Cat.STAFF, Material.BRICKS, "Cấm đặt block", "Trừ OP"),

        ORBITAL(Cat.ORBITALS, Material.FISHING_ROD, "Orbital", "Nuke, Stab, Wither và Dog; cần câu dùng một lần"),
        HORN(Cat.HORNS, Material.GOAT_HORN, "Horn", "Nether Army Horn và Formation Horn", "giây", 10, 20, 30, 45, 60),
        BLISS(Cat.PLUGINS, Material.AMETHYST_SHARD, "Bliss SMP", "Gem có nội tại, kỹ năng và năng lượng", "năng lượng/kill", 1, 2, 3, 5),
        GLITCH(Cat.PLUGINS, Material.ECHO_SHARD, "Glitch SMP", "21 Glitch để tìm, cất và kích hoạt", "ô lưu trữ", 1, 3, 5, 7, 9),
        INFUSE(Cat.PLUGINS, Material.BREWING_STAND, "Infuse SMP", "Một ô Primary, một ô Support và Spark", "giây", 5, 10, 15, 20, 30),
        STRENGTH(Cat.PLUGINS, Material.DIAMOND_SWORD, "Strength SMP", "Season 4: giết tăng, chết giảm; giới hạn -3 đến +5", "điểm/kill", 1, 2, 3),
        LIFESTEAL(Cat.PLUGINS, Material.RED_DYE, "Lifesteal SMP", "Giết cướp tim, hết tim bị loại", "tim/kill", 1, 2, 3),
        RANKED(Cat.PLUGINS, Material.GOLD_INGOT, "Ranked SMP", "Hạng #1–#20, hạng cao có nhiều tim", "HP/bậc", 1, 2, 3),
        TRIM(Cat.PLUGINS, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, "Trim SMP", "Rèn kiếm bằng khuôn giáp; mỗi khuôn có kỹ năng riêng", "giây hồi chiêu", 15, 30, 45, 60, 90),
        LEVEL(Cat.PLUGINS, Material.EXPERIENCE_BOTTLE, "Level SMP", "Cấp độ quyết định máu; chết mất cấp, người hạ gục nhận cấp", "cấp khởi đầu", 5, 10, 15, 20);
        final Cat cat; final Material icon; final String title, info, unit; final int[] values;
        Feature(Cat c, Material i, String t, String d) { this(c, i, t, d, null); }
        Feature(Cat c, Material i, String t, String d, String u, int... v) {
            cat = c; icon = i; title = t; info = d; unit = u; values = v;
        }
    }

    static final class View {
        Cat cat = Cat.HOME;
        int page, filter, tabPage;
        String search = "", pick = "";
    }

    /** Một dòng trong danh sách; star/gear/toggle chỉ có ở chức năng bật/tắt. */
    record Row(Component name, String info, Runnable open, Feature feature) {}

    private static final class PanelHolder implements InventoryHolder {
        final UUID viewer;
        Inventory inventory;
        PanelHolder(UUID viewer) { this.viewer = viewer; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final int PER_PAGE = 27;
    private final Map<UUID, Map<Integer, Row>> guiRows = new HashMap<>();
    private static final TextColor ACCENT = TextColor.color(0xFFD43B);
    private static final String[] FILTERS = {"Tất cả", "Bật", "Tắt", "Yêu thích"};
    private final Map<UUID, View> views = new HashMap<>();
    private final Map<UUID, Map<String, Runnable>> panelActions = new HashMap<>();
    private final Set<UUID> frozen = new HashSet<>(), vanished = new HashSet<>();
    private final Map<UUID, Long> tagged = new HashMap<>(), lastChat = new ConcurrentHashMap<>();
    private final Map<UUID, Deque<Long>> chatWindow = new ConcurrentHashMap<>();
    private final Map<UUID, String> lastChatText = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> highPingSamples = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> weaponSwapTick = new HashMap<>();
    private final Map<Location, UUID> placedFluids = new HashMap<>();
    private final Map<UUID, Long> lastActivity = new ConcurrentHashMap<>();
    private final Map<UUID, Location> backLocations = new ConcurrentHashMap<>();
    private final Set<UUID> mentionEnabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> coordsEnabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Inventory> doubleEnderInventories = new ConcurrentHashMap<>();
    private final Map<UUID, String> onlinePlayerNames = new ConcurrentHashMap<>();
    private NamespacedKey villagerItemKey;
    private NamespacedKey villagerDiscountKey;
    private final Map<UUID, Material> projectileWeapons = new HashMap<>();
    private BotModule bots;
    private SmpModule smp;
    private WebPanelServer webPanel;

    @Override
    public void onEnable() {
        villagerItemKey = new NamespacedKey(this, "stored_villager");
        villagerDiscountKey = new NamespacedKey(this, "discounted_villager");
        saveDefaultConfig();
        getServer().getMessenger().registerOutgoingPluginChannel(this, PANEL_CHANNEL);
        getServer().getMessenger().registerIncomingPluginChannel(this, PANEL_CHANNEL, this);
        bots = new BotModule(this);
        bots.enable();
        if (getCommand("panel") != null) {
            getCommand("panel").setExecutor(this);
            getCommand("panel").setTabCompleter(this);
        }
        if (getCommand("horn") != null) {
            getCommand("horn").setExecutor(this);
            getCommand("horn").setTabCompleter(this);
        }
        getCommand("team").setExecutor(bots);
        getCommand("kz").setExecutor(bots);
        getCommand("kz").setTabCompleter(bots);
        getCommand("kzitem").setExecutor(this);
        getCommand("kzitem").setTabCompleter(this);
        if (getCommand("announce") != null) getCommand("announce").setExecutor(this);
        getConfig().addDefault("web-panel.enabled", true);
        getConfig().addDefault("web-panel.host", "0.0.0.0");
        getConfig().addDefault("web-panel.port", 25031);
        getConfig().addDefault("web-panel.public-url", "");
        getConfig().addDefault("itemRules.storageBlocked", List.of("DIAMOND", "NETHERITE_INGOT", "NETHERITE_SCRAP"));
        getConfig().addDefault("itemRules.banned", List.of());
        getConfig().addDefault("itemRules.maxBookPages", 50);
        getConfig().addDefault("itemRules.maxBookPageCharacters", 1024);
        getConfig().addDefault("itemRules.defaultCraftLimit", 64);
        getConfig().addDefault("itemRules.craftLimits", new LinkedHashMap<String, Integer>());
        getConfig().addDefault("itemRules.crafted", new LinkedHashMap<String, Integer>());
        getConfig().addDefault("itemRules.bypass", List.of());
        getConfig().addDefault("itemRules.enchantLimits", new LinkedHashMap<String, Integer>());
        getConfig().addDefault("itemRules.maxItemAmount", 64);
        getConfig().addDefault("itemRules.craftOnce", List.of());
        getConfig().addDefault("itemRules.craftedOnce", new LinkedHashMap<String, Boolean>());
        getConfig().addDefault("itemRules.extendedPotions", new LinkedHashMap<String, Object>());
        getConfig().addDefault("itemRules.potionDurations", new LinkedHashMap<String, Integer>());
        getConfig().addDefault("worldRules.storedVillagers", new LinkedHashMap<String, Object>());
        getConfig().addDefault("staff.bannedWords", List.of("địt", "đụ", "lồn", "cặc", "đéo", "fuck", "shit", "bitch"));
        getConfig().addDefault("staff.profanityMode", "mask");
        getConfig().options().copyDefaults(true);
        registerCustomRecipes();
        saveConfig();
        smp = new SmpModule(this, bots);
        smp.registerTrimRecipes();
        getServer().getPluginManager().registerEvents(smp, this);
        getServer().getPluginManager().registerEvents(this, this);
        for (Player online : getServer().getOnlinePlayers()) {
            lastActivity.put(online.getUniqueId(), System.currentTimeMillis());
            onlinePlayerNames.put(online.getUniqueId(), online.getName());
            mentionEnabled.add(online.getUniqueId());
        }
        getServer().getScheduler().runTaskTimer(this, this::tickPlayerUtilities, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, this::tickPingProtection, 100L, 100L);
        getServer().getScheduler().runTaskTimer(this, () -> { if (smp != null) smp.tick(); }, 20L, 20L);
        smp.modeChanged();
        // Panel UI is rendered by the Fabric client mod over the registered plugin-message channel.
        // Keep the legacy HTTP panel stopped; no extra hosting port is required.
    }

    String webPanelStateJson() {
        StringBuilder json = new StringBuilder("{");
        json.append("\"tps\":").append(String.format(Locale.US, "%.2f", Math.min(20.0, getServer().getTPS()[0])));
        json.append(",\"onlinePlayers\":").append(getServer().getOnlinePlayers().size());
        int enabled = (int) Arrays.stream(Feature.values()).filter(this::on).count();
        json.append(",\"enabledCount\":").append(enabled).append(",\"features\":[");
        boolean first = true;
        for (Feature feature : Feature.values()) {
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":\"").append(jsonEscape(feature.name()))
                .append("\",\"title\":\"").append(jsonEscape(feature.title))
                .append("\",\"description\":\"").append(jsonEscape(feature.info))
                .append("\",\"category\":\"").append(feature.cat.name())
                .append("\",\"icon\":\"⚡\",\"enabled\":").append(on(feature))
                .append(",\"starred\":false}");
        }
        return json.append("]}").toString();
    }

    String webPanelTpsJson() {
        return "{\"tps\":" + String.format(Locale.US, "%.2f", Math.min(20.0, getServer().getTPS()[0]))
            + ",\"onlinePlayers\":" + getServer().getOnlinePlayers().size() + "}";
    }

    boolean webPanelToggle(String id) {
        try {
            Feature feature = Feature.valueOf(id.toUpperCase(Locale.ROOT));
            toggle(feature);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    void webPanelReload() {
        reloadConfig();
        if (smp != null) smp.modeChanged();
    }

    private static String jsonEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private byte[] encodePanelMessage(String message) {
        byte[] data = message.getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(data.length + 5);
        int length = data.length;
        while ((length & 0xFFFFFF80) != 0) {
            out.write((length & 0x7F) | 0x80);
            length >>>= 7;
        }
        out.write(length);
        out.writeBytes(data);
        return out.toByteArray();
    }

    private String decodePanelMessage(byte[] data) {
        int length = 0, shift = 0, index = 0, current;
        do {
            if (index >= data.length || shift >= 35) throw new IllegalArgumentException("Invalid panel payload");
            current = data[index++] & 0xFF;
            length |= (current & 0x7F) << shift;
            shift += 7;
        } while ((current & 0x80) != 0);
        if (length < 0 || length > 32700 || index + length > data.length) throw new IllegalArgumentException("Invalid panel payload length");
        return new String(data, index, length, StandardCharsets.UTF_8);
    }

    private void sendPanelState(Player player) {
        if (player == null || !player.isOnline()) return;
        player.sendPluginMessage(this, PANEL_CHANNEL, encodePanelMessage(panelClientStateJson(player)));
    }

    private void openClientPanel(Player player) {
        if (player == null || !player.isOnline()) return;
        player.sendPluginMessage(this, PANEL_CHANNEL, encodePanelMessage("open"));
        sendPanelState(player);
    }

    private String panelClientStateJson(Player player) {
        Set<String> starred = favorites(player);
        StringBuilder json = new StringBuilder("{");
        json.append("\"tps\":").append(String.format(Locale.US, "%.2f", Math.min(20.0, getServer().getTPS()[0])));
        json.append(",\"onlinePlayers\":").append(getServer().getOnlinePlayers().size());
        json.append(",\"enabledCount\":").append(Arrays.stream(Feature.values()).filter(this::on).count());
        json.append(",\"botCount\":").append(bots == null ? 0 : bots.panelActiveBotCount());
        json.append(",\"botSettings\":{");
        String[] botKeys = {"count","team","level","gear","follow","bow","autoTarget","targetPlayers","targetBots","targetMobs","retreat"};
        for (int i = 0; i < botKeys.length; i++) {
            if (i > 0) json.append(',');
            String key = botKeys[i];
            json.append('"').append(key).append("\":\"")
                .append(jsonEscape(bots.panelSetting(player, key))).append('"');
        }
        json.append('}');
        json.append(",\"hornSettings\":{");
        String[] hornKeys = {"army-per-wave","waves","max-army","wave-delay-ticks","ghast-rider-percent","portal-height","spawn-spread","mini-portals","portal-particles","portal-sounds"};
        for (int i = 0; i < hornKeys.length; i++) {
            if (i > 0) json.append(',');
            String key = hornKeys[i];
            json.append('"').append(key).append("\":\"").append(jsonEscape(bots.hornSetting(key))).append('"');
        }
        json.append("},\"formationSettings\":{");
        String[] formationKeys = {"shape","radius","spacing","horn"};
        for (int i = 0; i < formationKeys.length; i++) {
            if (i > 0) json.append(',');
            String key = formationKeys[i];
            json.append('"').append(key).append("\":\"").append(jsonEscape(bots.formationSetting(key))).append('"');
        }
        json.append("},\"orbitalSettings\":{");
        json.append("\"tntCount\":").append(smp.orbitalTntCount()).append(',');
        json.append("\"ringCount\":").append(smp.orbitalRingCount()).append(',');
        json.append("\"spawnPerTick\":").append(smp.orbitalSpawnPerTick()).append(',');
        json.append("\"nukePattern\":\"").append(jsonEscape(smp.orbitalPattern("nuke"))).append("\",");
        json.append("\"stabPattern\":\"").append(jsonEscape(smp.orbitalPattern("stab"))).append("\"");
        json.append('}');
        json.append(",\"structures\":[");
        for (int i = 0; i < PANEL_STRUCTURES.length; i++) {
            if (i > 0) json.append(',');
            String id = PANEL_STRUCTURES[i][0];
            String name = PANEL_STRUCTURES[i][1];
            String path = "structures." + id;
            String worldName = getConfig().getString(path + ".world");
            boolean configured = worldName != null && !worldName.isBlank();
            json.append("{\"id\":\"").append(id)
                .append("\",\"name\":\"").append(jsonEscape(name))
                .append("\",\"configured\":").append(configured);
            if (configured) {
                json.append(",\"world\":\"").append(jsonEscape(worldName))
                    .append("\",\"x\":").append(String.format(Locale.US, "%.2f", getConfig().getDouble(path + ".x")))
                    .append(",\"y\":").append(String.format(Locale.US, "%.2f", getConfig().getDouble(path + ".y")))
                    .append(",\"z\":").append(String.format(Locale.US, "%.2f", getConfig().getDouble(path + ".z")));
            }
            json.append('}');
        }
        json.append(']');
        json.append(",\"features\":[");
        boolean first = true;
        for (Feature feature : Feature.values()) {
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":\"").append(feature.name())
                .append("\",\"title\":\"").append(jsonEscape(feature.title))
                .append("\",\"description\":\"").append(jsonEscape(feature.info))
                .append("\",\"category\":\"").append(feature.cat.name())
                .append("\",\"enabled\":").append(on(feature))
                .append(",\"value\":").append(feature.values.length == 0 ? 0 : value(feature))
                .append(",\"unit\":\"").append(jsonEscape(feature.unit == null ? "" : feature.unit)).append("\"")
                .append(",\"values\":[");
            for (int i = 0; i < feature.values.length; i++) {
                if (i > 0) json.append(',');
                json.append(feature.values[i]);
            }
            json.append("],\"starred\":").append(starred.contains(feature.name())).append('}');
        }
        return json.append("]}").toString();
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!PANEL_CHANNEL.equals(channel) || player == null) return;
        if (!player.hasPermission("panel.admin")) {
            player.sendMessage("§cBạn không có quyền điều khiển KzdtnBOTpl Panel.");
            return;
        }
        try {
            String[] parts = decodePanelMessage(message).split("\\|", 3);
            String action = parts[0].toLowerCase(Locale.ROOT);
            switch (action) {
                case "sync" -> sendPanelState(player);
                case "structure" -> {
                    if (parts.length < 3) return;
                    String operation = parts[1].toLowerCase(Locale.ROOT);
                    String id = parts[2];
                    String structurePath = null;
                    for (String[] structure : PANEL_STRUCTURES) {
                        if (structure[0].equals(id)) { structurePath = "structures." + id; break; }
                    }
                    if (structurePath == null) return;
                    if (operation.equals("set")) {
                        Location location = player.getLocation();
                        getConfig().set(structurePath + ".world", location.getWorld().getName());
                        getConfig().set(structurePath + ".x", location.getX());
                        getConfig().set(structurePath + ".y", location.getY());
                        getConfig().set(structurePath + ".z", location.getZ());
                        getConfig().set(structurePath + ".yaw", location.getYaw());
                        getConfig().set(structurePath + ".pitch", location.getPitch());
                        saveConfig();
                        player.sendMessage("§aĐã lưu vị trí cấu trúc " + id + " tại "
                            + location.getWorld().getName() + " " + location.getBlockX() + " "
                            + location.getBlockY() + " " + location.getBlockZ() + ".");
                        sendPanelState(player);
                    } else if (operation.equals("tp")) {
                        String worldName = getConfig().getString(structurePath + ".world");
                        World targetWorld = worldName == null ? null : Bukkit.getWorld(worldName);
                        if (targetWorld == null) {
                            player.sendMessage("§cChưa cấu hình vị trí hoặc thế giới của cấu trúc này chưa được tải.");
                            return;
                        }
                        Location destination = new Location(targetWorld,
                            getConfig().getDouble(structurePath + ".x"),
                            getConfig().getDouble(structurePath + ".y"),
                            getConfig().getDouble(structurePath + ".z"),
                            (float) getConfig().getDouble(structurePath + ".yaw"),
                            (float) getConfig().getDouble(structurePath + ".pitch"));
                        if (destination.getY() < targetWorld.getMinHeight() + 1
                                || destination.getY() >= targetWorld.getMaxHeight() - 1
                                || !targetWorld.getWorldBorder().isInside(destination)) {
                            player.sendMessage("§cVị trí cấu trúc không còn hợp lệ trong thế giới.");
                            return;
                        }
                        player.sendMessage("§eĐang dịch chuyển đến " + id + "...");
                        player.teleportAsync(destination).thenAccept(success ->
                            getServer().getScheduler().runTask(this, () -> {
                                if (player.isOnline()) player.sendMessage(success
                                    ? "§aĐã đến " + id + "." : "§cKhông thể dịch chuyển đến cấu trúc này.");
                            }));
                    } else {
                        player.sendMessage("§cThao tác cấu trúc không hợp lệ.");
                    }
                }
                case "summon" -> {
                    if (parts.length < 2) return;
                    int hornType = Integer.parseInt(parts[1]);
                    if (hornType < 1 || hornType > 3) return;
                    bots.summonNetherArmy(player, hornType);
                    sendPanelState(player);
                }
                case "botspawn" -> {
                    bots.panelSpawn(player);
                    sendPanelState(player);
                }
                case "botsetting" -> {
                    if (parts.length < 2) return;
                    String value = bots.cyclePanelSetting(player, parts[1]);
                    if ("N/A".equals(value)) return;
                    player.sendActionBar(Component.text("Bot " + parts[1] + ": " + value));
                    sendPanelState(player);
                }
                case "botclear" -> {
                    bots.panelClear(player);
                    sendPanelState(player);
                }
                case "gather" -> {
                    bots.gatherTeam(player);
                    sendPanelState(player);
                }
                case "hornsetting" -> {
                    if (parts.length < 2) return;
                    bots.cycleHornSetting(parts[1]);
                    sendPanelState(player);
                }
                case "formation" -> {
                    if (parts.length < 2) return;
                    bots.cycleFormationSetting(parts[1]);
                    sendPanelState(player);
                }
                case "orbitalsetting" -> {
                    if (parts.length < 2 || smp == null || !on(Feature.ORBITAL)) return;
                    switch (parts[1]) {
                        case "tnt" -> smp.cycleOrbitalTntCount();
                        case "rings" -> smp.cycleOrbitalRingCount();
                        case "speed" -> smp.cycleOrbitalSpawnPerTick();
                        case "nuke" -> smp.cycleOrbitalPattern("nuke");
                        case "stab" -> smp.cycleOrbitalPattern("stab");
                        default -> { return; }
                    }
                    sendPanelState(player);
                }
                case "orbitalgive" -> {
                    if (parts.length < 2 || smp == null || !on(Feature.ORBITAL)) return;
                    String itemId = switch (parts[1]) {
                        case "nuke" -> "cannon_nuke";
                        case "stab" -> "cannon_stab";
                        case "wither" -> "cannon_wither";
                        case "dog" -> "cannon_dog";
                        default -> null;
                    };
                    if (itemId == null) return;
                    if (smp.give(player, itemId)) {
                        player.sendMessage("§aĐã cấp Orbital " + parts[1] + ".");
                        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 1.25f);
                    }
                    sendPanelState(player);
                }
                case "toggle" -> {
                    if (parts.length < 2) return;
                    Feature feature = Feature.valueOf(parts[1].toUpperCase(Locale.ROOT));
                    toggle(feature);
                    sendPanelState(player);
                }
                case "value" -> {
                    if (parts.length < 2) return;
                    Feature feature = Feature.valueOf(parts[1].toUpperCase(Locale.ROOT));
                    if (feature.values.length == 0) return;
                    int current = 0;
                    while (current < feature.values.length && feature.values[current] != value(feature)) current++;
                    int next = feature.values[(current + 1) % feature.values.length];
                    getConfig().set("features." + feature.name() + ".value", next);
                    saveConfig();
                    applyNow(feature);
                    sendPanelState(player);
                }
                case "favorite" -> {
                    if (parts.length < 2) return;
                    Feature feature = Feature.valueOf(parts[1].toUpperCase(Locale.ROOT));
                    Set<String> mine = favorites(player);
                    if (!mine.remove(feature.name())) mine.add(feature.name());
                    getConfig().set("favorites." + player.getUniqueId(), new ArrayList<>(mine));
                    saveConfig();
                    sendPanelState(player);
                }
                case "reload" -> {
                    reloadConfig();
                    if (smp != null) smp.modeChanged();
                    sendPanelState(player);
                }
                default -> player.sendMessage("§cPanel action không hợp lệ.");
            }
        } catch (IllegalArgumentException exception) {
            player.sendMessage("§cYêu cầu panel không hợp lệ.");
        }
    }

    @Override
    public void onDisable() {
        if (webPanel != null) webPanel.stop();
        if (bots != null) bots.disable();
    }

    boolean on(Feature f) {
        String path = "features." + f.name() + ".on";
        if (getConfig().contains(path)) return getConfig().getBoolean(path);
        // Config cũ dùng chung UNSTABLE; chỉ dùng làm giá trị di trú khi chưa có setting riêng.
        if (f == Feature.HORN) return getConfig().getBoolean("features.UNSTABLE.on", false);
        return false;
    }

    private boolean listedItem(String path, Material material) {
        return getConfig().getStringList(path).stream()
            .map(Material::matchMaterial).anyMatch(material::equals);
    }

    private boolean bypass(ItemStack item) {
        return item != null && !item.getType().isAir()
            && on(Feature.BYPASS_ITEMS) && listedItem("itemRules.bypass", item.getType());
    }

    private boolean banned(ItemStack item) {
        return item != null && !item.getType().isAir() && !bypass(item)
            && on(Feature.BANNED_ITEMS) && listedItem("itemRules.banned", item.getType());
    }

    private boolean storageBlocked(ItemStack item) {
        return item != null && !item.getType().isAir() && !bypass(item)
            && on(Feature.NO_STORAGE) && listedItem("itemRules.storageBlocked", item.getType());
    }

    private int enchantLimit(Enchantment enchantment) {
        String key = enchantment.getKey().getKey().toUpperCase(Locale.ROOT);
        return getConfig().getInt("itemRules.enchantLimits." + key, value(Feature.ENCHANT_LIMIT));
    }

    private void clampEnchantments(ItemStack item) {
        if (item == null || item.getType().isAir() || bypass(item) || !on(Feature.ENCHANT_LIMIT)) return;
        ItemMeta meta = item.getItemMeta();
        boolean changed = false;
        for (var entry : new HashMap<>(meta.getEnchants()).entrySet()) {
            int cap = enchantLimit(entry.getKey());
            if (cap <= 0) {
                meta.removeEnchant(entry.getKey());
                changed = true;
            } else if (entry.getValue() > cap) {
                meta.removeEnchant(entry.getKey());
                meta.addEnchant(entry.getKey(), cap, true);
                changed = true;
            }
        }
        if (changed) item.setItemMeta(meta);
    }

    private int carriedAmount(Player player, Material material) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == material && !bypass(stack)) total += stack.getAmount();
        }
        return total;
    }

    private void enforceAmountLimit(Player player) {
        if (!on(Feature.ITEM_AMOUNT_LIMIT)) return;
        int limit = value(Feature.ITEM_AMOUNT_LIMIT);
        Map<Material, Integer> totals = new HashMap<>();
        for (int slot = 0; slot < player.getInventory().getStorageContents().length; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack == null || stack.getType().isAir() || bypass(stack)) continue;
            int used = totals.getOrDefault(stack.getType(), 0);
            int allowed = Math.max(0, limit - used);
            if (stack.getAmount() > allowed) {
                int excess = stack.getAmount() - allowed;
                if (allowed == 0) player.getInventory().setItem(slot, null);
                else stack.setAmount(allowed);
                player.getWorld().dropItemNaturally(player.getLocation(), new ItemStack(stack.getType(), excess));
            }
            totals.put(stack.getType(), Math.min(limit, used + Math.min(stack.getAmount(), allowed)));
        }
    }

    private boolean storageInventory(Inventory inventory) {
        return inventory != null && (doubleEnderInventories.containsValue(inventory)
            || inventory.getType() == InventoryType.ENDER_CHEST
            || inventory.getHolder() instanceof org.bukkit.block.Container
            || inventory.getType() == InventoryType.SHULKER_BOX);
    }

    private void removeBanned(Player player) {
        if (!on(Feature.BANNED_ITEMS)) return;
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (banned(item)) player.getInventory().setItem(slot, null);
        }
        ItemStack cursor = player.getItemOnCursor();
        if (banned(cursor)) player.setItemOnCursor(null);
    }

    int value(Feature f) {
        int defaultValue = (f == Feature.STRENGTH || f == Feature.LIFESTEAL || f == Feature.RANKED)
            ? 1 : (f.values.length > 1 ? f.values[1] : f.values[0]);
        return getConfig().getInt("features." + f.name() + ".value", defaultValue);
    }

    private Set<String> favorites(Player p) {
        return new HashSet<>(getConfig().getStringList("favorites." + p.getUniqueId()));
    }

    private Component text(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private Component icon(String sprite, String label, TextColor color) {
        // Sprite keys dùng đường dẫn dạng item/shield; chuẩn hóa dữ liệu cũ dạng item:shield.
        String normalizedSprite = sprite != null && sprite.startsWith("item:")
            ? "item/" + sprite.substring("item:".length())
            : sprite;
        return Component.object(ObjectContents.sprite(Key.key("minecraft", "items"), Key.key("minecraft", normalizedSprite)))
            .append(Component.text(" " + label, color));
    }

    // ---------- Giao diện ----------

    @Override
    public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command cmd,
                             String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("horn")) {
            return handleHornCommand(sender, args);
        }
        if (cmd.getName().equalsIgnoreCase("panel")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("§cLệnh /panel chỉ dùng trong game.");
                return true;
            }
            if (!player.hasPermission("panel.admin")) {
                player.sendMessage("§cBạn không có quyền sử dụng KzdtnBOTpl Panel.");
                return true;
            }
            if (args.length == 0 || args[0].equalsIgnoreCase("home")) {
                View homeView = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                homeView.cat = Cat.HOME;
                homeView.page = 0;
                homeView.search = "";
                homeView.filter = 0;
                homeView.pick = "";
                openCategoryDialog(player);
                return true;
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            try {
                switch (sub) {
                    case "home" -> {
                        View homeView = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        homeView.cat = Cat.HOME;
                        homeView.page = 0;
                        homeView.search = "";
                        homeView.filter = 0;
                        homeView.pick = "";
                        openHomebasePanel(player);
                    }
                    case "reload" -> {
                        reloadConfig();
                        getServer().getOnlinePlayers().forEach(smp::setup);
                        player.sendMessage(text("Đã tải lại cấu hình.", NamedTextColor.GREEN));
                        open(player);
                    }
                    case "cat", "category" -> {
                        if (args.length < 2) { player.sendMessage("§e/panel cat <home|bots|bot_teams|horns|...>"); return true; }
                        Cat category = Cat.valueOf(args[1].toUpperCase(Locale.ROOT));
                        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        view.cat = category; view.page = args.length > 2 ? Math.max(0, Integer.parseInt(args[2])) : 0;
                        view.search = ""; view.filter = 0; view.pick = "";
                        open(player);
                    }
                    case "categories", "refresh" -> {
                        if (args[0].equalsIgnoreCase("categories")) {
                            View allView = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                            allView.cat = Cat.HOME;
                            allView.search = "";
                            allView.filter = 0;
                            allView.page = 0;
                        }
                        openCategoryDialog(player);
                    }
                    case "page" -> {
                        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        view.page = args.length > 1 ? Math.max(0, Integer.parseInt(args[1])) : 0;
                        open(player);
                    }
                    case "search" -> {
                        if (args.length < 2) { player.sendMessage("§e/panel search <từ khóa>"); return true; }
                        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        view.search = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).toLowerCase(Locale.ROOT);
                        view.page = 0; view.filter = 0; view.pick = "";
                        open(player);
                    }
                    case "clear" -> {
                        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        view.search = ""; view.page = 0; view.filter = 0; view.pick = "";
                        open(player);
                    }
                    case "filter" -> {
                        if (args.length < 2) { player.sendMessage("§e/panel filter <0|1|2|3>"); return true; }
                        int filter = Integer.parseInt(args[1]);
                        if (filter < 0 || filter > 3) { player.sendMessage("§cBộ lọc phải từ 0 đến 3."); return true; }
                        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
                        view.filter = filter; view.search = ""; view.pick = ""; view.page = 0;
                        open(player);
                    }
                    case "feature" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        openFeatureDialog(player, feature);
                    }
                    case "feature-toggle" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        toggle(feature);
                        openFeatureDialog(player, feature);
                    }
                    case "feature-value" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        if (feature.values.length == 0) return true;
                        int current = 0;
                        while (current < feature.values.length && feature.values[current] != value(feature)) current++;
                        getConfig().set("features." + feature.name() + ".value", feature.values[(current + 1) % feature.values.length]);
                        saveConfig();
                        openFeatureDialog(player, feature);
                    }
                    case "feature-favorite" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        Set<String> mine = favorites(player);
                        if (!mine.remove(feature.name())) mine.add(feature.name());
                        getConfig().set("favorites." + player.getUniqueId(), new ArrayList<>(mine));
                        saveConfig();
                        openFeatureDialog(player, feature);
                    }
                    case "toggle" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        toggle(feature); player.sendMessage(text(feature.title + ": " + (on(feature) ? "ĐÃ BẬT" : "ĐÃ TẮT"), ACCENT));
                        open(player);
                    }
                    case "value" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        if (feature.values.length == 0) { player.sendMessage("§cTính năng này không có mức cấu hình."); return true; }
                        int current = 0;
                        while (current < feature.values.length && feature.values[current] != value(feature)) current++;
                        getConfig().set("features." + feature.name() + ".value", feature.values[(current + 1) % feature.values.length]);
                        saveConfig(); open(player);
                    }
                    case "favorite" -> {
                        Feature feature = Feature.valueOf(args[1].toUpperCase(Locale.ROOT));
                        Set<String> mine = favorites(player);
                        if (!mine.remove(feature.name())) mine.add(feature.name());
                        getConfig().set("favorites." + player.getUniqueId(), new ArrayList<>(mine));
                        saveConfig(); open(player);
                    }
                    case "action" -> {
                        if (args.length < 2) return true;
                        Runnable action = panelActions.getOrDefault(player.getUniqueId(), Map.of()).get(args[1]);
                        if (action == null) { player.sendMessage("§cThao tác đã hết hạn. Mở lại /panel."); return true; }
                        action.run();
                        open(player);
                    }
                    default -> {
                        player.sendMessage("§e/panel · /panel cat <category> · /panel search <text> · /panel clear");
                        player.sendMessage("§e/panel toggle <FEATURE> · /panel value <FEATURE>");
                    }
                }
            } catch (IllegalArgumentException | IndexOutOfBoundsException exception) {
                player.sendMessage("§cTham số không hợp lệ. Dùng /panel để mở giao diện.");
            }
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("ability")) {
            if (!(sender instanceof Player player)) { sender.sendMessage("Lệnh này chỉ dùng trong game."); return true; }
            smp.activateTrim(player);
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("smp")) {
            if (args.length == 3 && args[0].equalsIgnoreCase("infuse") && sender instanceof Player player) {
                if (!smp.setInfusions(player, args[1], args[2])) sender.sendMessage("§cKhông hợp lệ. Dùng hai hiệu ứng khác nhau trong danh sách Infuse khi chế độ đang bật.");
                return true;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("spark") && sender instanceof Player player) { smp.spark(player); return true; }
            if (!sender.isOp() || !sender.hasPermission("panel.admin")) { sender.sendMessage("§cChỉ OP được dùng lệnh quản trị SMP."); return true; }
            if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
                Player target = getServer().getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage("§cKhông tìm thấy người chơi."); return true; }
                if (!smp.give(target, args[2])) { sender.sendMessage("§cID không hợp lệ. Ví dụ: gem_fire, glitch_blink, infuse_speed."); return true; }
                sender.sendMessage("§aĐã phát vật phẩm SMP cho " + target.getName() + "."); return true;
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("revive")) {
                Player target = getServer().getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage("§cNgười chơi cần hồi sinh phải đang online."); return true; }
                if (!on(Feature.LIFESTEAL)) { sender.sendMessage("§cLifesteal SMP hiện không hoạt động."); return true; }
                smp.revive(target); sender.sendMessage("§aĐã hồi sinh " + target.getName() + " với 3 tim."); return true;
            }
            sender.sendMessage("§e/smp give <player> <gem_fire|glitch_blink|infuse_speed>");
            sender.sendMessage("§e/smp revive <player>");
            sender.sendMessage("§e/smp infuse <primary> <support> | /smp spark"); return true;
        }
        if (cmd.getName().equalsIgnoreCase("announce")) {
            if (!sender.isOp() || !sender.hasPermission("panel.admin")) { sender.sendMessage("§cChỉ OP được dùng lệnh này."); return true; }
            if (!on(Feature.ANNOUNCE)) { sender.sendMessage("§cThông báo đang tắt trong /panel > Staff."); return true; }
            if (args.length < 1) { sender.sendMessage("§e/announce <tiêu đề> [nội dung]"); return true; }
            String headline = args[0].replace('&', '§');
            String subtitle = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)).replace('&', '§') : "";
            for (Player target : getServer().getOnlinePlayers()) {
                target.sendTitle(headline, subtitle, 10, 60, 15);
                target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f);
            }
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("back") || cmd.getName().equalsIgnoreCase("coords")
                || cmd.getName().equalsIgnoreCase("menti")) {
            if (!(sender instanceof Player player)) { sender.sendMessage("Lệnh này chỉ dùng trong game."); return true; }
            switch (cmd.getName().toLowerCase(Locale.ROOT)) {
                case "back" -> {
                    if (!on(Feature.BACK)) { player.sendMessage("§cLệnh /back đang tắt."); return true; }
                    Location destination = backLocations.remove(player.getUniqueId());
                    if (destination == null || destination.getWorld() == null) {
                        player.sendMessage("§cKhông có vị trí trước đó để quay lại."); return true;
                    }
                    player.teleportAsync(destination).thenAccept(ok -> getServer().getScheduler().runTask(this,
                        () -> player.sendMessage(ok ? "§aĐã quay lại vị trí trước đó." : "§cKhông thể quay lại vị trí đó.")));
                }
                case "coords" -> {
                    if (!on(Feature.COORDS)) { player.sendMessage("§cHUD tọa độ đang tắt."); return true; }
                    if (!coordsEnabled.remove(player.getUniqueId())) {
                        coordsEnabled.add(player.getUniqueId());
                        player.sendMessage("§aĐã bật HUD tọa độ. Dùng /coords lần nữa để tắt.");
                    } else player.sendMessage("§eĐã tắt HUD tọa độ.");
                }
                case "menti" -> {
                    if (!on(Feature.MENTIONS)) { player.sendMessage("§cNhắc tên trong chat đang tắt."); return true; }
                    if (!mentionEnabled.remove(player.getUniqueId())) {
                        mentionEnabled.add(player.getUniqueId());
                        player.sendMessage("§aĐã bật ping khi được nhắc tên. /menti để tắt.");
                    } else player.sendMessage("§eĐã tắt ping nhắc tên.");
                }
            }
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("kzitem")) {
            if (!sender.hasPermission("panel.admin")) { sender.sendMessage("§cBạn không có quyền."); return true; }
            if (args.length != 3 || !args[0].equalsIgnoreCase("give")) {
                sender.sendMessage("§e/kzitem give <player> <crab_claw|storm|deceit_bow|netherite_armor>");
                return true;
            }
            Player target = getServer().getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("§cKhông tìm thấy người chơi."); return true; }
            if (!on(Feature.CUSTOM_ITEMS)) { sender.sendMessage("§cVật phẩm tùy chỉnh đang tắt trong /panel > Items."); return true; }
            ItemStack custom = customItem(args[2]);
            if (custom == null) { sender.sendMessage("§cID vật phẩm không hợp lệ."); return true; }
            target.getInventory().addItem(custom).values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
            sender.sendMessage("§aĐã phát vật phẩm tùy chỉnh cho " + target.getName() + ".");
            return true;
        }
        if (sender instanceof Player p) open(p);
        return true;
    }

    private ActionButton panelButton(String label, String tooltip, String command) {
        return ActionButton.create(
            Component.text(label, NamedTextColor.WHITE),
            Component.text(tooltip, NamedTextColor.GRAY),
            180,
            DialogAction.staticAction(net.kyori.adventure.text.event.ClickEvent.runCommand(command))
        );
    }

    private ActionButton panelSuggestButton(String label, String tooltip, String command) {
        return ActionButton.create(Component.text(label, NamedTextColor.WHITE),
            Component.text(tooltip, NamedTextColor.GRAY), 180,
            DialogAction.staticAction(net.kyori.adventure.text.event.ClickEvent.suggestCommand(command)));
    }

    /**
     * Native Minecraft Dialog UI (Paper 1.21.11+).
     * Không mở inventory, không mở sách và không phụ thuộc web server/resource pack.
     */
    /**
     * Compact native Dialog landing page. Dialog API renders action buttons as a grid,
     * so keep the landing page intentionally short instead of dumping every category here.
     */
    private void openHomebasePanel(Player player) {
        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
        view.cat = Cat.HOME;
        view.page = 0;
        view.search = "";
        view.filter = 0;
        view.pick = "";
        panelActions.remove(player.getUniqueId());

        long enabledFeatures = Arrays.stream(Feature.values()).filter(this::on).count();
        Component body = Component.text("KZDTN CONTROL CENTER", ACCENT, TextDecoration.BOLD)
            .append(Component.newline())
            .append(Component.text("BOT MANAGEMENT  /  SERVER CONFIGURATION", NamedTextColor.GRAY))
            .append(Component.newline())
            .append(Component.newline())
            .append(Component.text("TPS ", NamedTextColor.DARK_GRAY))
            .append(Component.text(String.format(Locale.US, "%.1f", Math.min(20.0, getServer().getTPS()[0])), NamedTextColor.GREEN))
            .append(Component.text("     ONLINE ", NamedTextColor.DARK_GRAY))
            .append(Component.text(Integer.toString(getServer().getOnlinePlayers().size()), NamedTextColor.AQUA))
            .append(Component.text("     MODULES ", NamedTextColor.DARK_GRAY))
            .append(Component.text(enabledFeatures + "/" + Feature.values().length, NamedTextColor.GOLD))
            .append(Component.newline())
            .append(Component.newline())
            .append(Component.text("CORE SYSTEMS", ACCENT, TextDecoration.BOLD))
            .append(Component.newline())
            .append(Component.text("Combat AI · Bot Intelligence · Equipment AI · Team Bots", NamedTextColor.WHITE))
            .append(Component.newline())
            .append(Component.text("Chọn một hệ thống để mở cài đặt.", NamedTextColor.GRAY));

        List<ActionButton> buttons = List.of(
            panelButton("BOT INTELLIGENCE", "Quản lý Fake Player và hành vi bot", "/panel cat BOTS"),
            panelButton("TEAM BOTS", "Đội hình, vai trò và phối hợp đồng đội", "/panel cat BOT_TEAMS"),
            panelButton("COMBAT AI", "Combo, chiến đấu và luật PvP", "/panel cat COMBAT"),
            panelButton("EQUIPMENT AI", "Trang bị, vũ khí và vật phẩm của bot", "/panel cat BOTS"),
            panelButton("NETHER HORNS", "Quản lý Horn và quân Nether", "/panel cat HORNS"),
            panelButton("ORBITALS", "Nuke, Stab, Dog và Wither", "/panel cat ORBITALS"),
            panelButton("STRUCTURES", "Công trình và cấu trúc", "/panel cat STRUCTURES"),
            panelButton("ALL CATEGORIES", "Mở danh sách đầy đủ các danh mục", "/panel categories")
        );

        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("KZDTN  •  CONTROL PANEL", ACCENT, TextDecoration.BOLD))
                .canCloseWithEscape(true)
                .body(List.of(DialogBody.plainMessage(body, 360)))
                .build())
            .type(DialogType.multiAction(buttons, null, 2)));
        player.showDialog(dialog);
    }

    private ActionButton panelGridButton(String label, String tooltip, int width, String command) {
        return ActionButton.create(
            Component.text(label, NamedTextColor.WHITE),
            Component.text(tooltip, NamedTextColor.GRAY),
            width,
            DialogAction.staticAction(net.kyori.adventure.text.event.ClickEvent.runCommand(command))
        );
    }

    private ActionButton panelGridSuggestButton(String label, String tooltip, int width, String command) {
        return ActionButton.create(
            Component.text(label, NamedTextColor.WHITE),
            Component.text(tooltip, NamedTextColor.GRAY),
            width,
            DialogAction.staticAction(net.kyori.adventure.text.event.ClickEvent.suggestCommand(command))
        );
    }

    private void openCategoryDialog(Player player) {
        View view = views.computeIfAbsent(player.getUniqueId(), key -> new View());
        List<Row> list = rows(player, view);
        final int perPage = 10;
        int pages = Math.max(1, (list.size() + perPage - 1) / perPage);
        view.page = Math.max(0, Math.min(view.page, pages - 1));

        String heading = !view.search.isEmpty() ? "KẾT QUẢ TÌM KIẾM"
            : view.filter != 0 ? "BỘ LỌC: " + FILTERS[view.filter] : view.cat.title.toUpperCase(Locale.ROOT);
        int enabledFeatures = (int) Arrays.stream(Feature.values()).filter(this::on).count();
        Component body = Component.text("KZDTN BOT PL  •  TPS "
                + String.format(Locale.US, "%.1f", Math.min(20.0, getServer().getTPS()[0]))
                + "  •  ONLINE " + getServer().getOnlinePlayers().size()
                + "  •  ENABLED " + enabledFeatures + "/" + Feature.values().length,
                NamedTextColor.GRAY)
            .append(Component.newline())
            .append(Component.text("DANH MỤC  /  " + heading, ACCENT, TextDecoration.BOLD))
            .append(Component.newline())
            .append(Component.text("Chọn danh mục bên trái · chọn cài đặt ở giữa · thao tác nhanh bên phải.",
                NamedTextColor.DARK_GRAY));

        List<ActionButton> buttons = new ArrayList<>();
        Cat[] categories = Cat.values();
        int from = view.page * perPage;
        int to = Math.min(list.size(), from + perPage);
        int rowCount = Math.max(categories.length, to - from);

        for (int i = 0; i < rowCount; i++) {
            if (i < categories.length) {
                Cat category = categories[i];
                long count = Arrays.stream(Feature.values()).filter(feature -> feature.cat == category).count();
                boolean selected = category == view.cat && view.search.isEmpty() && view.filter == 0;
                buttons.add(panelGridButton((selected ? "◆ " : "◇ ") + category.title + "  " + count,
                    "Mở danh mục " + category.title, 150, "/panel cat " + category.name()));
            } else {
                buttons.add(panelGridButton(" ", " ", 150, "/panel refresh"));
            }

            int rowIndex = from + i;
            if (rowIndex < to) {
                Row row = list.get(rowIndex);
                String label = PlainTextComponentSerializer.plainText().serialize(row.name());
                if (row.feature() != null) {
                    Feature feature = row.feature();
                    buttons.add(panelGridButton((on(feature) ? "◆ " : "◇ ") + label,
                        row.info() == null ? feature.title : row.info(), 330, "/panel feature " + feature.name()));
                    buttons.add(panelGridButton(on(feature) ? "●" : "○",
                        on(feature) ? "Tắt chức năng" : "Bật chức năng", 44, "/panel feature-toggle " + feature.name()));
                    buttons.add(panelGridButton("›", "Mở cài đặt chi tiết", 54, "/panel feature " + feature.name()));
                } else {
                    String actionId = Integer.toString(i);
                    Map<String, Runnable> actions = panelActions.computeIfAbsent(player.getUniqueId(), key -> new LinkedHashMap<>());
                    actions.put(actionId, row.open() == null ? () -> {} : row.open());
                    buttons.add(panelGridButton("◆ " + label, row.info() == null ? label : row.info(),
                        330, "/panel action " + actionId));
                    buttons.add(panelGridButton(" ", " ", 44, "/panel refresh"));
                    buttons.add(panelGridButton("›", "Mở mục", 54, "/panel action " + actionId));
                }
            } else {
                buttons.add(panelGridButton(" ", " ", 330, "/panel refresh"));
                buttons.add(panelGridButton(" ", " ", 44, "/panel refresh"));
                buttons.add(panelGridButton(" ", " ", 54, "/panel refresh"));
            }
        }

        buttons.add(panelGridSuggestButton("⌕ TÌM", "Nhập từ khóa tìm chức năng", 150, "/panel search "));
        buttons.add(panelGridButton("TRANG " + (view.page + 1) + "/" + pages + " · " + FILTERS[view.filter],
            "Đổi bộ lọc hoặc xem trang", 330, "/panel filter " + ((view.filter + 1) % FILTERS.length)));
        buttons.add(panelGridButton("‹", "Trang trước", 44, "/panel page " + Math.max(0, view.page - 1)));
        buttons.add(panelGridButton("›", "Trang sau", 54, "/panel page " + Math.min(pages - 1, view.page + 1)));

        buttons.add(panelGridButton("⌂ HOME", "Về trang chính", 150, "/panel cat HOME"));
        buttons.add(panelGridButton("XÓA TÌM KIẾM", "Xóa tìm kiếm và bộ lọc", 330, "/panel clear"));
        buttons.add(panelGridButton("↶", "Quay lại", 44, "/panel refresh"));
        buttons.add(panelGridButton("✕", "Xóa tìm kiếm và bộ lọc", 54, "/panel clear"));

        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("KZDTN  •  CONTROL PANEL", ACCENT, TextDecoration.BOLD))
                .canCloseWithEscape(true)
                .body(List.of(DialogBody.plainMessage(body, 170)))
                .build())
            .type(DialogType.multiAction(List.copyOf(buttons), null, 4)));
        player.showDialog(dialog);
    }

    private void openFeatureDialog(Player player, Feature feature) {
        Component body = Component.text(feature.title, ACCENT, TextDecoration.BOLD)
            .append(Component.newline())
            .append(Component.text(feature.info, NamedTextColor.GRAY))
            .append(Component.newline())
            .append(Component.newline())
            .append(Component.text("TRẠNG THÁI  ", NamedTextColor.GRAY))
            .append(Component.text(on(feature) ? "● ĐANG BẬT" : "○ ĐANG TẮT",
                on(feature) ? NamedTextColor.GREEN : NamedTextColor.RED));
        if (feature.values.length > 0) {
            body = body.append(Component.newline())
                .append(Component.text("GIÁ TRỊ  ", NamedTextColor.GRAY))
                .append(Component.text(value(feature) + (feature.unit == null ? "" : " " + feature.unit), NamedTextColor.AQUA));
        }

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(panelButton(on(feature) ? "● TẮT CHỨC NĂNG" : "○ BẬT CHỨC NĂNG",
            "Thay đổi trạng thái " + feature.title, "/panel feature-toggle " + feature.name()));
        if (feature.values.length > 0) {
            buttons.add(panelButton("⚙ ĐỔI GIÁ TRỊ",
                "Giá trị hiện tại: " + value(feature) + (feature.unit == null ? "" : " " + feature.unit),
                "/panel feature-value " + feature.name()));
        }
        buttons.add(panelButton(favorites(player).contains(feature.name()) ? "★ BỎ YÊU THÍCH" : "☆ THÊM YÊU THÍCH",
            "Đánh dấu chức năng", "/panel feature-favorite " + feature.name()));
        buttons.add(panelButton("← QUAY LẠI PANEL", "Trở về danh mục", "/panel home"));

        final Component featureDialogBody = body;
        final List<ActionButton> featureDialogButtons = List.copyOf(buttons);
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("KZDTN  •  FEATURE SETTINGS", ACCENT, TextDecoration.BOLD))
                .canCloseWithEscape(true)
                .body(List.of(DialogBody.plainMessage(featureDialogBody, 460)))
                .build())
            .type(DialogType.multiAction(featureDialogButtons, null, 2)));
        player.showDialog(dialog);
    }

    /** /panel dùng Dialog API; Inventory GUI cũ được giữ lại để tránh xóa nhầm logic không liên quan. */
    private void open(Player player) {
        views.computeIfAbsent(player.getUniqueId(), key -> new View());
        openCategoryDialog(player);
    }

    private boolean handleHornCommand(org.bukkit.command.CommandSender sender, String[] args) {
        if (!sender.isOp() || !sender.hasPermission("panel.admin")) {
            sender.sendMessage("§cBạn không có quyền sử dụng /horn.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage("§6Horn commands:");
            sender.sendMessage("§e/horn list");
            sender.sendMessage("§e/horn give <player> <mini|sky|war|formation>");
            sender.sendMessage("§e/horn giveall <mini|sky|war|formation>");
            sender.sendMessage("§e/horn summon <mini|sky|war>  §7- gọi quân Nether trực tiếp");
            sender.sendMessage("§e/horn clear [all]  §7- thu hồi quân Nether");
            sender.sendMessage("§e/horn settings list|cycle <key>");
            sender.sendMessage("§e/horn kit [cycle]  §7- xem/đổi kit quân Nether của bạn");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                sender.sendMessage("§6Danh sách Horn:");
                sender.sendMessage("§emini §7- Mini Portal Horn (mini portal riêng từng bot)");
                sender.sendMessage("§esky §7- Sky Portal Horn (cổng lớn trên cao, Ghast cavalry)");
                sender.sendMessage("§ewar §7- Nether War Horn (kết hợp mini portal và cổng lớn)");
                sender.sendMessage("§eformation §7- Formation Horn (tập hợp bot cùng team)");
            }
            case "give" -> {
                if (args.length != 3) return false;
                Player target = getServer().getPlayerExact(args[1]);
                if (target == null) { sender.sendMessage("§cKhông tìm thấy người chơi: " + args[1]); return true; }
                String id = hornItemId(args[2]);
                if (id == null) { sender.sendMessage("§cHorn không hợp lệ. Dùng /horn list."); return true; }
                if (!smp.give(target, id)) { sender.sendMessage("§cKhông thể cấp Horn."); return true; }
                sender.sendMessage("§aĐã cấp " + args[2] + " Horn cho " + target.getName() + ".");
            }
            case "giveall" -> {
                if (args.length != 2) return false;
                String id = hornItemId(args[1]);
                if (id == null) { sender.sendMessage("§cHorn không hợp lệ. Dùng /horn list."); return true; }
                int given = 0;
                for (Player target : getServer().getOnlinePlayers()) if (smp.give(target, id)) given++;
                sender.sendMessage("§aĐã cấp Horn cho " + given + " người chơi.");
            }
            case "summon" -> {
                if (!on(Feature.HORN)) { sender.sendMessage("§cHorn đang tắt trong /panel > Horns."); return true; }
                if (!(sender instanceof Player player)) { sender.sendMessage("§cLệnh này chỉ dùng trong game."); return true; }
                if (args.length != 2) return false;
                int type = switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "mini" -> 1;
                    case "sky" -> 2;
                    case "war" -> 3;
                    default -> 0;
                };
                if (type == 0) { sender.sendMessage("§cDùng: /horn summon <mini|sky|war>"); return true; }
                bots.summonNetherArmy(player, type);
            }
            case "clear" -> {
                if (args.length > 2 || (args.length == 2 && !args[1].equalsIgnoreCase("all"))) return false;
                if (args.length == 2 || !(sender instanceof Player player)) {
                    bots.clearNetherArmy(null);
                    sender.sendMessage("§aĐã thu hồi toàn bộ quân Nether.");
                } else {
                    bots.clearNetherArmy(player.getUniqueId());
                    sender.sendMessage("§aĐã thu hồi quân Nether của bạn.");
                }
            }
            case "settings" -> {
                List<String> keys = List.of("army-per-wave", "waves", "max-army", "wave-delay-ticks",
                    "ghast-rider-percent", "portal-height", "spawn-spread", "mini-portals", "portal-particles", "portal-sounds");
                if (args.length == 1 || args[1].equalsIgnoreCase("list")) {
                    sender.sendMessage("§6Horn settings:");
                    for (String key : keys) sender.sendMessage("§e" + key + " §7= §f" + bots.hornSetting(key));
                    return true;
                }
                if (args.length != 3 || !args[1].equalsIgnoreCase("cycle") || !keys.contains(args[2])) return false;
                sender.sendMessage("§aHorn " + args[2] + " = §f" + bots.cycleHornSetting(args[2]));
            }
            case "kit" -> {
                if (!(sender instanceof Player player)) { sender.sendMessage("§cLệnh này chỉ dùng trong game."); return true; }
                if (args.length == 1) {
                    sender.sendMessage("§6Kit quân Nether: §e" + bots.netherKitSetting(player));
                } else if (args.length == 2 && args[1].equalsIgnoreCase("cycle")) {
                    sender.sendMessage("§aKit quân Nether tiếp theo: §e" + bots.cycleNetherKit(player));
                } else return false;
            }
            default -> { sender.sendMessage("§cLệnh không hợp lệ. Dùng /horn help."); }
        }
        return true;
    }

    private String hornItemId(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "mini" -> "nether_horn_mini";
            case "sky" -> "nether_horn_sky";
            case "war" -> "nether_horn_war";
            case "formation" -> "formation_horn";
            default -> null;
        };
    }

    @Override
    public List<String> onTabComplete(org.bukkit.command.CommandSender sender, org.bukkit.command.Command command,
                                      String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("panel")) {
            if (args.length == 1) return List.of("home", "cat", "search", "filter", "clear", "toggle", "value", "favorite")
                .stream().filter(x -> x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && (args[0].equalsIgnoreCase("cat") || args[0].equalsIgnoreCase("category")))
                return Arrays.stream(Cat.values()).map(c -> c.name().toLowerCase(Locale.ROOT))
                    .filter(x -> x.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && args[0].equalsIgnoreCase("filter"))
                return List.of("0", "1", "2", "3").stream().filter(x -> x.startsWith(args[1])).toList();
            if (args.length == 2 && List.of("toggle", "value", "favorite").contains(args[0].toLowerCase(Locale.ROOT)))
                return Arrays.stream(Feature.values()).map(Enum::name)
                    .filter(x -> x.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            return List.of();
        }
        if (command.getName().equalsIgnoreCase("horn")) {
            if (args.length == 1) return List.of("help", "list", "give", "giveall", "summon", "clear", "settings", "kit")
                .stream().filter(x -> x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("giveall")))
                return (args[0].equalsIgnoreCase("give") ? getServer().getOnlinePlayers().stream().map(Player::getName).toList()
                    : List.of("mini", "sky", "war", "formation")).stream()
                    .filter(x -> x.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 3 && args[0].equalsIgnoreCase("give"))
                return List.of("mini", "sky", "war", "formation").stream()
                    .filter(x -> x.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && args[0].equalsIgnoreCase("summon"))
                return List.of("mini", "sky", "war").stream().filter(x -> x.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && args[0].equalsIgnoreCase("settings"))
                return List.of("list", "cycle").stream().filter(x -> x.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 3 && args[0].equalsIgnoreCase("settings") && args[1].equalsIgnoreCase("cycle"))
                return List.of("army-per-wave", "waves", "max-army", "wave-delay-ticks", "ghast-rider-percent",
                    "portal-height", "spawn-spread", "mini-portals", "portal-particles", "portal-sounds")
                    .stream().filter(x -> x.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && args[0].equalsIgnoreCase("kit"))
                return List.of("cycle").stream().filter(x -> x.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            return List.of();
        }
        if (command.getName().equalsIgnoreCase("smp")) {
            if (args.length == 1) return List.of("give", "revive", "infuse", "spark").stream().filter(x -> x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("revive")))
                return getServer().getOnlinePlayers().stream().map(Player::getName).filter(x -> x.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 2 && args[0].equalsIgnoreCase("infuse"))
                return List.of("emerald","ocean","speed","fire","invisibility","thunder","regeneration","frost","feather","haste","strength","heart").stream().filter(x -> x.startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 3 && args[0].equalsIgnoreCase("infuse"))
                return List.of("emerald","ocean","speed","fire","invisibility","thunder","regeneration","frost","feather","haste","strength","heart").stream().filter(x -> x.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
            if (args.length == 3 && args[0].equalsIgnoreCase("give"))
                return List.of("rain_rod","null_rod","minecart_cannon","nether_horn","gem_astra","gem_fire","gem_flux","gem_life","gem_puff","gem_speed","gem_strength","gem_wealth",
                    "glitch_blink","glitch_rewind","glitch_swap","glitch_blue_screen","glitch_dash","glitch_xray","glitch_virus","glitch_phase","glitch_clone","glitch_gravity","glitch_freeze","glitch_bounce","glitch_shock","glitch_invisibility","glitch_heal","glitch_firewall","glitch_pull","glitch_push","glitch_silence","glitch_rift","glitch_time_stop",
                    "infuse_emerald","infuse_ocean","infuse_speed","infuse_fire","infuse_invisibility","infuse_thunder","infuse_regeneration","infuse_frost","infuse_feather","infuse_haste","infuse_strength","infuse_heart").stream().filter(x -> x.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
            return List.of();
        }
        if (!command.getName().equalsIgnoreCase("kzitem")) return List.of();
        if (args.length == 1) return List.of("give").stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        if (args.length == 3) return List.of("crab_claw", "storm", "deceit_bow", "netherite_armor")
            .stream().filter(s -> s.startsWith(args[2].toLowerCase(Locale.ROOT))).toList();
        return List.of();
    }

    private Row toggleRow(Feature f) {
        return new Row(Component.text(f.title, NamedTextColor.WHITE), f.info, () -> toggle(f), f);
    }

    private Row row(String label, String info, Runnable run) {
        return new Row(Component.text(label, NamedTextColor.WHITE), info, run, null);
    }

    private static final List<Feature> SMP_MODES = List.of(
        Feature.ORBITAL, Feature.HORN, Feature.BLISS, Feature.GLITCH, Feature.INFUSE,
        Feature.LIFESTEAL, Feature.RANKED, Feature.STRENGTH, Feature.TRIM, Feature.LEVEL
    );

    private void toggle(Feature f) {
        boolean enable = !on(f);
        getConfig().set("features." + f.name() + ".on", enable);
        saveConfig();
        applyNow(f);
        if (SMP_MODES.contains(f)) {
            smp.modeChanged();
            if (enable) getServer().broadcast(text("§dSMP đang hoạt động: §f" + f.title, NamedTextColor.LIGHT_PURPLE));
            else getServer().broadcast(text("§7Đã tắt SMP: " + f.title, NamedTextColor.GRAY));
        }
    }

    private List<Row> rows(Player p, View v) {
        List<Row> list = new ArrayList<>();
        Set<String> fav = favorites(p);
        if (!v.pick.isEmpty()) {
            for (Player t : getServer().getOnlinePlayers())
                list.add(row(t.getName(), "Chọn người chơi này", () -> useOn(p, t, v.pick)));
            return list;
        }
        if (!v.search.isEmpty() || v.filter != 0) {
            for (Feature f : Feature.values()) {
                if (!v.search.isEmpty() && !(f.title + " " + f.info + " " + f.cat.title).toLowerCase(Locale.ROOT).contains(v.search)) continue;
                if (v.filter == 1 && !on(f) || v.filter == 2 && on(f)) continue;
                if (v.filter == 3 && !fav.contains(f.name())) continue;
                list.add(toggleRow(f));
            }
            return list;
        }
        if (v.cat == Cat.HOME) {
            list.add(row("Tổng quan máy chủ", "TPS " + String.format(Locale.US, "%.1f", Math.min(20.0, getServer().getTPS()[0]))
                + " · " + getServer().getOnlinePlayers().size() + " người chơi trực tuyến",
                () -> p.sendMessage(text("KzdtnBOTpl · " + getServer().getOnlinePlayers().size() + " người chơi online", ACCENT))));
            for (Feature f : Feature.values()) if (fav.contains(f.name())) list.add(toggleRow(f));
            list.add(row("Tra cứu người chơi", "Máu, đội, hạng, sức mạnh, tim", () -> v.pick = "look"));
            list.add(row("Tải lại cấu hình", "Đọc lại config.yml", () -> {
                reloadConfig();
                getServer().getOnlinePlayers().forEach(smp::setup);
                p.sendMessage(text("Đã tải lại cấu hình.", NamedTextColor.GREEN));
            }));
            return list;
        }
        if (v.cat == Cat.ORBITALS) {
            list.add(toggleRow(Feature.ORBITAL));
            list.add(row("Orbital · TNT: " + smp.orbitalTntCount(), "Chọn 100 / 250 / 500 / 750 / 1.000 TNT.",
                () -> p.sendMessage(text("Orbital TNT: " + smp.cycleOrbitalTntCount(), ACCENT))));
            list.add(row("Orbital · Số vòng: " + smp.orbitalRingCount(), "Số vòng TNT đồng tâm.",
                () -> p.sendMessage(text("Orbital rings: " + smp.cycleOrbitalRingCount(), ACCENT))));
            list.add(row("Orbital · TNT mỗi tick: " + smp.orbitalSpawnPerTick(), "Điều chỉnh tốc độ tạo TNT.",
                () -> p.sendMessage(text("TNT mỗi tick: " + smp.cycleOrbitalSpawnPerTick(), ACCENT))));
            list.add(row("Đội hình Nuke: " + smp.orbitalPattern("nuke"), "Đổi kiểu Rings / Double Rings / Flower / Original / Even.",
                () -> p.sendMessage(text("Orbital Nuke: " + smp.cycleOrbitalPattern("nuke"), ACCENT))));
            list.add(row("Đội hình Stab: " + smp.orbitalPattern("stab"), "Đổi kiểu đội hình TNT.",
                () -> p.sendMessage(text("Orbital Stab: " + smp.cycleOrbitalPattern("stab"), ACCENT))));
            list.add(itemGiveRow(p, "Orbital Nuke", Material.TNT, "cannon_nuke", "Cần câu gọi mưa TNT."));
            list.add(itemGiveRow(p, "Orbital Stab", Material.TRIDENT, "cannon_stab", "Cần câu gọi loạt TNT từ trên cao."));
            list.add(itemGiveRow(p, "Orbital Wither", Material.WITHER_SKELETON_SKULL, "cannon_wither", "Bắn Wither Skull."));
            list.add(itemGiveRow(p, "Orbital Dog", Material.BONE, "cannon_dog", "Triệu hồi bầy sói."));
            list.add(itemGiveRow(p, "Null Pearl Orbital", Material.ENDER_PEARL, "cannon_null_pearl", "Gọi quân Null tại điểm ngắm; dùng chung giới hạn 200 bot."));
            list.add(itemGiveRow(p, "Portal Orbital", Material.TNT_MINECART, "cannon_portal", "Mở vòng cổng và phóng TNT minecart về điểm ngắm."));
            list.add(itemGiveRow(p, "Wind Charge Orbital", Material.WIND_CHARGE, "cannon_wind", "Tạo luồng gió hất văng thực thể quanh điểm ngắm."));
            list.add(itemGiveRow(p, "Soul Keeper Orbital", Material.SOUL_LANTERN, "cannon_soul", "Triệu hồi Vex linh hồn có thời hạn."));
            list.add(itemGiveRow(p, "Mob Orbital", Material.SCULK_SHRIEKER, "cannon_mob", "Triệu hồi Warden có thời hạn."));
            list.add(itemGiveRow(p, "Rail Gun", Material.CROSSBOW, "cannon_railgun", "Bắn mũi tên xuyên phá tốc độ cao."));
            list.add(itemGiveRow(p, "Mafia Rod", Material.LEAD, "cannon_mafia", "Khống chế người chơi tại điểm ngắm."));
            list.add(itemGiveRow(p, "Portal Stasis", Material.RESPAWN_ANCHOR, "cannon_portal_stasis", "Tạo hiệu ứng portal và khóa mục tiêu."));
            list.add(itemGiveRow(p, "Stasis Rod", Material.FISHING_ROD, "stasis_rod", "Lưu vị trí rồi dịch chuyển quay về."));
            list.add(itemGiveRow(p, "Null Horn", Material.GOAT_HORN, "null_horn", "Gọi đội quân Null."));
            list.add(itemGiveRow(p, "Null Totem", Material.TOTEM_OF_UNDYING, "null_totem", "Kích hoạt quân Null và tiêu hao Totem."));
            list.add(itemGiveRow(p, "Stasis Totem", Material.TOTEM_OF_UNDYING, "stasis_totem", "Tiêu Totem để quay về mốc đã đặt bằng Stasis Rod."));
            list.add(itemGiveRow(p, "Farlands Orbital Cannon", Material.DISPENSER, "cannon_farlands", "Cannon tầm xa với đợt TNT từ độ cao lớn."));
            list.add(itemGiveRow(p, "Pearl Orbital TNT", Material.ENDER_PEARL, "cannon_pearl_tnt", "Nuke đội hình Flower tại điểm ngắm."));
            list.add(row("Soul Keeper · số lượng: " + getConfig().getInt("unstable.orbitals.soul-count", 6),
                "Chuyển số Vex được triệu hồi: 2 / 4 / 6 / 8 / 12.", () -> {
                    int[] values = {2, 4, 6, 8, 12};
                    int current = getConfig().getInt("unstable.orbitals.soul-count", 6);
                    int next = values[0];
                    for (int i = 0; i < values.length; i++) if (values[i] == current) { next = values[(i + 1) % values.length]; break; }
                    getConfig().set("unstable.orbitals.soul-count", next);
                    saveConfig();
                    p.sendMessage(text("Soul Keeper: " + next + " Vex", ACCENT));
                }));
            list.add(row("Mob Orbital · Warden: " + getConfig().getInt("unstable.orbitals.warden-count", 2),
                "Chuyển số Warden được triệu hồi: 1 / 2 / 3.", () -> {
                    int current = getConfig().getInt("unstable.orbitals.warden-count", 2);
                    int next = current >= 3 ? 1 : current + 1;
                    getConfig().set("unstable.orbitals.warden-count", next);
                    saveConfig();
                    p.sendMessage(text("Mob Orbital: " + next + " Warden", ACCENT));
                }));
            return list;
        }
        if (v.cat == Cat.HORNS) {
            list.add(toggleRow(Feature.HORN));
            list.add(itemGiveRow(p, "Nether Army Horn", Material.GOAT_HORN, "nether_horn", "Triệu hồi quân Nether qua cổng."));
            for (String key : List.of("army-per-wave","waves","max-army","wave-delay-ticks","ghast-rider-percent","portal-height","spawn-spread","mini-portals","portal-particles","portal-sounds"))
                list.add(row("Horn · " + key + ": " + bots.hornSetting(key), "Nhấn để chuyển sang giá trị kế tiếp.",
                    () -> p.sendMessage(text(key + ": " + bots.cycleHornSetting(key), ACCENT))));
            list.add(itemGiveRow(p, "Formation Horn", Material.GOAT_HORN, "formation_horn", "Tập hợp bot theo đội hình."));
            list.add(row("Horn · Kit Nether: " + bots.netherKitSetting(p), "Chọn kit cho quân Nether.",
                () -> p.sendMessage(text("Kit Nether: " + bots.cycleNetherKit(p), ACCENT))));
            for (String key : List.of("shape","radius","spacing","horn"))
                list.add(row("Formation · " + key + ": " + bots.formationSetting(key), "Nhấn để chuyển cấu hình.",
                    () -> p.sendMessage(text(key + ": " + bots.cycleFormationSetting(key), ACCENT))));
            return list;
        }
        if (v.cat == Cat.DIMENSIONS) {
            list.add(structureRow(p, "Overworld", Material.GRASS_BLOCK, "Chiều không gian chính.", "Thế giới bề mặt Minecraft."));
            list.add(structureRow(p, "Nether", Material.NETHERRACK, "Chiều không gian Nether.", "Vùng đất Nether."));
            list.add(structureRow(p, "The End", Material.END_STONE, "Chiều không gian The End.", "Quần đảo End."));
            return list;
        }
        if (v.cat == Cat.BOTS) { for (var e : bots.entries(p)) list.add(row(e.label(), e.info(), e.click())); return list; }
        if (v.cat == Cat.BOT_TEAMS) { for (var e : bots.teamEntries(p)) list.add(row(e.label(), e.info(), e.click())); return list; }
        if (v.cat == Cat.STAFF) {
            list.add(row("Tàng hình: " + (vanished.contains(p.getUniqueId()) ? "BẬT" : "TẮT"), "Ẩn bạn khỏi người khác", () -> vanish(p)));
            list.add(row("Đóng băng người chơi", "Bấm để chọn người chơi", () -> v.pick = "freeze"));
            list.add(row("Xem túi đồ", "Mở túi đồ người chơi", () -> v.pick = "inv"));
            list.add(row("Hồi máu tất cả", "Máu và thức ăn", () -> getServer().getOnlinePlayers().forEach(t -> {
                var max = t.getAttribute(Attribute.MAX_HEALTH);
                if (!t.isDead() && max != null) t.setHealth(max.getValue());
                t.setFoodLevel(20);
            })));
            list.add(row("Dọn đồ rơi", "Xóa vật phẩm dưới đất", () -> getServer().getWorlds().forEach(w -> w.getEntitiesByClass(Item.class).forEach(Entity::remove))));
            return list;
        }
        if (v.cat == Cat.PLUGINS) {
            list.add(row("Hồi sinh Lifesteal", "Cho người chơi 3 tim", () -> v.pick = "revive"));
            for (Feature f : SMP_MODES) if (f.cat == Cat.PLUGINS) list.add(toggleRow(f));
            return list;
        }
        if (v.cat == Cat.STRUCTURES) {
            list.add(structureRow(p, "2v1000", Material.IRON_SWORD, "Sự kiện chiến đấu 2 người đối đầu đội quân 1.000 người của LAW.", "Chiến trường Unstable SMP."));
            list.add(structureRow(p, "Chợ đen", Material.EMERALD, "Khu giao dịch ngầm.", "Địa điểm trong lore Unstable SMP."));
            list.add(structureRow(p, "Làng cầu", Material.OAK_PLANKS, "Địa điểm Bridge Village.", "Khu làng trong thế giới SMP."));
            list.add(structureRow(p, "Spawn Cindercrest", Material.LAVA_BUCKET, "Khu Spawn Cindercrest.", "Khu vực có bẫy dung nham."));
            list.add(structureRow(p, "Văn minh Nether", Material.NETHERRACK, "Nền văn minh Nether.", "Lực lượng sinh sống tại Nether."));
            return list;
        }
        for (Feature f : Feature.values()) if (f.cat == v.cat) list.add(toggleRow(f));
        return list;
    }

    private Row itemGiveRow(Player player, String name, Material iconMaterial, String itemId, String info) {
        return new Row(Component.text(name, NamedTextColor.GOLD), info + " Nhấn để nhận vật phẩm.",
            () -> {
                Feature requiredFeature = (itemId.startsWith("cannon_") || itemId.equals("stasis_rod") || itemId.equals("stasis_totem")
                        || itemId.equals("null_horn") || itemId.equals("null_totem")) ? Feature.ORBITAL
                    : (itemId.startsWith("nether_horn") || itemId.equals("formation_horn"))
                        ? Feature.HORN : Feature.CUSTOM_ITEMS;
                if (!on(requiredFeature)) {
                    player.sendMessage(text("Hãy bật mục " + requiredFeature.title + " trong Panel trước.", NamedTextColor.RED));
                    return;
                }
                if (smp.give(player, itemId)) {
                    player.sendMessage(text("Đã cấp " + name + " vào túi đồ.", ACCENT));
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 1.25f);
                } else player.sendMessage(text("Không thể cấp " + name + ".", NamedTextColor.RED));
            }, null);
    }

    private Row structureRow(Player player, String name, Material material, String... pages) {
        return new Row(Component.text(name, NamedTextColor.WHITE), pages[0], () -> {
            Component[] bookPages = Arrays.stream(pages).map(Component::text).toArray(Component[]::new);
            player.openBook(net.kyori.adventure.inventory.Book.book(Component.text(name, ACCENT),
                Component.text("KzdtnBOTpl"), bookPages));
        }, null);
    }

    private void useOn(Player admin, Player target, String mode) {
        View view = views.get(admin.getUniqueId());
        view.pick = "";
        switch (mode) {
            case "inv" -> admin.openInventory(target.getInventory());
            case "freeze" -> {
                if (!frozen.remove(target.getUniqueId())) frozen.add(target.getUniqueId());
                admin.sendMessage(text(target.getName() + (frozen.contains(target.getUniqueId()) ? " bị đóng băng" : " được thả"), NamedTextColor.AQUA));
            }
            case "revive" -> smp.revive(target);
            default -> admin.sendMessage(text(target.getName() + ": máu " + (int) target.getHealth()
                + ", đội " + bots.teamName(target) + ", hạng " + smp.get(target.getUniqueId(), "rank", 0)
                + ", sức mạnh " + smp.get(target.getUniqueId(), "strength", 0)
                + ", tim " + smp.get(target.getUniqueId(), "hearts", 10), NamedTextColor.YELLOW));
        }
    }

    private void vanish(Player player) {
        boolean hide = !vanished.remove(player.getUniqueId());
        if (hide) vanished.add(player.getUniqueId());
        for (Player other : getServer().getOnlinePlayers()) {
            if (hide) other.hidePlayer(this, player); else other.showPlayer(this, player);
        }
    }

    private ItemStack guiItem(Material material, String title, String lore, boolean selected) {
        return guiItem(material, Component.text(title, selected ? ACCENT : NamedTextColor.WHITE), lore);
    }

    private ItemStack guiItem(Material material, Component title, String lore) {
        ItemStack item = new ItemStack(material == null || material.isAir() ? Material.PAPER : material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(title);
        if (lore != null && !lore.isBlank()) meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        item.setItemMeta(meta);
        return item;
    }

    private Component categoryTitle(Cat category, boolean selected) {
        String glyph = switch (category) {
            case HOME -> "⌂"; case ORBITALS -> "✦"; case BOTS -> "♟"; case BOT_TEAMS -> "⬟";
            case HORNS -> "♫"; case DIMENSIONS -> "◉"; case STRUCTURES -> "▦";
            case COMBAT -> "⚔"; case ITEMS -> "◆"; case WORLD -> "☼"; case PLAYERS -> "♙";
            case STAFF -> "⚑"; case PLUGINS -> "✧";
        };
        return Component.text(glyph, ACCENT).font(Key.key("kzdtn", "default"))
            .append(Component.text(" " + category.title, selected ? ACCENT : NamedTextColor.WHITE));
    }

    private ItemStack filler(Material material) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(" "));
        item.setItemMeta(meta);
        return item;
    }

private void openInventoryLegacy(Player player) {
        View view = views.computeIfAbsent(player.getUniqueId(), k -> new View());
        List<Row> list = rows(player, view);
        final int perPage = 28;
        int pages = Math.max(1, (list.size() + perPage - 1) / perPage);
        view.page = Math.max(0, Math.min(view.page, pages - 1));

        int active = (int) Arrays.stream(Feature.values()).filter(this::on).count();
        PanelHolder holder = new PanelHolder(player.getUniqueId());
        Inventory inventory = Bukkit.createInventory(holder, 54,
            Component.text("⚡ KZDTN  /  " + (view.search.isEmpty() ? view.cat.title : "SEARCH"), ACCENT));
        holder.inventory = inventory;
        Map<Integer, Row> actions = new HashMap<>();

        // Nền tối: sidebar 2 cột, phần nội dung 7 cột.
        for (int slot = 0; slot < 54; slot++) {
            int column = slot % 9;
            inventory.setItem(slot, filler(column < 2 ? Material.BLACK_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE));
        }

        Cat[] categories = Cat.values();
        int[] navSlots = {0, 1, 9, 10, 18, 19, 27, 28, 36, 37, 45, 46};
        int navPage = Math.max(0, Math.min(view.tabPage, (categories.length - 1) / navSlots.length));
        view.tabPage = navPage;
        int navStart = navPage * navSlots.length;
        for (int i = 0; i < navSlots.length; i++) {
            int index = navStart + i;
            if (index >= categories.length) break;
            Cat category = categories[index];
            Material icon = Material.matchMaterial(category.sprite.substring(category.sprite.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT));
            boolean selected = category == view.cat && view.search.isEmpty();
            inventory.setItem(navSlots[i], guiItem(icon, categoryTitle(category, selected),
                selected ? "● ĐANG CHỌN" : "Mở mục " + category.title));
        }
        inventory.setItem(8, guiItem(Material.COMPASS,
            "Danh mục " + (navPage + 1) + "/" + Math.max(1, (categories.length + navSlots.length - 1) / navSlots.length),
            "Nhấn để xem nhóm danh mục tiếp theo", false));

        // Thanh tiêu đề và trạng thái tổng quan.
        inventory.setItem(3, guiItem(Material.LIGHTNING_ROD,
            Component.text("ϟ KZDTN  /  " + (view.search.isEmpty() ? view.cat.title : "KẾT QUẢ TÌM KIẾM"), ACCENT),
            active + "/" + Feature.values().length + " module đang bật"));
        inventory.setItem(5, guiItem(Material.PLAYER_HEAD, "Người chơi trực tuyến",
            getServer().getOnlinePlayers().size() + " người", false));
        inventory.setItem(7, guiItem(Material.CLOCK, "TPS máy chủ",
            String.format(Locale.US, "%.1f", Math.min(20.0, getServer().getTPS()[0])), false));

        // Thẻ chức năng trong vùng nội dung, 7 cột x 4 hàng.
        int[] contentSlots = {
            11,12,13,14,15,16,17,
            20,21,22,23,24,25,26,
            29,30,31,32,33,34,35,
            38,39,40,41,42,43,44
        };
        for (int i = 0; i < contentSlots.length; i++) {
            int index = view.page * perPage + i;
            if (index >= list.size()) break;
            Row row = list.get(index);
            Material material = row.feature() != null ? row.feature().icon : Material.PAPER;
            ItemStack item = guiItem(material, PlainTextComponentSerializer.plainText().serialize(row.name()),
                row.info(), row.feature() != null && on(row.feature()));
            if (row.feature() != null) {
                ItemMeta meta = item.getItemMeta();
                List<Component> lore = new ArrayList<>();
                lore.add(Component.text(row.info(), NamedTextColor.GRAY));
                lore.add(Component.text(on(row.feature()) ? "● ĐANG BẬT" : "○ ĐANG TẮT",
                    on(row.feature()) ? ACCENT : NamedTextColor.DARK_GRAY));
                lore.add(Component.text("Trái: bật/tắt · Phải: yêu thích · Giữa: đổi mức", NamedTextColor.YELLOW));
                meta.lore(lore);
                item.setItemMeta(meta);
            }
            inventory.setItem(contentSlots[i], item);
            actions.put(contentSlots[i], row);
        }

        // Thanh điều khiển dưới cùng của vùng nội dung.
        inventory.setItem(47, guiItem(Material.ARROW, "Trang trước", "Trang " + (view.page + 1) + "/" + pages, false));
        inventory.setItem(48, guiItem(Material.HOPPER, "Lọc: " + FILTERS[view.filter], "Nhấn để đổi: Tất cả / Bật / Tắt / Yêu thích", false));
        inventory.setItem(49, guiItem(Material.COMPASS, view.search.isEmpty() ? "Tìm kiếm" : "Tìm: " + view.search,
            "Dùng /panel search <từ khóa> · /panel clear", false));
        inventory.setItem(50, guiItem(Material.GOLD_INGOT, "KZDTN HOMEBASE",
            active + "/" + Feature.values().length + " module · Vàng sấm sét", true));
        inventory.setItem(51, guiItem(Material.ARROW, "Trang sau", "Trang " + (view.page + 1) + "/" + pages, false));
        inventory.setItem(52, guiItem(Material.NETHER_STAR, "Trang chủ",
            "Quay về tổng quan và mục yêu thích", false));
        inventory.setItem(53, guiItem(Material.BARRIER, "Đóng bảng", "Thoát giao diện", false));

        guiRows.put(player.getUniqueId(), actions);
        player.openInventory(inventory);
    }

    @EventHandler
    public void onPanelClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof PanelHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player) || !holder.viewer.equals(player.getUniqueId())) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getView().getTopInventory().getSize()) return;
        View view = views.computeIfAbsent(player.getUniqueId(), k -> new View());

        int[] navSlots = {0, 1, 9, 10, 18, 19, 27, 28, 36, 37, 45, 46};
        for (int i = 0; i < navSlots.length; i++) {
            if (slot == navSlots[i]) {
                int index = view.tabPage * navSlots.length + i;
                Cat[] cats = Cat.values();
                if (index < cats.length) {
                    view.cat = cats[index];
                    view.page = 0; view.filter = 0; view.search = ""; view.pick = "";
                }
                open(player);
                return;
            }
        }
        if (slot == 8) {
            int maxPage = (Cat.values().length - 1) / navSlots.length;
            view.tabPage = (view.tabPage + 1) % (maxPage + 1);
            open(player);
            return;
        }
        if (slot >= 2 && slot <= 7) return;
        if (slot >= 11 && slot <= 44) {
            Row row = guiRows.getOrDefault(player.getUniqueId(), Map.of()).get(slot);
            if (row == null) return;
            if (row.feature() != null) {
                Feature feature = row.feature();
                if (event.getClick().isRightClick()) {
                    Set<String> mine = favorites(player);
                    if (!mine.remove(feature.name())) mine.add(feature.name());
                    getConfig().set("favorites." + player.getUniqueId(), new ArrayList<>(mine));
                    saveConfig();
                } else if (event.getClick() == ClickType.MIDDLE && feature.values.length > 0) {
                    int n = 0;
                    while (n < feature.values.length && feature.values[n] != value(feature)) n++;
                    getConfig().set("features." + feature.name() + ".value", feature.values[(n + 1) % feature.values.length]);
                    saveConfig();
                } else toggle(feature);
            } else if (row.open() != null) row.open().run();
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() instanceof PanelHolder) open(player);
            return;
        }
        if (slot == 47) { view.page = Math.max(0, view.page - 1); open(player); return; }
        if (slot == 48) { view.filter = (view.filter + 1) % FILTERS.length; view.page = 0; open(player); return; }
        if (slot == 49) { player.sendMessage(text("Tìm kiếm: /panel search <từ khóa> · Xóa: /panel clear", ACCENT)); return; }
        if (slot == 51) { view.page++; open(player); return; }
        if (slot == 52) { view.cat = Cat.HOME; view.page = 0; view.filter = 0; view.search = ""; view.pick = ""; open(player); return; }
        if (slot == 53) player.closeInventory();
    }

    // ---------- Item rules ----------

    @EventHandler(ignoreCancelled = true)
    public void onStorageClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (storageInventory(top)) {
            if (storageBlocked(e.getCursor()) || storageBlocked(e.getCurrentItem())) {
                e.setCancelled(true);
                if (e.getWhoClicked() instanceof Player p)
                    p.sendMessage(text("Vật phẩm này không được phép cất giữ.", NamedTextColor.RED));
            }
            if (e.isShiftClick() && e.getClickedInventory() != null
                    && e.getClickedInventory().equals(e.getView().getBottomInventory())
                    && storageBlocked(e.getCurrentItem())) e.setCancelled(true);
        }
        if (e.getWhoClicked() instanceof Player p && on(Feature.BANNED_ITEMS)
                && (banned(e.getCurrentItem()) || banned(e.getCursor()))) {
            e.setCancelled(true);
            removeBanned(p);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onStorageDrag(InventoryDragEvent e) {
        if (!storageInventory(e.getView().getTopInventory())) return;
        if (storageBlocked(e.getOldCursor()) && e.getRawSlots().stream().anyMatch(s -> s < e.getView().getTopInventory().getSize()))
            e.setCancelled(true);
        if (on(Feature.BANNED_ITEMS) && banned(e.getOldCursor())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onStorageMove(InventoryMoveItemEvent e) {
        if (storageInventory(e.getDestination()) && storageBlocked(e.getItem())) e.setCancelled(true);
        if (on(Feature.BANNED_ITEMS) && banned(e.getItem())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBannedPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        ItemStack stack = e.getItem().getItemStack();
        if (banned(stack)) {
            e.setCancelled(true);
            e.getItem().remove();
            return;
        }
        if (on(Feature.ITEM_AMOUNT_LIMIT) && !bypass(stack)) {
            int remaining = value(Feature.ITEM_AMOUNT_LIMIT) - carriedAmount(p, stack.getType());
            if (remaining <= 0) { e.setCancelled(true); return; }
            if (stack.getAmount() > remaining) {
                int excess = stack.getAmount() - remaining;
                stack.setAmount(remaining);
                e.getItem().getItemStack().setAmount(remaining);
                e.getItem().getWorld().dropItemNaturally(e.getItem().getLocation(), new ItemStack(stack.getType(), excess));
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBannedDrop(PlayerDropItemEvent e) {
        if (banned(e.getItemDrop().getItemStack())) {
            e.setCancelled(true);
            e.getItemDrop().remove();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBannedCraft(CraftItemEvent e) {
        ItemStack result = e.getRecipe().getResult();
        Material type = result.getType();
        if (banned(result)) { e.setCancelled(true); return; }
        if (e.getWhoClicked() instanceof Player p && !bypass(result)) {
            if (on(Feature.CRAFT_ONCE) && listedItem("itemRules.craftOnce", type)) {
                if (getConfig().getBoolean("itemRules.craftedOnce." + type.name(), false)) {
                    e.setCancelled(true);
                    p.sendMessage(text("Công thức " + type + " đã được người khác chế tạo trước đó.", NamedTextColor.RED));
                    return;
                }
                if (e.isShiftClick()) { e.setCancelled(true); return; }
                getConfig().set("itemRules.craftedOnce." + type.name(), true);
                saveConfig();
                getServer().broadcast(text(p.getName() + " là người đầu tiên chế tạo " + type + "!", NamedTextColor.GOLD));
            }
        }
        if (!on(Feature.CRAFT_LIMIT) || bypass(result)) return;
        int limit = getConfig().getInt("itemRules.craftLimits." + type.name(), value(Feature.CRAFT_LIMIT));
        int crafted = getConfig().getInt("itemRules.crafted." + type.name(), 0);
        int amount = result.getAmount();
        if (e.isShiftClick() || crafted + amount > limit) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p)
                p.sendMessage(text("Đã đạt giới hạn chế tạo " + type + " (" + crafted + "/" + limit + ").", NamedTextColor.RED));
            return;
        }
        getConfig().set("itemRules.crafted." + type.name(), crafted + amount);
        saveConfig();
    }

    @EventHandler(ignoreCancelled = true)
    public void onBookEdit(PlayerEditBookEvent e) {
        if (!on(Feature.BOOK_LIMIT)) return;
        BookMeta book = e.getNewBookMeta();
        int maxPages = value(Feature.BOOK_LIMIT);
        int maxChars = getConfig().getInt("itemRules.maxBookPageCharacters", 1024);
        if (book.getPageCount() > maxPages || book.getPages().stream().anyMatch(page -> page.length() > maxChars)) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(text("Sách vượt giới hạn số trang hoặc ký tự.", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onAnvilPrepare(PrepareAnvilEvent e) {
        if (on(Feature.ANVIL_LIMIT)) e.getView().setMaximumRepairCost(Integer.MAX_VALUE);
        if (on(Feature.ENCHANT_LIMIT) && e.getResult() != null) {
            ItemStack result = e.getResult().clone();
            clampEnchantments(result);
            e.setResult(result);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnchantItem(EnchantItemEvent e) {
        if (!on(Feature.ENCHANT_LIMIT) || bypass(e.getItem())) return;
        for (var entry : e.getEnchantsToAdd().entrySet()) {
            if (entry.getValue() > enchantLimit(entry.getKey()) || enchantLimit(entry.getKey()) <= 0) {
                e.setCancelled(true);
                e.getEnchanter().sendMessage(text("Phù phép " + entry.getKey().getKey().getKey()
                    + " vượt giới hạn cấp cho phép.", NamedTextColor.RED));
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPotionBrew(BrewEvent e) {
        boolean extended = on(Feature.EXTENDED_POTIONS);
        boolean durationRules = on(Feature.POTION_RULES);
        if (!extended && !durationRules) return;
        String path = "itemRules.extendedPotions."
            + (e.getContents().getIngredient() == null ? "" : e.getContents().getIngredient().getType().name());
        var effects = extended ? getConfig().getConfigurationSection(path + ".effects") : null;
        for (int slot = 0; slot < 3; slot++) {
            ItemStack bottle = e.getContents().getItem(slot);
            if (bottle == null || (bottle.getType() != Material.POTION
                    && bottle.getType() != Material.SPLASH_POTION
                    && bottle.getType() != Material.LINGERING_POTION)) continue;
            ItemStack result = bottle.clone();
            PotionMeta meta = (PotionMeta) result.getItemMeta();
            if (durationRules) {
                for (PotionEffect current : new ArrayList<>(meta.getCustomEffects())) {
                    String name = current.getType().getKey().getKey().toUpperCase(Locale.ROOT);
                    int seconds = getConfig().getInt("itemRules.potionDurations." + name, 0);
                    if (seconds > 0) {
                        meta.removeCustomEffect(current.getType());
                        meta.addCustomEffect(new PotionEffect(current.getType(), seconds * 20,
                            current.getAmplifier(), current.isAmbient(), current.hasParticles(), current.hasIcon()), true);
                    }
                }
            }
            if (effects != null) {
                for (String effectName : effects.getKeys(false)) {
                    PotionEffectType type = PotionEffectType.getByName(effectName.toUpperCase(Locale.ROOT));
                    if (type == null) continue;
                    int seconds = getConfig().getInt(path + ".effects." + effectName, 0);
                    int configured = durationRules
                        ? getConfig().getInt("itemRules.potionDurations." + type.getKey().getKey().toUpperCase(Locale.ROOT), seconds)
                        : seconds;
                    if (configured > 0) meta.addCustomEffect(new PotionEffect(type, configured * 20, 0), true);
                }
            }
            result.setItemMeta(meta);
            e.getContents().setItem(slot, result);
        }
    }

    @EventHandler
    public void onBannedJoin(PlayerJoinEvent e) {
        if (on(Feature.BANNED_ITEMS)) removeBanned(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBannedInteract(PlayerInteractEvent e) {
        if (banned(e.getItem())) {
            e.setCancelled(true);
            removeBanned(e.getPlayer());
        }
    }

    // ---------- Chức năng mới ----------

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        Material m = e.getItem().getType();
        Player p = e.getPlayer();
        if ((on(Feature.NO_EGAP) && m == Material.ENCHANTED_GOLDEN_APPLE)
                || (on(Feature.NO_CHORUS) && m == Material.CHORUS_FRUIT)) e.setCancelled(true);
        else if (on(Feature.GAPPLE) && m == Material.GOLDEN_APPLE) {
            if (p.hasCooldown(m)) e.setCancelled(true);
            else p.setCooldown(m, value(Feature.GAPPLE) * 20);
        }
    }

    @EventHandler
    public void onSmith(PrepareSmithingEvent e) {
        ItemStack out = e.getResult();
        if (on(Feature.NO_NETHERITE) && out != null && out.getType().name().startsWith("NETHERITE_")) e.setResult(null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDurability(PlayerItemDamageEvent e) {
        if (on(Feature.NO_DURABILITY)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEnchant(PrepareItemEnchantEvent e) {
        if (on(Feature.NO_ENCHANT)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onThrow(PlayerLaunchProjectileEvent e) {
        if (on(Feature.NO_SPLASH) && e.getProjectile() instanceof ThrownPotion) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if ((on(Feature.NO_PLACE) && !e.getPlayer().isOp())
                || (on(Feature.LOCK_BUILDING))
                || (on(Feature.NO_SHULKER) && Tag.SHULKER_BOXES.isTagged(e.getBlockPlaced().getType()))) {
            e.setCancelled(true);
            return;
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if ((on(Feature.NO_BREAK) && !e.getPlayer().isOp()) || on(Feature.LOCK_BUILDING)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Material bucket = e.getBucket();
        if (on(Feature.LIQUID_PROTECTION) && (bucket == Material.WATER_BUCKET || bucket == Material.LAVA_BUCKET)) {
            Location placed = e.getBlockClicked().getRelative(e.getBlockFace()).getLocation();
            UUID owner = e.getPlayer().getUniqueId(); int seconds = value(Feature.LIQUID_PROTECTION);
            placedFluids.put(placed, owner);
            getServer().getScheduler().runTaskLater(this, () -> placedFluids.remove(placed, owner), Math.max(1, seconds) * 20L);
        }
        if (on(Feature.BUCKET_SYNC_FIX) && e.getPlayer().getGameMode() != GameMode.CREATIVE
                && (bucket == Material.WATER_BUCKET || bucket == Material.LAVA_BUCKET)) {
            Player player = e.getPlayer(); EquipmentSlot hand = e.getHand();
            getServer().getScheduler().runTaskLater(this, () -> {
                if (!player.isOnline()) return;
                ItemStack current = hand == EquipmentSlot.OFF_HAND ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
                if (current.getType() == bucket) {
                    if (hand == EquipmentSlot.OFF_HAND) player.getInventory().setItemInOffHand(new ItemStack(Material.BUCKET));
                    else player.getInventory().setItemInMainHand(new ItemStack(Material.BUCKET));
                    player.updateInventory();
                }
            }, 1L);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (!on(Feature.LIQUID_PROTECTION)) return;
        Location fluid = e.getBlockClicked().getLocation();
        UUID owner = placedFluids.get(fluid);
        if (owner != null && !owner.equals(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(text("Bạn không thể múc chất lỏng do người khác đặt.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeavesDrop(BlockDropItemEvent e) {
        if (!on(Feature.APPLE_DROP_RATE) || !Tag.LEAVES.isTagged(e.getBlockState().getType())) return;
        e.getItems().removeIf(item -> item.getItemStack().getType() == Material.APPLE);
        int chance = value(Feature.APPLE_DROP_RATE);
        if (chance > 0 && ThreadLocalRandom.current().nextInt(100) < Math.min(100, chance)) {
            e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), new ItemStack(Material.APPLE));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAutoSmelt(BlockDropItemEvent e) {
        if (!on(Feature.AUTO_SMELT) || e.getPlayer().getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH)) return;
        Material source = e.getBlockState().getType();
        Material cooked = switch (source) {
            case IRON_ORE, DEEPSLATE_IRON_ORE -> Material.IRON_INGOT;
            case GOLD_ORE, DEEPSLATE_GOLD_ORE, NETHER_GOLD_ORE -> Material.GOLD_INGOT;
            case COPPER_ORE, DEEPSLATE_COPPER_ORE -> Material.COPPER_INGOT;
            case ANCIENT_DEBRIS -> Material.NETHERITE_SCRAP;
            case RAW_IRON_BLOCK -> Material.IRON_BLOCK;
            case RAW_GOLD_BLOCK -> Material.GOLD_BLOCK;
            case RAW_COPPER_BLOCK -> Material.COPPER_BLOCK;
            default -> null;
        };
        if (cooked == null) return;
        for (Item drop : e.getItems()) {
            ItemStack stack = drop.getItemStack();
            if (stack.getType() == Material.RAW_IRON || stack.getType() == Material.RAW_GOLD
                    || stack.getType() == Material.RAW_COPPER || stack.getType() == Material.ANCIENT_DEBRIS
                    || stack.getType() == Material.RAW_IRON_BLOCK || stack.getType() == Material.RAW_GOLD_BLOCK
                    || stack.getType() == Material.RAW_COPPER_BLOCK) {
                drop.setItemStack(new ItemStack(cooked, stack.getAmount()));
            }
        }
    }

    private Map<String, Object> serializeMerchantRecipe(MerchantRecipe recipe) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("result", recipe.getResult());
        data.put("ingredients", recipe.getIngredients());
        data.put("uses", recipe.getUses());
        data.put("maxUses", recipe.getMaxUses());
        data.put("experienceReward", recipe.hasExperienceReward());
        data.put("villagerExperience", recipe.getVillagerExperience());
        data.put("priceMultiplier", recipe.getPriceMultiplier());
        data.put("demand", recipe.getDemand());
        data.put("specialPrice", recipe.getSpecialPrice());
        return data;
    }

    @SuppressWarnings("unchecked")
    private MerchantRecipe deserializeMerchantRecipe(Map<String, Object> data) {
        ItemStack result = (ItemStack) data.get("result");
        if (result == null) throw new IllegalArgumentException("Missing villager trade result");
        MerchantRecipe recipe = new MerchantRecipe(result, ((Number) data.getOrDefault("uses", 0)).intValue(),
            ((Number) data.getOrDefault("maxUses", 12)).intValue(),
            (Boolean) data.getOrDefault("experienceReward", true),
            ((Number) data.getOrDefault("villagerExperience", 0)).intValue(),
            ((Number) data.getOrDefault("priceMultiplier", 0.05f)).floatValue());
        Object rawIngredients = data.get("ingredients");
        if (rawIngredients instanceof List<?> list) {
            List<ItemStack> ingredients = list.stream().filter(ItemStack.class::isInstance)
                .map(ItemStack.class::cast).toList();
            recipe.setIngredients(ingredients);
        }
        recipe.setDemand(((Number) data.getOrDefault("demand", 0)).intValue());
        recipe.setSpecialPrice(((Number) data.getOrDefault("specialPrice", 0)).intValue());
        return recipe;
    }

    @EventHandler(ignoreCancelled = true)
    public void onVillagerPickup(PlayerInteractEntityEvent e) {
        if (!on(Feature.VILLAGER_PICKUP) || !(e.getRightClicked() instanceof Villager villager)) return;
        if (!e.getPlayer().getInventory().getItemInMainHand().getType().isAir()
                || !e.getPlayer().getInventory().getItemInOffHand().getType().isAir()) return;
        e.setCancelled(true);
        String token = UUID.randomUUID().toString();
        String path = "worldRules.storedVillagers." + token;
        getConfig().set(path + ".type", villager.getVillagerType().name());
        getConfig().set(path + ".profession", villager.getProfession().name());
        getConfig().set(path + ".level", villager.getVillagerLevel());
        getConfig().set(path + ".experience", villager.getVillagerExperience());
        getConfig().set(path + ".adult", villager.isAdult());
        getConfig().set(path + ".discounted", villager.getPersistentDataContainer().has(villagerDiscountKey, PersistentDataType.BYTE));
        if (villager.customName() != null) getConfig().set(path + ".name", PlainTextComponentSerializer.plainText().serialize(villager.customName()));
        getConfig().set(path + ".recipes", villager.getRecipes().stream().map(this::serializeMerchantRecipe).toList());
        saveConfig();
        ItemStack item = new ItemStack(Material.VILLAGER_SPAWN_EGG);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Dân làng đã thu", NamedTextColor.GREEN));
        meta.getPersistentDataContainer().set(villagerItemKey, PersistentDataType.STRING, token);
        item.setItemMeta(meta);
        Map<Integer, ItemStack> leftover = e.getPlayer().getInventory().addItem(item);
        leftover.values().forEach(stack -> e.getPlayer().getWorld().dropItemNaturally(e.getPlayer().getLocation(), stack));
        villager.remove();
    }

    @EventHandler(ignoreCancelled = true)
    public void onVillagerTrade(PlayerInteractEntityEvent e) {
        if (!on(Feature.CHEAP_TRADES) || !(e.getRightClicked() instanceof Villager villager)
                || villager.getPersistentDataContainer().has(villagerDiscountKey, PersistentDataType.BYTE)) return;
        getServer().getScheduler().runTask(this, () -> {
            List<MerchantRecipe> discounted = new ArrayList<>();
            int percent = Math.max(0, Math.min(100, value(Feature.CHEAP_TRADES)));
            for (MerchantRecipe old : villager.getRecipes()) {
                MerchantRecipe recipe = new MerchantRecipe(old.getResult(), old.getUses(), old.getMaxUses(),
                    old.hasExperienceReward(), old.getVillagerExperience(), old.getPriceMultiplier());
                recipe.setIngredients(old.getIngredients().stream().map(ItemStack::clone).toList());
                recipe.setDemand(old.getDemand());
                recipe.setSpecialPrice(old.getSpecialPrice());
                List<ItemStack> ingredients = new ArrayList<>(recipe.getIngredients());
                if (!ingredients.isEmpty()) {
                    ItemStack first = ingredients.get(0).clone();
                    first.setAmount(Math.max(1, (int) Math.ceil(first.getAmount() * percent / 100.0)));
                    ingredients.set(0, first);
                    recipe.setIngredients(ingredients);
                }
                discounted.add(recipe);
            }
            villager.setRecipes(discounted);
            villager.getPersistentDataContainer().set(villagerDiscountKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (on(Feature.NO_FIRE)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFireSpread(BlockSpreadEvent e) {
        if (on(Feature.NO_FIRE) && e.getSource().getType() == Material.FIRE) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTalk(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (p.isOp()) return;
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (on(Feature.CHAT_LOCK)) { e.setCancelled(true); p.sendMessage(text("Chat đang bị khóa.", NamedTextColor.RED)); return; }
        if (on(Feature.CHAT_SLOW) && now - lastChat.getOrDefault(id, 0L) < value(Feature.CHAT_SLOW) * 1000L) {
            e.setCancelled(true); p.sendMessage(text("Bạn chat quá nhanh.", NamedTextColor.RED)); return;
        }
        String raw = PlainTextComponentSerializer.plainText().serialize(e.message());
        if (on(Feature.CHAT_ANTISPAM)) {
            Deque<Long> times = chatWindow.computeIfAbsent(id, k -> new ArrayDeque<>());
            synchronized (times) {
                while (!times.isEmpty() && now - times.peekFirst() > 10_000L) times.removeFirst();
                if (times.size() >= value(Feature.CHAT_ANTISPAM)) {
                    e.setCancelled(true); p.sendMessage(text("Bạn gửi quá nhiều tin nhắn. Hãy chờ một chút.", NamedTextColor.RED)); return;
                }
                times.addLast(now);
            }
            String normalized = raw.toLowerCase(Locale.ROOT).trim();
            String previous = lastChatText.put(id, normalized);
            if (previous != null && previous.equals(normalized)) {
                e.setCancelled(true); p.sendMessage(text("Không được gửi tin nhắn lặp lại.", NamedTextColor.RED)); return;
            }
        }
        if (on(Feature.PROFANITY_FILTER)) {
            String filtered = raw;
            for (String word : getConfig().getStringList("staff.bannedWords")) {
                if (word == null || word.isBlank()) continue;
                String pattern = "(?iu)(?<![\\p{L}\\p{N}_])" + java.util.regex.Pattern.quote(word) + "(?![\\p{L}\\p{N}_])";
                if (getConfig().getString("staff.profanityMode", "mask").equalsIgnoreCase("block")) {
                    if (java.util.regex.Pattern.compile(pattern).matcher(filtered).find()) {
                        e.setCancelled(true); p.sendMessage(text("Tin nhắn chứa từ ngữ bị cấm.", NamedTextColor.RED)); return;
                    }
                } else filtered = java.util.regex.Pattern.compile(pattern).matcher(filtered)
                    .replaceAll(java.util.regex.Matcher.quoteReplacement("*".repeat(Math.max(1, word.length()))));
            }
            if (!filtered.equals(raw)) e.message(Component.text(filtered));
        }
        lastChat.put(id, now);
    }

    @EventHandler
    public void onAsyncPreLogin(AsyncPlayerPreLoginEvent e) {
        if (!on(Feature.VPN_BLOCK)) return;
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://ip-api.com/json/" + e.getAddress().getHostAddress() + "?fields=status,proxy,query");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(1800); connection.setReadTimeout(1800);
            String body = new String(connection.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean success = body.contains("\"status\":\"success\"");
            boolean proxy = body.matches("(?s).*\\\"proxy\\\"\\s*:\\s*true.*");
            if (success && proxy) e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                Component.text("Server không cho phép kết nối qua VPN/proxy.", NamedTextColor.RED));
        } catch (Exception ex) {
            getLogger().warning("Không thể kiểm tra VPN cho " + e.getAddress().getHostAddress() + ": " + ex.getMessage());
        } finally { if (connection != null) connection.disconnect(); }
    }

    @EventHandler
    public void onLogin(PlayerLoginEvent e) {
        if (on(Feature.MAINTENANCE) && !e.getPlayer().isOp()) {
            e.disallow(PlayerLoginEvent.Result.KICK_OTHER, text("Server đang bảo trì.", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onStaffJoin(PlayerJoinEvent e) {
        if (on(Feature.SILENT_JOIN)) e.joinMessage(null);
        if (on(Feature.ADMIN_GUARD) && !e.getPlayer().isOp() && e.getPlayer().getGameMode() != GameMode.SURVIVAL)
            e.getPlayer().setGameMode(GameMode.SURVIVAL);
        for (UUID id : vanished) {
            Player hidden = getServer().getPlayer(id);
            if (hidden != null) e.getPlayer().hidePlayer(this, hidden);
        }
    }

    @EventHandler
    public void onStaffQuit(PlayerQuitEvent e) {
        if (on(Feature.SILENT_JOIN)) e.quitMessage(null);
        vanished.remove(e.getPlayer().getUniqueId());
        highPingSamples.remove(e.getPlayer().getUniqueId());
        chatWindow.remove(e.getPlayer().getUniqueId());
        lastChatText.remove(e.getPlayer().getUniqueId());
    }

    private void tickPingProtection() {
        if (!on(Feature.ANTI_PING)) { highPingSamples.clear(); return; }
        int threshold = value(Feature.ANTI_PING);
        for (Player player : getServer().getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            int samples = player.getPing() > threshold ? highPingSamples.merge(id, 1, Integer::sum) : 0;
            if (samples >= 3) { highPingSamples.remove(id); player.kick(Component.text("Ping vượt ngưỡng cho phép liên tục (" + threshold + " ms).", NamedTextColor.RED)); }
            else if (samples == 0) highPingSamples.remove(id);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCreativeGuard(PlayerGameModeChangeEvent e) {
        if (on(Feature.ADMIN_GUARD) && !e.getPlayer().isOp() && e.getNewGameMode() != GameMode.SURVIVAL) {
            e.setCancelled(true); e.getPlayer().sendMessage(text("Chỉ OP mới được đổi chế độ chơi; người chơi thường phải ở Survival.", NamedTextColor.RED));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAdminCommandGuard(PlayerCommandPreprocessEvent e) {
        Player player = e.getPlayer();
        if (!on(Feature.ADMIN_GUARD) || player.isOp()) return;
        String command = e.getMessage().toLowerCase(Locale.ROOT).split("\\s+", 2)[0];
        if (command.startsWith("/minecraft:") || command.startsWith("/bukkit:") || command.startsWith("/paper:")) command = "/" + command.substring(command.indexOf(':') + 1);
        Set<String> blocked = Set.of("op","deop","ban","ban-ip","pardon","pardon-ip","kick","whitelist","stop","restart","reload","rl","save-all","gamemode","gm","give","item","tp","teleport","summon","setblock","fill","clone","effect","enchant","xp","experience","time","weather","difficulty","gamerule","execute","data","attribute","clear","kill","locate","spreadplayers","worldborder","scoreboard","teammsg");
        if (blocked.contains(command.substring(1))) { e.setCancelled(true); player.sendMessage(text("Lệnh này chỉ dành cho OP.", NamedTextColor.RED)); }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (frozen.contains(e.getPlayer().getUniqueId()) && e.hasChangedPosition()) e.setCancelled(true);
        if (e.hasChangedPosition()) markActive(e.getPlayer());
    }

    private void markActive(Player p) { lastActivity.put(p.getUniqueId(), System.currentTimeMillis()); }

    private void tickPlayerUtilities() {
        long now = System.currentTimeMillis();
        for (Player p : getServer().getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            long idle = now - lastActivity.getOrDefault(id, now);
            boolean afk = (on(Feature.AFK_PROTECTION) || on(Feature.AFK_KICK))
                && idle >= value(Feature.AFK_PROTECTION) * 60_000L;
            if (afk && on(Feature.AFK_KICK)) {
                p.kick(Component.text("Bạn đã bị kick vì AFK quá lâu.", NamedTextColor.RED));
                continue;
            }
            if (coordsEnabled.contains(id) && on(Feature.COORDS)) {
                Location l = p.getLocation();
                String[] directions = {"Nam", "Tây", "Bắc", "Đông"};
                String facing = directions[Math.floorMod(Math.round(l.getYaw() / 90f), 4)];
                p.sendActionBar(Component.text(String.format(Locale.US, "X: %d  Y: %d  Z: %d  |  %s",
                    l.getBlockX(), l.getBlockY(), l.getBlockZ(), facing), NamedTextColor.AQUA));
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAfkDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && on(Feature.AFK_PROTECTION)
                && System.currentTimeMillis() - lastActivity.getOrDefault(p.getUniqueId(), System.currentTimeMillis())
                    >= value(Feature.AFK_PROTECTION) * 60_000L) e.setCancelled(true);
    }

    @EventHandler
    public void onActivityChat(AsyncChatEvent e) {
        markActive(e.getPlayer());
        if (!on(Feature.MENTIONS)) return;
        String raw = PlainTextComponentSerializer.plainText().serialize(e.message());
        for (var entry : onlinePlayerNames.entrySet()) {
            UUID targetId = entry.getKey();
            String targetName = entry.getValue();
            if (targetId.equals(e.getPlayer().getUniqueId()) || !mentionEnabled.contains(targetId)) continue;
            String pattern = "(?i)(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(targetName) + "(?![A-Za-z0-9_])";
            if (java.util.regex.Pattern.compile(pattern).matcher(raw).find()) {
                getServer().getScheduler().runTask(this, () -> {
                    Player target = getServer().getPlayer(targetId);
                    if (target != null) target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.5f);
                });
            }
        }
        e.renderer((source, displayName, message, viewer) -> {
            Component rendered = message;
            for (String targetName : onlinePlayerNames.values()) {
                String pattern = "(?i)(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(targetName) + "(?![A-Za-z0-9_])";
                rendered = rendered.replaceText(net.kyori.adventure.text.TextReplacementConfig.builder()
                    .match(pattern).replacement(Component.text(targetName, NamedTextColor.AQUA)
                        .decorate(TextDecoration.BOLD)).build());
            }
            return displayName.append(Component.text(": ", NamedTextColor.GRAY)).append(rendered);
        });
    }

    @EventHandler
    public void onPlayerCommandActivity(PlayerCommandPreprocessEvent e) { markActive(e.getPlayer()); }

    @EventHandler
    public void onPlayerInteractActivity(PlayerInteractEvent e) { markActive(e.getPlayer()); }

    @EventHandler
    public void onBackTeleport(PlayerTeleportEvent e) {
        if (on(Feature.BACK) && e.getCause() != PlayerTeleportEvent.TeleportCause.UNKNOWN
                && e.getFrom().getWorld() != null) backLocations.put(e.getPlayer().getUniqueId(), e.getFrom().clone());
    }

    @EventHandler
    public void onDoubleEnderOpen(PlayerInteractEvent e) {
        if (!on(Feature.DOUBLE_ENDER) || e.getAction() != Action.RIGHT_CLICK_BLOCK
                || e.getClickedBlock() == null || e.getClickedBlock().getType() != Material.ENDER_CHEST) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Inventory inv = doubleEnderInventories.computeIfAbsent(p.getUniqueId(), id -> {
            Inventory created = Bukkit.createInventory(null, 54, Component.text("Rương Ender đôi"));
            String path = "playerData.doubleEnder." + id;
            if (getConfig().contains(path)) {
                List<?> saved = getConfig().getList(path, List.of());
                for (int i = 0; i < Math.min(54, saved.size()); i++)
                    if (saved.get(i) instanceof ItemStack item) created.setItem(i, item.clone());
            } else {
                // First enable: preserve the player's existing vanilla 27-slot Ender Chest.
                ItemStack[] oldContents = p.getEnderChest().getContents();
                for (int i = 0; i < Math.min(27, oldContents.length); i++)
                    if (oldContents[i] != null) created.setItem(i, oldContents[i].clone());
                p.getEnderChest().clear();
            }
            return created;
        });
        p.openInventory(inv);
    }

    @EventHandler
    public void onDoubleEnderClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Inventory inv = doubleEnderInventories.get(p.getUniqueId());
        if (inv == null || inv != e.getInventory()) return;
        getConfig().set("playerData.doubleEnder." + p.getUniqueId(), Arrays.asList(inv.getContents()));
        saveConfig();
    }

    // ---------- Chức năng ----------


    private final Set<NamespacedKey> customRecipeKeys = new HashSet<>();

    private ItemStack customItem(String id) {
        Material material;
        String display;
        switch (id.toLowerCase(Locale.ROOT)) {
            case "crab_claw" -> { material = Material.NAUTILUS_SHELL; display = "§bCàng Cua"; }
            case "storm" -> { material = Material.TRIDENT; display = "§9Bão"; }
            case "deceit_bow" -> { material = Material.BOW; display = "§5Cung Dối Trá"; }
            case "netherite_armor" -> { material = Material.NETHERITE_CHESTPLATE; display = "§8Giáp Netherite"; }
            default -> { return null; }
        }
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(display);
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "custom_item"), PersistentDataType.STRING, id.toLowerCase(Locale.ROOT));
        item.setItemMeta(meta);
        return item;
    }

    private void registerCustomRecipes() {
        for (NamespacedKey key : customRecipeKeys) Bukkit.removeRecipe(key);
        customRecipeKeys.clear();
        if (on(Feature.EASY_RECIPES)) {
            NamespacedKey appleKey = new NamespacedKey(this, "easy_golden_apple");
            ShapedRecipe apple = new ShapedRecipe(appleKey, new ItemStack(Material.GOLDEN_APPLE));
            apple.shape("GGG", "GAG", " G ");
            apple.setIngredient('G', Material.GOLD_INGOT);
            apple.setIngredient('A', Material.APPLE);
            if (Bukkit.addRecipe(apple)) customRecipeKeys.add(appleKey);
            NamespacedKey webKey = new NamespacedKey(this, "easy_cobweb");
            ShapedRecipe web = new ShapedRecipe(webKey, new ItemStack(Material.COBWEB));
            web.shape("SSS", "SSS", "SSS");
            web.setIngredient('S', Material.STRING);
            if (Bukkit.addRecipe(web)) customRecipeKeys.add(webKey);
        }
        if (!on(Feature.CUSTOM_RECIPES)) return;
        var section = getConfig().getConfigurationSection("itemRules.recipes");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            var recipe = section.getConfigurationSection(id);
            if (recipe == null) continue;
            ItemStack result = customItem(recipe.getString("customItem", ""));
            if (result == null) {
                Material material = Material.matchMaterial(recipe.getString("result", ""));
                if (material == null) continue;
                result = new ItemStack(material, Math.max(1, recipe.getInt("amount", 1)));
            }
            List<String> shape = recipe.getStringList("shape");
            var ingredients = recipe.getConfigurationSection("ingredients");
            if (shape.isEmpty() || shape.size() > 3 || ingredients == null) continue;
            NamespacedKey key = new NamespacedKey(this, "custom_" + id.toLowerCase(Locale.ROOT));
            ShapedRecipe shaped = new ShapedRecipe(key, result);
            try {
                shaped.shape(shape.toArray(String[]::new));
                boolean valid = true;
                for (String symbol : ingredients.getKeys(false)) {
                    Material material = Material.matchMaterial(ingredients.getString(symbol, ""));
                    if (symbol.length() != 1 || material == null) { valid = false; break; }
                    shaped.setIngredient(symbol.charAt(0), material);
                }
                if (valid && Bukkit.addRecipe(shaped)) customRecipeKeys.add(key);
            } catch (IllegalArgumentException ignored) {
                getLogger().warning("Bỏ qua công thức tùy chỉnh không hợp lệ: " + id);
            }
        }
    }

    private void applyNow(Feature f) {
        if (f == Feature.NO_ELYTRA && on(f)) {
            for (Player player : getServer().getOnlinePlayers()) {
                ItemStack chest = player.getInventory().getChestplate();
                if (chest != null && chest.getType() == Material.ELYTRA) player.getInventory().setChestplate(null);
                player.getInventory().remove(Material.ELYTRA);
                player.setGliding(false);
            }
        }
        if (f == Feature.BANNED_ITEMS && on(f)) getServer().getOnlinePlayers().forEach(this::removeBanned);
        if (f == Feature.CUSTOM_RECIPES || f == Feature.EASY_RECIPES) registerCustomRecipes();
        if (f == Feature.BANNED_ITEMS) getServer().getOnlinePlayers().forEach(this::removeBanned);
        if (f == Feature.ITEM_AMOUNT_LIMIT && on(f)) getServer().getOnlinePlayers().forEach(this::enforceAmountLimit);
        if (f.cat == Cat.PLUGINS) getServer().getOnlinePlayers().forEach(smp::setup);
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
        lastActivity.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
        onlinePlayerNames.put(e.getPlayer().getUniqueId(), e.getPlayer().getName());
        mentionEnabled.add(e.getPlayer().getUniqueId());
        nightVision(e.getPlayer());
        removeBanned(e.getPlayer());
        enforceAmountLimit(e.getPlayer());
        if (on(Feature.NO_ELYTRA)) {
            ItemStack chest = e.getPlayer().getInventory().getChestplate();
            if (chest != null && chest.getType() == Material.ELYTRA) e.getPlayer().getInventory().setChestplate(null);
            e.getPlayer().getInventory().remove(Material.ELYTRA);
        }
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
    public void onWeaponSwap(PlayerItemHeldEvent e) {
        if (on(Feature.ATTRIBUTE_SWAP) || on(Feature.NO_BREACH_SWAP_HIT))
            weaponSwapTick.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
    }

    @EventHandler(ignoreCancelled = true)
    public void onShootBow(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player && e.getProjectile() instanceof Projectile projectile)
            projectileWeapons.put(projectile.getUniqueId(), e.getBow().getType());
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && on(Feature.ITEM_AMOUNT_LIMIT)) {
            getServer().getScheduler().runTask(this, () -> enforceAmountLimit(p));
        }
        if (on(Feature.NO_ELYTRA)) {
        ItemStack cursor = e.getCursor();
        if (cursor != null && cursor.getType() == Material.ELYTRA
                && e.getSlotType() == InventoryType.SlotType.ARMOR) e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent e) {
        if (!on(Feature.NO_ELYTRA) || e.getOldCursor() == null || e.getOldCursor().getType() != Material.ELYTRA) return;
        if (e.getRawSlots().stream().anyMatch(slot -> slot >= 5 && slot <= 8)) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (on(Feature.ARMOR_STAND_ARMS) && e.getAction().isRightClick()
                && e.getClickedBlock() != null && e.getItem() != null
                && e.getItem().getType() == Material.ARMOR_STAND) {
            Location target = e.getClickedBlock().getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5);
            getServer().getScheduler().runTaskLater(this, () -> target.getWorld().getNearbyEntities(target, 1, 1, 1)
                .stream().filter(ArmorStand.class::isInstance).map(ArmorStand.class::cast)
                .min(Comparator.comparingDouble(stand -> stand.getLocation().distanceSquared(target)))
                .ifPresent(stand -> stand.setArms(true)), 1L);
        }
        if (on(Feature.VILLAGER_PICKUP) && e.getAction().isRightClick() && e.getClickedBlock() != null) {
            ItemStack held = e.getItem();
            if (held != null && held.getType() == Material.VILLAGER_SPAWN_EGG && held.hasItemMeta()
                    && held.getItemMeta().getPersistentDataContainer().has(villagerItemKey, PersistentDataType.STRING)) {
                String token = held.getItemMeta().getPersistentDataContainer().get(villagerItemKey, PersistentDataType.STRING);
                String path = "worldRules.storedVillagers." + token;
                var data = getConfig().getConfigurationSection(path);
                if (data != null) {
                    Location spawn = e.getClickedBlock().getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5);
                    Villager villager = (Villager) spawn.getWorld().spawnEntity(spawn, EntityType.VILLAGER);
                    try {
                        villager.setVillagerType(Villager.Type.valueOf(data.getString("type", "PLAINS")));
                        villager.setProfession(Villager.Profession.valueOf(data.getString("profession", "NONE")));
                        villager.setVillagerLevel(Math.max(1, Math.min(5, data.getInt("level", 1))));
                        villager.setVillagerExperience(data.getInt("experience", 0));
                        if (!data.getBoolean("adult", true)) villager.setBaby();
                        if (data.contains("name")) villager.customName(Component.text(data.getString("name")));
                        List<MerchantRecipe> recipes = new ArrayList<>();
                        for (Map<?, ?> raw : data.getMapList("recipes")) {
                            Map<String, Object> recipeData = new HashMap<>();
                            raw.forEach((key, value) -> recipeData.put(String.valueOf(key), value));
                            recipes.add(deserializeMerchantRecipe(recipeData));
                        }
                        villager.setRecipes(recipes);
                        if (data.getBoolean("discounted", false)) villager.getPersistentDataContainer().set(villagerDiscountKey, PersistentDataType.BYTE, (byte) 1);
                    } catch (IllegalArgumentException ex) {
                        getLogger().warning("Dữ liệu dân làng lưu không hợp lệ: " + token);
                    }
                    getConfig().set(path, null);
                    saveConfig();
                    if (held.getAmount() <= 1) {
                        if (e.getHand() == EquipmentSlot.HAND) e.getPlayer().getInventory().setItemInMainHand(null);
                        else e.getPlayer().getInventory().setItemInOffHand(null);
                    } else held.setAmount(held.getAmount() - 1);
                    e.setCancelled(true);
                }
            }
        }
        var block = e.getClickedBlock();
        if (on(Feature.NO_CRYSTAL) && e.getAction().isRightClick()
                && e.getItem() != null && e.getItem().getType() == Material.END_CRYSTAL) {
            e.setCancelled(true);
            return;
        }
        if (block == null) return;
        if (e.getAction() == Action.PHYSICAL) {
            if (on(Feature.NO_TRAMPLE) && block.getType() == Material.FARMLAND) e.setCancelled(true);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        World.Environment env = block.getWorld().getEnvironment();
        if ((on(Feature.NO_BED) && Tag.BEDS.isTagged(block.getType()) && env != World.Environment.NORMAL)
            || (on(Feature.NO_CRYSTAL) && block.getType() == Material.RESPAWN_ANCHOR)
            || (on(Feature.NO_CRYSTAL) && e.getItem() != null && e.getItem().getType() == Material.END_CRYSTAL)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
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
        if (source instanceof Player attacker && on(Feature.NO_BREACH_SWAP_HIT)
                && attacker.getInventory().getItemInMainHand().getType() == Material.MACE
                && attacker.getInventory().getItemInMainHand().getEnchantments().keySet().stream()
                    .anyMatch(enchantment -> "breach".equals(enchantment.getKey().getKey()))
                && weaponSwapTick.getOrDefault(attacker.getUniqueId(), -1) == Bukkit.getCurrentTick()) {
            e.setCancelled(true);
            return;
        }
        Feature cap = damageCapFeature(e, source);
        if (cap != null && on(cap)) e.setDamage(Math.min(e.getDamage(), value(cap)));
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

    }

    private Feature damageCapFeature(EntityDamageByEntityEvent event, Entity source) {
        if (event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION)
            return Feature.DAMAGE_CAP_EXPLOSION;
        if (event.getDamager() instanceof Projectile projectile) {
            Material weapon = projectileWeapons.get(projectile.getUniqueId());
            if (weapon == Material.BOW) return Feature.DAMAGE_CAP_BOW;
            if (weapon == Material.CROSSBOW) return Feature.DAMAGE_CAP_CROSSBOW;
            if (weapon == Material.TRIDENT || (weapon != null && weapon.name().endsWith("_SPEAR")))
                return Feature.DAMAGE_CAP_SPEAR;
        }
        if (source instanceof Player player) {
            Material weapon = player.getInventory().getItemInMainHand().getType();
            if (weapon == Material.MACE) return Feature.DAMAGE_CAP_MACE;
            if (weapon == Material.BOW) return Feature.DAMAGE_CAP_BOW;
            if (weapon == Material.CROSSBOW) return Feature.DAMAGE_CAP_CROSSBOW;
            if (weapon == Material.TRIDENT || weapon.name().endsWith("_SPEAR")) return Feature.DAMAGE_CAP_SPEAR;
            if (weapon.name().endsWith("_SWORD")) return Feature.DAMAGE_CAP_SWORD;
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        lastActivity.remove(p.getUniqueId());
        onlinePlayerNames.remove(p.getUniqueId());
        coordsEnabled.remove(p.getUniqueId());
        mentionEnabled.remove(p.getUniqueId());
        Inventory ender = doubleEnderInventories.remove(p.getUniqueId());
        if (ender != null) {
            getConfig().set("playerData.doubleEnder." + p.getUniqueId(), Arrays.asList(ender.getContents()));
            saveConfig();
        }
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
        if (on(Feature.NO_CRYSTAL) && e.getEntity() instanceof EnderCrystal) {
            e.setCancelled(true);
            return;
        }
        if ((on(Feature.NO_CREEPER) && e.getEntity() instanceof Creeper)
            || (on(Feature.NO_TNT) && e.getEntity() instanceof TNTPrimed)) {
            e.blockList().clear();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAnchorExplode(BlockExplodeEvent e) {
        if (on(Feature.NO_CRYSTAL) && e.getBlock().getType() == Material.RESPAWN_ANCHOR) e.setCancelled(true);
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
        Location death = p.getLocation().clone();
        if (on(Feature.BACK)) backLocations.put(p.getUniqueId(), death);
        if (on(Feature.DEATH_CHEST) && !on(Feature.KEEP_INV) && !e.getDrops().isEmpty()) {
            Location chestLoc = death.getBlock().getType().isAir() ? death.getBlock().getLocation()
                : death.getBlock().getRelative(org.bukkit.block.BlockFace.UP).getLocation();
            if (chestLoc.getBlock().getType().isAir()) {
                chestLoc.getBlock().setType(Material.CHEST);
                if (chestLoc.getBlock().getState() instanceof org.bukkit.block.Chest chest) {
                    Map<Integer, ItemStack> overflow = chest.getBlockInventory().addItem(
                        e.getDrops().stream().map(ItemStack::clone).toArray(ItemStack[]::new));
                    e.getDrops().clear();
                    overflow.values().forEach(item -> p.getWorld().dropItemNaturally(chestLoc, item));
                    chest.update(true, false);
                }
            }
        }
        tagged.remove(p.getUniqueId());
        if (on(Feature.KEEP_INV)) {
            e.setKeepInventory(true);
            // Level SMP owns XP levels: inventory can be kept, but death must still reset levels.
            e.setKeepLevel(!on(Feature.LEVEL));
            e.getDrops().clear();
            if (!on(Feature.LEVEL)) e.setDroppedExp(0);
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
