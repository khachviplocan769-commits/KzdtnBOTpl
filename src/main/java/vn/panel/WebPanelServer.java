package vn.panel;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Bukkit;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.*;
import java.util.regex.*;

final class WebPanelServer {
    private final ServerPanel plugin;
    private final SecureRandom random = new SecureRandom();
    private HttpServer server;
    private ExecutorService executor;
    private String oneTimeCode, sessionToken;
    private long codeExpiresAt, tokenExpiresAt;

    WebPanelServer(ServerPanel plugin) { this.plugin = plugin; }

    void start() {
        if (!plugin.getConfig().getBoolean("web-panel.enabled", true)) return;
        String host = plugin.getConfig().getString("web-panel.host", "127.0.0.1");
        int port = plugin.getConfig().getInt("web-panel.port", 8765);
        try {
            server = HttpServer.create(new InetSocketAddress(host, port), 0);
            executor = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "KzdtnBOTpl-WebPanel"); t.setDaemon(true); return t;
            });
            server.setExecutor(executor);
            server.createContext("/", this::handle);
            server.start();
            plugin.getLogger().info("Web Panel listening on http://" + host + ":" + port);
        } catch (IOException e) {
            plugin.getLogger().severe("Cannot start Web Panel: " + e.getMessage());
        }
    }

    void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
        oneTimeCode = null; sessionToken = null;
    }

    String createLinkCode() {
        byte[] bytes = new byte[16]; random.nextBytes(bytes);
        oneTimeCode = HexFormat.of().formatHex(bytes);
        codeExpiresAt = Instant.now().getEpochSecond() + 90;
        String url = plugin.getConfig().getString("web-panel.public-url", "").trim();
        if (!url.isEmpty()) return url.replaceAll("/+$", "") + "/?code=" + oneTimeCode;
        String host = plugin.getConfig().getString("web-panel.host", "127.0.0.1");
        if (host.equals("0.0.0.0") || host.equals("::")) host = "SERVER_IP";
        return "http://" + host + ":" + plugin.getConfig().getInt("web-panel.port", 8765) + "/?code=" + oneTimeCode;
    }

    private void handle(HttpExchange x) throws IOException {
        try {
            String path = x.getRequestURI().getPath(), method = x.getRequestMethod();
            if ((path.equals("/") || path.equals("/index.html")) && method.equals("GET")) {
                try (InputStream in = plugin.getResource("web/index.html")) {
                    if (in == null) { send(x, 500, "text/plain", "Web asset missing"); return; }
                    send(x, 200, "text/html; charset=utf-8", new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
                return;
            }
            if (path.equals("/api/auth") && method.equals("POST")) {
                String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
                if (!m.find() || oneTimeCode == null || Instant.now().getEpochSecond() > codeExpiresAt
                    || !constant(oneTimeCode, m.group(1))) {
                    send(x, 401, "application/json", "{\"error\":\"Mã liên kết sai hoặc hết hạn.\"}"); return;
                }
                oneTimeCode = null;
                byte[] bytes = new byte[32]; random.nextBytes(bytes);
                sessionToken = HexFormat.of().formatHex(bytes);
                tokenExpiresAt = Instant.now().getEpochSecond() + 43200;
                send(x, 200, "application/json", "{\"token\":\"" + sessionToken + "\"}"); return;
            }
            if (!authorized(x)) { send(x, 401, "application/json", "{\"error\":\"Unauthorized\"}"); return; }
            if (path.equals("/api/state") && method.equals("GET")) {
                send(x, 200, "application/json", main(plugin::webPanelStateJson)); return;
            }
            if (path.equals("/api/tps") && method.equals("GET")) {
                send(x, 200, "application/json", main(plugin::webPanelTpsJson)); return;
            }
            if (path.equals("/api/reload") && method.equals("POST")) {
                main(() -> { plugin.webPanelReload(); return null; });
                send(x, 200, "application/json", "{\"ok\":true}"); return;
            }
            if (path.startsWith("/api/features/") && path.endsWith("/toggle") && method.equals("POST")) {
                String id = path.substring(14, path.length() - 7);
                boolean ok = main(() -> plugin.webPanelToggle(id));
                send(x, ok ? 200 : 404, "application/json", ok ? "{\"ok\":true}" : "{\"error\":\"Feature not found\"}");
                return;
            }
            send(x, 404, "application/json", "{\"error\":\"Not found\"}");
        } catch (Exception e) {
            plugin.getLogger().warning("Web Panel request error: " + e.getMessage());
            if (x.getResponseCode() == -1) send(x, 500, "application/json", "{\"error\":\"Internal server error\"}");
        } finally { x.close(); }
    }

    private boolean authorized(HttpExchange x) {
        String h = x.getRequestHeaders().getFirst("Authorization");
        return sessionToken != null && Instant.now().getEpochSecond() <= tokenExpiresAt
            && h != null && h.startsWith("Bearer ") && constant(sessionToken, h.substring(7));
    }
    private <T> T main(Callable<T> task) throws Exception {
        if (Bukkit.isPrimaryThread()) return task.call();
        return Bukkit.getScheduler().callSyncMethod(plugin, task).get(5, TimeUnit.SECONDS);
    }
    private static boolean constant(String a, String b) {
        return a != null && b != null && java.security.MessageDigest.isEqual(
            a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
    private static void send(HttpExchange x, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", type);
        x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.getResponseHeaders().set("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; connect-src 'self'");
        x.sendResponseHeaders(status, bytes.length); x.getResponseBody().write(bytes);
    }
}