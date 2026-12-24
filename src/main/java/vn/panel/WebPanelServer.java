package vn.panel;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Bukkit;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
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
    private String bindHost = "0.0.0.0", publicHost = "", publicUrl = "";
    private int panelPort = 25031;

    WebPanelServer(ServerPanel plugin) { this.plugin = plugin; }

    void start() {
        if (!plugin.getConfig().getBoolean("web-panel.enabled", true)) return;
        loadServerProperties();
        try {
            server = HttpServer.create(new InetSocketAddress(bindHost, panelPort), 0);
            executor = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "KzdtnBOTpl-WebPanel"); t.setDaemon(true); return t;
            });
            server.setExecutor(executor);
            server.createContext("/", this::handle);
            server.start();
            plugin.getLogger().info("Web Panel listening on http://" + bindHost + ":" + panelPort);
            plugin.getLogger().info("Server settings: " + plugin.getDataFolder().toPath().resolve("kz-server.properties"));
        } catch (IOException e) {
            plugin.getLogger().severe("Cannot start Web Panel: " + e.getMessage());
        }
    }

    void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
        oneTimeCode = null; sessionToken = null;
    }

    boolean isRunning() { return server != null; }

    String createLinkCode() {
        byte[] bytes = new byte[16]; random.nextBytes(bytes);
        oneTimeCode = HexFormat.of().formatHex(bytes);
        codeExpiresAt = Instant.now().getEpochSecond() + 90;
        loadServerProperties();
        String base = publicUrl;
        if (base.isBlank() && !publicHost.isBlank()) {
            String host = publicHost.replaceFirst("^https?://", "").replaceAll("/+$", "");
            base = "http://" + host + ":" + panelPort;
        }
        if (base.isBlank()) {
            String host = bindHost.equals("0.0.0.0") || bindHost.equals("::") ? "SERVER_IP" : bindHost;
            base = "http://" + host + ":" + panelPort;
        }
        return base.replaceAll("/+$", "") + "/?code=" + oneTimeCode;
    }

    private void loadServerProperties() {
        Path file = plugin.getDataFolder().toPath().resolve("kz-server.properties");
        Properties properties = new Properties();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                String template = "# KzdtnBOTpl - PikaMC Web Panel settings\n"
                    + "# Edit this file and restart the server to apply changes.\n"
                    + "bind-address=0.0.0.0\n"
                    + "panel-port=25031\n"
                    + "# Public IP/hostname only; do not include protocol or port.\n"
                    + "server-address=\n"
                    + "# Optional full URL, e.g. https://panel.example.com\n"
                    + "public-url=\n";
                Files.writeString(file, template, StandardCharsets.UTF_8);
            }
            try (InputStream input = Files.newInputStream(file)) {
                properties.load(input);
            }
            bindHost = properties.getProperty("bind-address", "0.0.0.0").trim();
            if (bindHost.isBlank()) bindHost = "0.0.0.0";
            panelPort = Integer.parseInt(properties.getProperty("panel-port", "25031").trim());
            if (panelPort < 1 || panelPort > 65535) throw new IllegalArgumentException("panel-port must be 1..65535");
            publicHost = properties.getProperty("server-address", "").trim();
            publicUrl = properties.getProperty("public-url", "").trim();
        } catch (Exception e) {
            plugin.getLogger().severe("Cannot read kz-server.properties: " + e.getMessage());
            bindHost = "0.0.0.0";
            panelPort = 25031;
            publicHost = "";
            publicUrl = "";
        }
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
                String body = new String(x.getRequestBody().readNBytes(1024), StandardCharsets.UTF_8);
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