package vn.panel;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import com.google.gson.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

final class KitManager {
    private final JavaPlugin plugin;
    private final File folder;
    private final File jsFolder;
    private final File importedFolder;

    KitManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "kits");
        this.jsFolder = new File(plugin.getDataFolder(), "Kz_kits");
        this.importedFolder = new File(plugin.getDataFolder(), "VexBot_kits");
        createFolder(plugin, folder);
        createFolder(plugin, jsFolder);
        createFolder(plugin, importedFolder);
        if (!new File(jsFolder, "NetherKnight.js").exists()) {
            plugin.saveResource("Kz_kits/NetherKnight.js", false);
        }
    }

    boolean createFromPlayer(String name, Player player) throws IOException {
        File file = file(name);
        if (file.exists()) return false;
        saveInventory(file, player);
        return true;
    }

    boolean updateFromPlayer(String name, Player player) throws IOException {
        File file = file(name);
        if (!file.exists()) return false;
        YamlConfiguration old = YamlConfiguration.loadConfiguration(file);
        saveInventory(file, player, old.getString("id", UUID.randomUUID().toString()),
                old.getItemStack("icon"));
        return true;
    }

    private void saveInventory(File file, Player player) throws IOException {
        saveInventory(file, player, UUID.randomUUID().toString(), player.getInventory().getItemInMainHand());
    }

    private void saveInventory(File file, Player player, String id, ItemStack icon) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("id", id);
        yaml.set("storage", Arrays.asList(player.getInventory().getStorageContents()));
        yaml.set("armor", Arrays.asList(player.getInventory().getArmorContents()));
        yaml.set("offhand", player.getInventory().getItemInOffHand());
        yaml.set("icon", icon == null ? null : icon.clone());
        yaml.save(file);
    }

    boolean give(String name, PlayerInventory inventory) {
        File legacy, script;
        try { legacy = file(name); script = jsFile(name); }
        catch (IllegalArgumentException ex) { return false; }
        File imported = importedFile(name);
        if (imported.isFile()) return giveImported(imported, inventory);
        if (script.isFile()) {
            try {
                JsonObject data = readScriptKit(script);
                inventory.setStorageContents(readJsonStorage(data.getAsJsonArray("storage")));
                inventory.setArmorContents(readJsonArmor(data.getAsJsonObject("armor")));
                inventory.setItemInOffHand(readJsonItem(data.get("offhand")));
                return true;
            } catch (Exception ex) {
                plugin.getLogger().warning("Không thể đọc kit JS '" + name + "': " + ex.getMessage());
                return false;
            }
        }
        if (!legacy.isFile()) return false;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(legacy);
        inventory.setStorageContents(readItems(yaml.getList("storage"), 36));
        inventory.setArmorContents(readItems(yaml.getList("armor"), 4));
        ItemStack offhand = yaml.getItemStack("offhand");
        inventory.setItemInOffHand(offhand == null ? null : offhand.clone());
        return true;
    }

    boolean setIcon(String name, ItemStack icon) throws IOException {
        File file = file(name);
        if (!file.isFile()) return false;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        yaml.set("icon", icon == null ? null : icon.clone());
        yaml.save(file);
        return true;
    }

    boolean delete(String name) {
        try {
            File legacy = file(name), script = jsFile(name);
            boolean deleted = false;
            if (legacy.isFile()) deleted = legacy.delete();
            if (script.isFile()) deleted = script.delete() || deleted;
            return deleted;
        } catch (IllegalArgumentException ex) { return false; }
    }

    boolean rename(String oldName, String newName) {
        try {
            File oldFile = file(oldName), newFile = file(newName);
            File oldScript = jsFile(oldName), newScript = jsFile(newName);
            if (oldScript.isFile()) return !newScript.exists() && !newFile.exists() && oldScript.renameTo(newScript);
            return oldFile.isFile() && !newFile.exists() && !newScript.exists() && oldFile.renameTo(newFile);
        } catch (IllegalArgumentException ex) { return false; }
    }

    List<String> names() {
        Set<String> result = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        File[] yamlFiles = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        File[] jsFiles = jsFolder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".js"));
        if (yamlFiles != null) for (File f : yamlFiles) result.add(f.getName().substring(0, f.getName().length() - 4));
        if (jsFiles != null) for (File f : jsFiles) result.add(f.getName().substring(0, f.getName().length() - 3));
        File[] importedFiles = importedFolder.listFiles((dir, name) -> {
            String n = name.toLowerCase(Locale.ROOT);
            return n.endsWith(".yml") || n.endsWith(".yaml") || n.endsWith(".js");
        });
        if (importedFiles != null) for (File f : importedFiles) {
            String n = f.getName(); int dot = n.lastIndexOf('.');
            if (dot > 0) result.add(n.substring(0, dot));
        }
        return new ArrayList<>(result);
    }

    String id(String name) {
        try {
            File imported = importedFile(name);
            if (imported.isFile()) {
                if (imported.getName().endsWith(".js")) {
                    JsonElement id = readScriptKit(imported).get("id");
                    return id == null || id.isJsonNull() ? null : id.getAsString();
                }
                return YamlConfiguration.loadConfiguration(imported).getString("id");
            }
            File script = jsFile(name);
            if (script.isFile()) {
                JsonElement id = readScriptKit(script).get("id");
                return id == null || id.isJsonNull() ? null : id.getAsString();
            }
            File file = file(name);
            return file.isFile() ? YamlConfiguration.loadConfiguration(file).getString("id") : null;
        } catch (RuntimeException | IOException ex) { return null; }
    }

    String nameById(String id) {
        if (id == null) return null;
        for (String name : names()) if (id.equalsIgnoreCase(id(name))) return name;
        return null;
    }

    ItemStack icon(String name) {
        try {
            File script = jsFile(name);
            if (script.isFile()) return readJsonItem(readScriptKit(script).get("icon"));
            File file = file(name);
            if (!file.isFile()) return null;
            ItemStack icon = YamlConfiguration.loadConfiguration(file).getItemStack("icon");
            return icon == null ? null : icon.clone();
        } catch (IllegalArgumentException | IOException ex) { return null; }
    }


    private static void createFolder(JavaPlugin plugin, File directory) {
        if (!directory.exists() && !directory.mkdirs())
            plugin.getLogger().severe("Không thể tạo thư mục: " + directory.getAbsolutePath());
    }

    private File importedFile(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("Invalid kit name");
        for (String extension : List.of(".yml", ".yaml", ".js")) {
            File candidate = new File(importedFolder, name + extension);
            if (candidate.isFile()) return candidate;
        }
        return new File(importedFolder, name + ".yml");
    }

    private boolean giveImported(File source, PlayerInventory inventory) {
        try {
            if (source.length() > 1024 * 1024) throw new IOException("File kit vượt quá 1 MB");
            if (source.getName().endsWith(".js")) {
                JsonObject data = readScriptKit(source);
                inventory.setStorageContents(readJsonStorage(data.getAsJsonArray("storage")));
                inventory.setArmorContents(readJsonArmor(data.getAsJsonObject("armor")));
                inventory.setItemInOffHand(readJsonItem(data.get("offhand")));
                return true;
            }
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(source);
            List<?> storage = yaml.getList("storage");
            if (storage == null) storage = yaml.getList("inventory");
            if (storage == null) throw new IOException("Không có storage/inventory được hỗ trợ");
            inventory.setStorageContents(readItems(storage, 36));
            inventory.setArmorContents(readItems(yaml.getList("armor"), 4));
            ItemStack offhand = yaml.getItemStack("offhand");
            inventory.setItemInOffHand(offhand == null ? null : offhand.clone());
            return true;
        } catch (Exception ex) {
            plugin.getLogger().warning("Không thể nhập kit '" + source.getName() + "': " + ex.getMessage());
            return false;
        }
    }

    private File jsFile(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("Invalid kit name");
        return new File(jsFolder, name + ".js");
    }

    // File .js dùng wrapper module.exports; payload là JSON thuần, tuyệt đối không thực thi script.
    private JsonObject readScriptKit(File file) throws IOException {
        if (file.length() > 256 * 1024) throw new IOException("File vượt quá 256 KB");
        String source = java.nio.file.Files.readString(file.toPath(), java.nio.charset.StandardCharsets.UTF_8).trim();
        int declaration = source.indexOf("module.exports");
        if (declaration < 0) throw new IOException("Thiếu module.exports =");
        source = source.substring(declaration);
        if (source.indexOf('=') < 0) throw new IOException("Thiếu dấu = sau module.exports");
        String payload = source.substring(source.indexOf('=') + 1).trim();
        if (payload.endsWith(";")) payload = payload.substring(0, payload.length() - 1).trim();
        JsonElement parsed = JsonParser.parseString(payload);
        if (!parsed.isJsonObject()) throw new IOException("Kit phải là một object JSON");
        return parsed.getAsJsonObject();
    }

    private ItemStack[] readJsonStorage(JsonArray array) {
        ItemStack[] items = new ItemStack[36];
        if (array == null) return items;
        for (JsonElement entry : array) {
            if (!entry.isJsonObject()) continue;
            JsonObject object = entry.getAsJsonObject();
            int slot = object.has("slot") ? object.get("slot").getAsInt() : -1;
            if (slot >= 0 && slot < items.length) items[slot] = readJsonItem(object);
        }
        return items;
    }

    private ItemStack[] readJsonArmor(JsonObject armor) {
        ItemStack[] items = new ItemStack[4];
        if (armor == null) return items;
        items[0] = readJsonItem(armor.get("boots"));
        items[1] = readJsonItem(armor.get("leggings"));
        items[2] = readJsonItem(armor.get("chestplate"));
        items[3] = readJsonItem(armor.get("helmet"));
        return items;
    }

    private ItemStack readJsonItem(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (!element.isJsonObject()) throw new IllegalArgumentException("Vật phẩm phải là object");
        JsonObject item = element.getAsJsonObject();
        String materialName = requiredString(item, "material");
        Material material = Material.matchMaterial(materialName);
        if (material == null || material.isAir()) throw new IllegalArgumentException("Material không hợp lệ: " + materialName);
        int amount = item.has("amount") ? item.get("amount").getAsInt() : 1;
        if (amount < 1 || amount > material.getMaxStackSize()) throw new IllegalArgumentException("Amount không hợp lệ: " + materialName);
        ItemStack stack = new ItemStack(material, amount);
        if (item.has("name")) {
            var meta = stack.getItemMeta();
            meta.displayName(net.kyori.adventure.text.Component.text(item.get("name").getAsString()));
            stack.setItemMeta(meta);
        }
        if (item.has("enchantments") && item.get("enchantments").isJsonObject()) {
            for (var entry : item.getAsJsonObject("enchantments").entrySet()) {
                NamespacedKey key = NamespacedKey.fromString(entry.getKey().toLowerCase(Locale.ROOT));
                Enchantment enchantment = key == null ? null : org.bukkit.Registry.ENCHANTMENT.get(key);
                int level = entry.getValue().getAsInt();
                if (enchantment == null || level < 1 || level > 255) throw new IllegalArgumentException("Enchant không hợp lệ: " + entry.getKey());
                stack.addUnsafeEnchantment(enchantment, level);
            }
        }
        return stack;
    }

    private String requiredString(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) throw new IllegalArgumentException("Thiếu " + key);
        return object.get(key).getAsString();
    }

    private File file(String name) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("Invalid kit name");
        }
        return new File(folder, name + ".yml");
    }

    private ItemStack[] readItems(List<?> list, int size) {
        ItemStack[] items = new ItemStack[size];
        if (list == null) return items;
        for (int i = 0; i < Math.min(size, list.size()); i++) {
            Object item = list.get(i);
            if (item instanceof ItemStack stack) items[i] = stack.clone();
        }
        return items;
    }
}
