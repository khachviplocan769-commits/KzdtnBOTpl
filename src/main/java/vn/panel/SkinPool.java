package vn.panel;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.properties.Property;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Skin ngẫu nhiên cho bot. Skin trên NameMC là skin của tài khoản Minecraft, nên plugin lấy thẳng từ
 * máy chủ Mojang theo tên tài khoản (NameMC không có API công khai).
 */
final class SkinPool {
    private static final int LIMIT = 40;
    private final ServerPanel plugin;
    private final List<Property> skins = new CopyOnWriteArrayList<>();
    private final Random random = new Random();
    private volatile int generation;

    SkinPool(ServerPanel plugin) { this.plugin = plugin; }

    Property pick() {
        if (skins.isEmpty() || !plugin.getConfig().getBoolean("bot.skins.random", true)) return null;
        return skins.get(random.nextInt(skins.size()));
    }

    int size() { return skins.size(); }

    /** Gọi trên luồng chính; việc tải chạy ở luồng riêng. */
    void load(List<String> fallback) {
        int mine = ++generation;
        skins.clear();
        if (!plugin.getConfig().getBoolean("bot.skins.random", true)) return;
        List<String> names = new ArrayList<>(plugin.getConfig().getStringList("bot.skins.names"));
        if (names.isEmpty()) names.addAll(fallback);
        names.removeIf(name -> !name.matches("[A-Za-z0-9_]{1,16}"));
        Collections.shuffle(names);
        Thread worker = new Thread(() -> fetchAll(names, mine), "KzdtnBOTpl-skins");
        worker.setDaemon(true);
        worker.start();
    }

    void stop() { generation++; }

    private void fetchAll(List<String> names, int mine) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
        int failed = 0;
        for (String name : names) {
            if (mine != generation || skins.size() >= LIMIT || failed >= 8) break;
            try {
                JsonObject account = get(http, "https://api.mojang.com/users/profiles/minecraft/" + name);
                if (account != null) {
                    JsonObject profile = get(http, "https://sessionserver.mojang.com/session/minecraft/profile/"
                        + account.get("id").getAsString() + "?unsigned=false");
                    if (profile != null) for (var element : profile.getAsJsonArray("properties")) {
                        JsonObject property = element.getAsJsonObject();
                        if (property.get("name").getAsString().equals("textures") && mine == generation)
                            skins.add(new Property("textures", property.get("value").getAsString(),
                                property.get("signature").getAsString()));
                    }
                }
                failed = 0;
                Thread.sleep(1500);
            } catch (InterruptedException ex) {
                return;
            } catch (Exception ex) {
                failed++;
            }
        }
        if (skins.isEmpty()) plugin.getLogger().warning("Chưa tải được skin nào từ Mojang; bot dùng skin của người gọi.");
    }

    private static JsonObject get(HttpClient http, String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? JsonParser.parseString(response.body()).getAsJsonObject() : null;
    }
}
