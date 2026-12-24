package vn.panel;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

final class KitManager {
    private final JavaPlugin plugin;
    private final File folder;

    KitManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "kits");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create kits folder: " + folder.getAbsolutePath());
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
        File file;
        try { file = file(name); } catch (IllegalArgumentException ex) { return false; }
        if (!file.isFile()) return false;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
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
            File file = file(name);
            return file.isFile() && file.delete();
        } catch (IllegalArgumentException ex) { return false; }
    }

    boolean rename(String oldName, String newName) {
        try {
            File oldFile = file(oldName), newFile = file(newName);
            return oldFile.isFile() && !newFile.exists() && oldFile.renameTo(newFile);
        } catch (IllegalArgumentException ex) { return false; }
    }

    List<String> names() {
        File[] files = folder.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files == null) return List.of();
        List<String> result = new ArrayList<>();
        for (File file : files) result.add(file.getName().substring(0, file.getName().length() - 4));
        result.sort(String.CASE_INSENSITIVE_ORDER);
        return result;
    }

    String id(String name) {
        try {
            File file = file(name);
            return file.isFile() ? YamlConfiguration.loadConfiguration(file).getString("id") : null;
        } catch (IllegalArgumentException ex) { return null; }
    }

    String nameById(String id) {
        if (id == null) return null;
        for (String name : names()) if (id.equalsIgnoreCase(id(name))) return name;
        return null;
    }

    ItemStack icon(String name) {
        try {
            File file = file(name);
            if (!file.isFile()) return null;
            ItemStack icon = YamlConfiguration.loadConfiguration(file).getItemStack("icon");
            return icon == null ? null : icon.clone();
        } catch (IllegalArgumentException ex) { return null; }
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
