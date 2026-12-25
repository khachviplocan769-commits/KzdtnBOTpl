package vn.panel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Player;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Dán công trình từ file .nbt (structure block) hoặc .schem (Sponge v2/v3) trong một tick. */
final class StructureModule {
    private static final int HISTORY = 5;

    /** Một công trình đã đọc: kích thước và cách đặt tại góc nhỏ nhất. */
    private record Build(int x, int y, int z, java.util.function.Consumer<Location> place) { }
    private record Snapshot(Location min, Structure blocks) { }

    private final ServerPanel plugin;
    private final File folder;
    private final Deque<Snapshot> history = new ArrayDeque<>();
    private final Map<UUID, Location> first = new HashMap<>();
    private final Map<UUID, Location> second = new HashMap<>();

    StructureModule(ServerPanel plugin) {
        this.plugin = plugin;
        folder = new File(plugin.getDataFolder(), "structures");
        if (!folder.isDirectory() && !folder.mkdirs())
            plugin.getLogger().warning("Không tạo được thư mục " + folder);
    }

    List<File> files() {
        File[] found = folder.listFiles(f -> f.isFile()
            && (f.getName().endsWith(".nbt") || f.getName().endsWith(".schem")));
        if (found == null) return List.of();
        Arrays.sort(found);
        return List.of(found);
    }

    File file(String name) {
        return files().stream()
            .filter(f -> f.getName().equalsIgnoreCase(name) || f.getName().replaceFirst("\\.[a-z]+$", "").equalsIgnoreCase(name))
            .findFirst().orElse(null);
    }

    /** Dán công trình ngay trước mặt, đáy ngang chân người chơi. */
    String paste(Player player, File file) {
        try {
            Build build = read(file);
            Location feet = player.getLocation();
            Vector3 min = inFront(feet, build.x(), build.z());
            return pasteAt(new Location(feet.getWorld(), min.x(), feet.getBlockY(), min.z()), build)
                + " Hoàn tác trong menu Structures hoặc /panel undo.";
        } catch (IOException | IllegalArgumentException ex) {
            return "Không dán được " + file.getName() + ": " + ex.getMessage();
        }
    }

    private record Vector3(int x, int z) { }

    private static Vector3 inFront(Location feet, int sizeX, int sizeZ) {
        int x = feet.getBlockX(), z = feet.getBlockZ();
        return switch (Math.floorMod(Math.round(feet.getYaw() / 90f), 4)) {
            case 0 -> new Vector3(x - sizeX / 2, z + 2);          // nam (+Z)
            case 1 -> new Vector3(x - 1 - sizeX, z - sizeZ / 2);  // tây (-X)
            case 2 -> new Vector3(x - sizeX / 2, z - 1 - sizeZ);  // bắc (-Z)
            default -> new Vector3(x + 2, z - sizeZ / 2);         // đông (+X)
        };
    }

    private String pasteAt(Location min, Build build) {
        check(min.getWorld(), min.getBlockY(), build.x(), build.y(), build.z());
        Structure before = Bukkit.getStructureManager().createStructure();
        before.fill(min, new BlockVector(build.x(), build.y(), build.z()), false);
        history.push(new Snapshot(min.clone(), before));
        while (history.size() > HISTORY) history.removeLast();
        emptyContainers(min, build.x(), build.y(), build.z());
        build.place().accept(min);
        return "Đã dán " + build.x() + "×" + build.y() + "×" + build.z() + " khối.";
    }

    String undo() {
        Snapshot last = history.poll();
        if (last == null) return "Không còn lần dán nào để hoàn tác.";
        BlockVector size = last.blocks().getSize();
        emptyContainers(last.min(), size.getBlockX(), size.getBlockY(), size.getBlockZ());
        place(last.blocks(), last.min());
        return "Đã hoàn tác lần dán gần nhất.";
    }

    /** Đặt điểm góc theo khối đang nhìn, không nhìn khối nào thì theo vị trí đứng. */
    String mark(Player player, boolean isFirst) {
        Block block = player.getTargetBlockExact(64);
        Location at = block != null ? block.getLocation() : player.getLocation().getBlock().getLocation();
        (isFirst ? first : second).put(player.getUniqueId(), at);
        return "Điểm " + (isFirst ? 1 : 2) + ": " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
    }

    String save(Player player, String requested) {
        Location a = first.get(player.getUniqueId()), b = second.get(player.getUniqueId());
        if (a == null || b == null || !Objects.equals(a.getWorld(), b.getWorld()))
            return "Hãy đặt điểm 1 và điểm 2 trong cùng một thế giới trước.";
        String name = requested.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
        if (name.isEmpty()) {
            int number = 1;
            while (new File(folder, "cong-trinh-" + number + ".nbt").exists()) number++;
            name = "cong-trinh-" + number;
        }
        try {
            Location min = new Location(a.getWorld(), Math.min(a.getBlockX(), b.getBlockX()),
                Math.min(a.getBlockY(), b.getBlockY()), Math.min(a.getBlockZ(), b.getBlockZ()));
            BlockVector size = new BlockVector(Math.abs(a.getBlockX() - b.getBlockX()) + 1,
                Math.abs(a.getBlockY() - b.getBlockY()) + 1, Math.abs(a.getBlockZ() - b.getBlockZ()) + 1);
            check(min.getWorld(), min.getBlockY(), size.getBlockX(), size.getBlockY(), size.getBlockZ());
            Structure structure = Bukkit.getStructureManager().createStructure();
            structure.fill(min, size, false);
            Bukkit.getStructureManager().saveStructure(new File(folder, name + ".nbt"), structure);
            return "Đã lưu " + name + ".nbt";
        } catch (IOException | IllegalArgumentException ex) {
            return "Không lưu được: " + ex.getMessage();
        }
    }

    private void check(World world, int minY, int x, int y, int z) {
        long max = plugin.getConfig().getLong("structures.max-blocks", 500_000);
        if (x < 1 || y < 1 || z < 1 || (long) x * y * z > max)
            throw new IllegalArgumentException("kích thước " + x + "×" + y + "×" + z + " vượt giới hạn " + max + " khối");
        if (minY < world.getMinHeight() || minY + y > world.getMaxHeight())
            throw new IllegalArgumentException("công trình vượt quá độ cao của thế giới");
    }

    private Build read(File file) throws IOException {
        if (file.getName().endsWith(".nbt")) {
            Structure structure = Bukkit.getStructureManager().loadStructure(file);
            BlockVector size = structure.getSize();
            return new Build(size.getBlockX(), size.getBlockY(), size.getBlockZ(), min -> place(structure, min));
        }
        return readSchem(file);
    }

    private static void place(Structure structure, Location min) {
        structure.place(min, false, StructureRotation.NONE, Mirror.NONE, 0, 1f, new Random());
    }

    /** Sponge .schem: chỉ đọc khối, không đọc nội dung rương hay chữ trên bảng. */
    private Build readSchem(File file) throws IOException {
        CompoundTag root = NbtIo.readCompressed(file.toPath(), NbtAccounter.unlimitedHeap());
        if (root.contains("Schematic")) root = root.getCompoundOrEmpty("Schematic");
        int width = root.getShortOr("Width", (short) 0) & 0xFFFF;
        int height = root.getShortOr("Height", (short) 0) & 0xFFFF;
        int length = root.getShortOr("Length", (short) 0) & 0xFFFF;
        boolean version3 = root.contains("Blocks");
        CompoundTag blocks = version3 ? root.getCompoundOrEmpty("Blocks") : root;
        CompoundTag palette = blocks.getCompoundOrEmpty("Palette");
        byte[] data = blocks.getByteArray(version3 ? "Data" : "BlockData").orElse(new byte[0]);
        long volume = (long) width * height * length;
        if (volume < 1 || palette.isEmpty() || data.length < volume)
            throw new IllegalArgumentException("không phải file .schem hợp lệ");

        BlockData air = Material.AIR.createBlockData();
        Map<Integer, BlockData> states = new HashMap<>();
        for (String key : palette.keySet()) {
            BlockData state = air;
            try { state = Bukkit.createBlockData(key); }
            catch (IllegalArgumentException ex) { plugin.getLogger().warning(file.getName() + ": bỏ qua khối lạ " + key); }
            states.put(palette.getIntOr(key, 0), state);
        }
        return new Build(width, height, length, min -> {
            int offset = 0;
            for (int i = 0; i < volume && offset < data.length; i++) {
                int id = 0, shift = 0, next;
                do {
                    next = data[offset++];
                    id |= (next & 0x7F) << shift;
                    shift += 7;
                } while ((next & 0x80) != 0 && offset < data.length);
                int x = i % width, z = i / width % length, y = i / (width * length);
                min.getWorld().getBlockAt(min.getBlockX() + x, min.getBlockY() + y, min.getBlockZ() + z)
                    .setBlockData(states.getOrDefault(id, air), false);
            }
        });
    }

    /** Làm rỗng rương trong vùng sắp ghi đè để đồ không rơi ra rồi lại được hoàn tác (nhân đôi). */
    private static void emptyContainers(Location min, int sizeX, int sizeY, int sizeZ) {
        int maxX = min.getBlockX() + sizeX - 1, maxZ = min.getBlockZ() + sizeZ - 1;
        for (int cx = min.getBlockX() >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = min.getBlockZ() >> 4; cz <= maxZ >> 4; cz++) {
                for (BlockState state : min.getWorld().getChunkAt(cx, cz).getTileEntities(false)) {
                    if (state.getX() < min.getBlockX() || state.getX() > maxX || state.getZ() < min.getBlockZ()
                            || state.getZ() > maxZ || state.getY() < min.getBlockY()
                            || state.getY() >= min.getBlockY() + sizeY) continue;
                    if (state instanceof Chest chest) chest.getBlockInventory().clear();
                    else if (state instanceof Container container) container.getInventory().clear();
                }
            }
        }
    }

    /** Kiểm tra tự động: lưu, dán .nbt và .schem, rồi hoàn tác. */
    void selfTest(World world) throws IOException {
        Location source = new Location(world, 0, 150, 0);
        Location target = new Location(world, 8, 150, 0);
        source.getBlock().setType(Material.GOLD_BLOCK, false);
        Structure saved = Bukkit.getStructureManager().createStructure();
        saved.fill(source, new BlockVector(2, 2, 2), false);
        File nbt = new File(folder, "selftest.nbt");
        Bukkit.getStructureManager().saveStructure(nbt, saved);
        pasteAt(target, read(nbt));
        expect(target, Material.GOLD_BLOCK);
        undo();
        expect(target, Material.AIR);

        CompoundTag palette = new CompoundTag();
        palette.putInt("minecraft:air", 0);
        palette.putInt("minecraft:diamond_block", 1);
        CompoundTag root = new CompoundTag();
        root.putShort("Width", (short) 2);
        root.putShort("Height", (short) 1);
        root.putShort("Length", (short) 1);
        root.put("Palette", palette);
        root.putByteArray("BlockData", new byte[] { 1, 0 });
        File schem = new File(folder, "selftest.schem");
        NbtIo.writeCompressed(root, schem.toPath());
        pasteAt(target, read(schem));
        expect(target, Material.DIAMOND_BLOCK);
        undo();
        expect(target, Material.AIR);

        source.getBlock().setType(Material.AIR, false);
        if (!nbt.delete() || !schem.delete()) plugin.getLogger().warning("Không xóa được file selftest.");
    }

    private static void expect(Location at, Material material) {
        Material actual = at.getBlock().getType();
        if (actual != material) throw new IllegalStateException("Structure selftest: cần " + material + ", thấy " + actual);
    }
}
