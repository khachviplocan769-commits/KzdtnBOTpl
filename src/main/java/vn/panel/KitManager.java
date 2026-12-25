package vn.panel;

import com.google.gson.*;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

final class KitManager {
    private static final int MAX_FILE_BYTES = 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final JavaPlugin plugin;
    private final File folder;

    KitManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "Kz_kits");
        if (!folder.exists() && !folder.mkdirs())
            plugin.getLogger().severe("Không thể tạo thư mục kit: " + folder.getAbsolutePath());
        File sample = new File(folder, "NetherKnight.js");
        if (!sample.exists()) {
            try { plugin.saveResource("Kz_kits/NetherKnight.js", false); }
            catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Không tìm thấy kit mẫu Kz_kits/NetherKnight.js trong resources.");
            }
        }
        migrateLegacyKits();
    }

    private void migrateLegacyKits() {
        File[] legacyDirs = {
            new File(plugin.getDataFolder(), "kits"),
            new File(plugin.getDataFolder(), "VexBot_kits")
        };
        for (File legacy : legacyDirs) {
            File[] files = legacy.listFiles((dir, name) -> {
                String lower = name.toLowerCase(Locale.ROOT);
                return lower.endsWith(".yml") || lower.endsWith(".yaml") || lower.endsWith(".js");
            });
            if (files == null) continue;
            for (File old : files) {
                String filename = old.getName();
                int dot = filename.lastIndexOf('.');
                if (dot <= 0) continue;
                String name = filename.substring(0, dot);
                try {
                    File target = jsFile(name);
                    if (target.exists()) {
                        // Existing Kz_kits file always wins; remove the obsolete duplicate.
                        old.delete();
                        continue;
                    }
                    if (filename.toLowerCase(Locale.ROOT).endsWith(".js")) {
                        if (old.length() > MAX_FILE_BYTES) throw new IOException("File vượt quá 1 MB");
                        JsonObject parsed = readKit(old);
                        writeKit(target, parsed);
                    } else {
                        org.bukkit.configuration.file.YamlConfiguration yaml =
                            org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(old);
                        JsonObject data = new JsonObject();
                        data.addProperty("id", yaml.getString("id", UUID.randomUUID().toString()));
                        data.add("storage", itemsToJson(yaml.getList("storage") != null
                            ? yaml.getList("storage") : yaml.getList("inventory"), 36));
                        data.add("armor", armorToJson(yaml.getList("armor")));
                        data.add("offhand", itemToJson(yaml.getItemStack("offhand")));
                        data.add("icon", itemToJson(yaml.getItemStack("icon")));
                        writeKit(target, data);
                    }
                    old.delete();
                } catch (Exception ex) {
                    plugin.getLogger().warning("Không thể chuyển kit cũ '" + old.getName() + "': " + ex.getMessage());
                }
            }
            File[] remaining = legacy.listFiles();
            if (remaining != null && remaining.length == 0) legacy.delete();
        }
    }

    /** Đọc lại toàn bộ file kit; trả về các kit hỏng kèm lý do. */
    Map<String, String> reload() {
        if (!folder.exists() && !folder.mkdirs())
            plugin.getLogger().severe("Không thể tạo thư mục kit: " + folder.getAbsolutePath());
        migrateLegacyKits();
        Map<String, String> broken = new LinkedHashMap<>();
        for (String name : names()) {
            try {
                JsonObject data = readKit(jsFile(name));
                readStorage(firstArray(data, "storage", "inventory", "items"));
                readArmor(firstElement(data, "armor", "equipment"));
                readItem(firstElement(data, "offhand", "offHand", "shield"));
                readItem(data.get("icon"));
            } catch (Exception ex) {
                broken.put(name, String.valueOf(ex.getMessage()));
            }
        }
        return broken;
    }

    boolean createFromPlayer(String name, org.bukkit.entity.Player player) throws IOException {
        File file = jsFile(name);
        if (file.exists()) return false;
        saveInventory(file, player, UUID.randomUUID().toString(), player.getInventory().getItemInMainHand());
        return true;
    }

    boolean updateFromPlayer(String name, org.bukkit.entity.Player player) throws IOException {
        File file = jsFile(name);
        if (!file.exists()) return false;
        String oldId = id(name);
        ItemStack oldIcon = icon(name);
        saveInventory(file, player, oldId == null ? UUID.randomUUID().toString() : oldId, oldIcon);
        return true;
    }

    private void saveInventory(File file, org.bukkit.entity.Player player, String id, ItemStack icon) throws IOException {
        PlayerInventory inv = player.getInventory();
        JsonObject data = new JsonObject();
        data.addProperty("id", id);
        JsonArray storage = new JsonArray();
        ItemStack[] contents = inv.getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (contents[slot] == null || contents[slot].getType().isAir()) continue;
            JsonObject item = itemToJson(contents[slot]).getAsJsonObject();
            item.addProperty("slot", slot);
            storage.add(item);
        }
        data.add("storage", storage);
        JsonObject armor = new JsonObject();
        armor.add("boots", itemToJson(inv.getBoots()));
        armor.add("leggings", itemToJson(inv.getLeggings()));
        armor.add("chestplate", itemToJson(inv.getChestplate()));
        armor.add("helmet", itemToJson(inv.getHelmet()));
        data.add("armor", armor);
        data.add("offhand", itemToJson(inv.getItemInOffHand()));
        data.add("icon", itemToJson(icon));
        Files.writeString(file.toPath(), "// KzdtnBOTpl kit data. JSON-compatible JavaScript object; script is never executed.\n"
            + "module.exports = " + GSON.toJson(data) + ";\n", StandardCharsets.UTF_8);
    }

    boolean give(String name, PlayerInventory inventory) {
        try {
            File source = jsFile(name);
            if (!source.isFile()) return false;
            JsonObject data = readKit(source);
            JsonArray storage = firstArray(data, "storage", "inventory", "items");
            inventory.setStorageContents(readStorage(storage));
            inventory.setArmorContents(readArmor(firstElement(data, "armor", "equipment")));
            inventory.setItemInOffHand(readItem(firstElement(data, "offhand", "offHand", "shield")));
            ensureMaxedNetheritePickaxe(inventory);
            return true;
        } catch (Exception ex) {
            plugin.getLogger().warning("Không thể đọc kit '" + name + "': " + ex.getMessage());
            return false;
        }
    }

    private void ensureMaxedNetheritePickaxe(PlayerInventory inventory) {
        ItemStack pickaxe = null;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item != null && item.getType() == Material.NETHERITE_PICKAXE) {
                pickaxe = item;
                break;
            }
        }
        if (pickaxe == null) {
            pickaxe = new ItemStack(Material.NETHERITE_PICKAXE);
            inventory.addItem(pickaxe);
            for (ItemStack item : inventory.getStorageContents()) {
                if (item != null && item.getType() == Material.NETHERITE_PICKAXE) {
                    pickaxe = item;
                    break;
                }
            }
        }
        applyEnchantment(pickaxe, "efficiency", 5);
        applyEnchantment(pickaxe, "fortune", 3);
        applyEnchantment(pickaxe, "unbreaking", 3);
        applyEnchantment(pickaxe, "mending", 1);
    }

    private void applyEnchantment(ItemStack item, String key, int level) {
        Enchantment enchantment = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(key));
        if (enchantment != null) item.addUnsafeEnchantment(enchantment, level);
    }

    boolean setIcon(String name, ItemStack icon) throws IOException {
        File file = jsFile(name);
        if (!file.isFile()) return false;
        JsonObject data = readKit(file);
        data.add("icon", itemToJson(icon));
        writeKit(file, data);
        return true;
    }

    boolean delete(String name) {
        try { File file = jsFile(name); return file.isFile() && file.delete(); }
        catch (IllegalArgumentException ex) { return false; }
    }

    boolean rename(String oldName, String newName) {
        try {
            File oldFile = jsFile(oldName), newFile = jsFile(newName);
            return oldFile.isFile() && !newFile.exists() && oldFile.renameTo(newFile);
        } catch (IllegalArgumentException ex) { return false; }
    }

    List<String> names() {
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".js"));
        if (files != null) for (File file : files)
            names.add(file.getName().substring(0, file.getName().length() - 3));
        return new ArrayList<>(names);
    }

    String id(String name) {
        try {
            JsonElement id = readKit(jsFile(name)).get("id");
            if (id == null) id = readKit(jsFile(name)).get("kitId");
            return id == null || id.isJsonNull() ? null : id.getAsString();
        } catch (Exception ex) { return null; }
    }

    String nameById(String id) {
        if (id == null || id.isBlank()) return null;
        for (String name : names()) if (id.equalsIgnoreCase(id(name))) return name;
        return null;
    }

    ItemStack icon(String name) {
        try { return readItem(readKit(jsFile(name)).get("icon")); }
        catch (Exception ex) { return null; }
    }

    private JsonObject readKit(File file) throws IOException {
        if (!file.isFile()) throw new IOException("Không tìm thấy file");
        if (file.length() > MAX_FILE_BYTES) throw new IOException("File kit vượt quá 1 MB");
        String source = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
        int start = source.indexOf('{');
        int end = source.lastIndexOf('}');
        if (start < 0 || end < start) throw new IOException("Không tìm thấy object dữ liệu kit");
        JsonElement parsed;
        try { parsed = JsonParser.parseString(source.substring(start, end + 1)); }
        catch (JsonParseException ex) { throw new IOException("JS kit phải chứa object JSON-compatible; không thực thi mã JavaScript tùy ý", ex); }
        if (!parsed.isJsonObject()) throw new IOException("Kit phải là object");
        JsonObject root = parsed.getAsJsonObject();
        if (root.has("kit") && root.get("kit").isJsonObject()) root = root.getAsJsonObject("kit");
        return root;
    }

    private void writeKit(File file, JsonObject data) throws IOException {
        Files.writeString(file.toPath(), "module.exports = " + GSON.toJson(data) + ";\n", StandardCharsets.UTF_8);
    }

    private JsonArray firstArray(JsonObject object, String... keys) {
        for (String key : keys) if (object.has(key) && object.get(key).isJsonArray()) return object.getAsJsonArray(key);
        return new JsonArray();
    }

    private JsonElement firstElement(JsonObject object, String... keys) {
        for (String key : keys) if (object.has(key)) return object.get(key);
        return JsonNull.INSTANCE;
    }

    private ItemStack[] readStorage(JsonArray array) {
        ItemStack[] result = new ItemStack[36];
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            if (entry == null || entry.isJsonNull()) continue;
            int slot = i;
            JsonElement item = entry;
            if (entry.isJsonObject() && entry.getAsJsonObject().has("slot")) {
                slot = entry.getAsJsonObject().get("slot").getAsInt();
            }
            if (slot >= 0 && slot < result.length) result[slot] = readItem(item);
        }
        return result;
    }

    private ItemStack[] readArmor(JsonElement element) {
        ItemStack[] result = new ItemStack[4];
        if (element == null || element.isJsonNull()) return result;
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int i = 0; i < Math.min(4, array.size()); i++) result[i] = readItem(array.get(i));
        } else if (element.isJsonObject()) {
            JsonObject armor = element.getAsJsonObject();
            result[0] = readItem(firstElement(armor, "boots"));
            result[1] = readItem(firstElement(armor, "leggings"));
            result[2] = readItem(firstElement(armor, "chestplate"));
            result[3] = readItem(firstElement(armor, "helmet"));
        }
        return result;
    }

    private ItemStack readItem(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (element.isJsonPrimitive() && element.getAsString().isBlank()) return null;
        if (!element.isJsonObject()) throw new IllegalArgumentException("Dữ liệu item phải là object");
        JsonObject item = element.getAsJsonObject();
        JsonElement materialValue = firstElement(item, "material", "type", "id");
        if (materialValue == null || materialValue.isJsonNull()) throw new IllegalArgumentException("Item thiếu material/type/id");
        String materialName = materialValue.getAsString();
        if (materialName.startsWith("minecraft:")) materialName = materialName.substring("minecraft:".length());
        Material material = Material.matchMaterial(materialName);
        if (material == null || material.isAir()) throw new IllegalArgumentException("Material không hợp lệ: " + materialName);
        int amount = item.has("amount") ? item.get("amount").getAsInt()
            : item.has("count") ? item.get("count").getAsInt() : 1;
        if (amount < 1 || amount > 127) throw new IllegalArgumentException("Amount không hợp lệ: " + amount);
        ItemStack stack = new ItemStack(material, amount);
        var meta = stack.getItemMeta();
        JsonElement displayName = firstElement(item, "name", "displayName");
        if (displayName != null && displayName.isJsonPrimitive())
            meta.displayName(net.kyori.adventure.text.Component.text(displayName.getAsString()));
        stack.setItemMeta(meta);
        JsonElement enchants = firstElement(item, "enchantments", "enchants");
        if (enchants != null && enchants.isJsonObject()) {
            for (var entry : enchants.getAsJsonObject().entrySet()) {
                String raw = entry.getKey().toLowerCase(Locale.ROOT);
                NamespacedKey key = NamespacedKey.fromString(raw.contains(":") ? raw : "minecraft:" + raw);
                Enchantment enchantment = key == null ? null : Registry.ENCHANTMENT.get(key);
                int level = entry.getValue().getAsInt();
                if (enchantment == null || level < 1 || level > 255)
                    throw new IllegalArgumentException("Enchant không hợp lệ: " + entry.getKey());
                stack.addUnsafeEnchantment(enchantment, level);
            }
        }
        return stack;
    }

    private JsonArray itemsToJson(List<?> list, int size) {
        JsonArray result = new JsonArray();
        if (list == null) return result;
        for (int i = 0; i < Math.min(size, list.size()); i++) {
            if (list.get(i) instanceof ItemStack stack && !stack.getType().isAir()) {
                JsonObject item = itemToJson(stack).getAsJsonObject();
                item.addProperty("slot", i);
                result.add(item);
            }
        }
        return result;
    }

    private JsonObject armorToJson(List<?> list) {
        JsonObject result = new JsonObject();
        String[] keys = {"boots", "leggings", "chestplate", "helmet"};
        if (list != null) for (int i = 0; i < Math.min(4, list.size()); i++)
            result.add(keys[i], list.get(i) instanceof ItemStack stack ? itemToJson(stack) : JsonNull.INSTANCE);
        return result;
    }

    private JsonElement itemToJson(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return JsonNull.INSTANCE;
        JsonObject item = new JsonObject();
        item.addProperty("material", stack.getType().name());
        item.addProperty("amount", stack.getAmount());
        var meta = stack.getItemMeta();
        if (meta != null && meta.hasDisplayName())
            item.addProperty("name", PlainTextComponentSerializer.plainText().serialize(meta.displayName()));
        if (meta != null && !meta.getEnchants().isEmpty()) {
            JsonObject enchants = new JsonObject();
            meta.getEnchants().forEach((enchantment, level) ->
                enchants.addProperty(enchantment.getKey().toString(), level));
            item.add("enchantments", enchants);
        }
        return item;
    }

    private File jsFile(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,32}"))
            throw new IllegalArgumentException("Tên kit chỉ được gồm chữ, số, _ và - (tối đa 32 ký tự)");
        return new File(folder, name + ".js");
    }
}
