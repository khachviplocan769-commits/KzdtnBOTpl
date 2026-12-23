package vn.panel;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

final class NamePoolManager {
    static final int MAX_NAMES = 500;
    private final File file;
    private final List<String> names = new ArrayList<>();
    private final Random random = new Random();

    NamePoolManager(JavaPlugin plugin) {
        File folder = new File(plugin.getDataFolder(), "namepool");
        if (!folder.exists() && !folder.mkdirs()) {
            plugin.getLogger().severe("Could not create namepool folder: " + folder.getAbsolutePath());
        }
        file = new File(folder, "names.txt");
        load(plugin);
    }

    private void load(JavaPlugin plugin) {
        if (!file.exists()) {
            try {
                Files.createDirectories(file.toPath().getParent());
                Files.createFile(file.toPath());
            } catch (IOException ex) {
                plugin.getLogger().severe("Could not create namepool file: " + ex.getMessage());
            }
            return;
        }
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String name = line.trim();
                if (valid(name) && !contains(name) && names.size() < MAX_NAMES) names.add(name);
            }
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not read namepool: " + ex.getMessage());
        }
    }

    synchronized boolean add(String name) {
        if (!valid(name) || contains(name) || names.size() >= MAX_NAMES) return false;
        names.add(name);
        return save();
    }

    synchronized boolean remove(String name) {
        boolean removed = names.removeIf(n -> n.equalsIgnoreCase(name));
        return removed && save();
    }

    synchronized boolean clear() {
        names.clear();
        return save();
    }

    synchronized String randomName(Set<String> reserved) {
        if (names.isEmpty()) return null;
        List<String> available = names.stream()
                .filter(n -> reserved.stream().noneMatch(n::equalsIgnoreCase))
                .toList();
        if (available.isEmpty()) return null;
        return available.get(random.nextInt(available.size()));
    }

    synchronized List<String> names() { return List.copyOf(names); }
    synchronized int size() { return names.size(); }

    private boolean contains(String name) {
        return names.stream().anyMatch(n -> n.equalsIgnoreCase(name));
    }

    private boolean valid(String name) {
        return name != null && name.matches("[A-Za-z0-9_]{1,16}");
    }

    private boolean save() {
        try {
            Files.write(file.toPath(), names, StandardCharsets.UTF_8);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }
}
