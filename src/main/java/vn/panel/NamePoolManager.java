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
        seedUnstableNames(plugin, folder);
        seedFullPool(plugin, folder);
    }

    /*
     * Seed the Unstable SMP roster once. A separate marker prevents names from
     * being re-added after an administrator intentionally clears the pool.
     * Existing custom names are preserved and duplicates are ignored.
     */
    private void seedUnstableNames(JavaPlugin plugin, File folder) {
        File marker = new File(folder, ".unstable-roster-seeded");
        if (marker.exists()) return;

        List<String> roster = List.of(
                "ParrotX2", "SpokeIsHere", "Wemmbu", "FlameFrags",
                "Eggchan", "Mapicc", "Lomedy", "Wifies", "TheobaldTheBird",
                "Ashswagg", "ClownPierce", "FerreMC", "PrinceZam", "Pangi",
                "TheRealSquiddo", "JumperWho", "Spongs", "JamatoP", "ManePear",
                "Jaden_MAN", "MinuteTech", "ReinaDrop", "LettuceK", "Deputy_Ace",
                "Sarge_law", "Leow0ok", "Nufuli", "Arachn1d_", "Yungyx",
                "Saparata", "ShoeBilly_", "Boosfer", "Reddoons", "PlanetLord",
                "Spepticle", "Rejoicin", "Itzrealme", "Swight", "Lakerek",
                "Nitenly", "Marlowww", "Derapchu", "4CVIT", "Kenadian",
                "Truoriginal", "Naparizel", "Wyll_", "Mugm_", "Purpled"
        );

        synchronized (this) {
            for (String name : roster) {
                if (valid(name) && !contains(name) && names.size() < MAX_NAMES) {
                    names.add(name);
                }
            }
            if (!save()) {
                plugin.getLogger().severe("Could not seed Unstable SMP names into namepool.");
                return;
            }
            try {
                Files.writeString(marker.toPath(), "seeded\\n", StandardCharsets.UTF_8);
                plugin.getLogger().info("Added Unstable SMP roster names to namepool (" + roster.size() + " curated entries).");
            } catch (IOException ex) {
                plugin.getLogger().warning("Could not write namepool seed marker: " + ex.getMessage());
            }
        }
    }

    /*
     * Expand the default pool to 500 names once. This uses a separate marker
     * so existing installations that already received the Unstable roster are
     * upgraded too. Existing player-added names are retained.
     */
    private void seedFullPool(JavaPlugin plugin, File folder) {
        File marker = new File(folder, ".namepool-500-seeded");
        if (marker.exists()) return;

        String[] first = {
                "Rav", "Zyn", "Vex", "Kry", "Ari", "Nox", "Lun", "Dra",
                "Kai", "Syl", "Tor", "Myr", "Azu", "Fen", "Nyx", "Vor",
                "Eri", "Lux", "Ash", "Zen", "Blitz", "Volt", "Frost", "Storm"
        };
        String[] second = {
                "Zen", "Rex", "Wolf", "Byte", "Void", "Nova", "Flare", "Dash",
                "Fang", "Mist", "Echo", "Spark", "Claw", "Rune", "Drift", "Wing",
                "Peak", "Core", "Wave", "Fox", "Bolt", "Shade", "Rush", "Star"
        };

        synchronized (this) {
            int generated = 0;
            outer:
            for (int a = 0; a < first.length; a++) {
                for (int b = 0; b < second.length; b++) {
                    for (int suffix = 0; suffix < 100; suffix++) {
                        if (names.size() >= MAX_NAMES) break outer;
                        String name = "Kz" + first[a] + second[b]
                                + (suffix < 10 ? "0" : "") + suffix;
                        if (valid(name) && !contains(name)) {
                            names.add(name);
                            generated++;
                        }
                    }
                }
            }

            if (!save()) {
                plugin.getLogger().severe("Could not expand namepool to 500 names.");
                return;
            }
            try {
                Files.writeString(marker.toPath(), "seeded\\n", StandardCharsets.UTF_8);
                plugin.getLogger().info("Namepool initialized: " + names.size()
                        + "/" + MAX_NAMES + " names (" + generated + " generated).");
            } catch (IOException ex) {
                plugin.getLogger().warning("Could not write 500-name seed marker: " + ex.getMessage());
            }
        }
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
