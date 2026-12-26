package dev.reliquary.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Serves the resource pack that is built into the plugin jar, so a server owner never has to
 * upload it anywhere.
 *
 * <p>The pack lives at {@code pack/Reliquary-ResourcePack.zip} inside the jar (Gradle task
 * {@code packZip} puts it there). At enable time it is read once into memory, hashed, and served
 * over a tiny HTTP server on its own port. Everything served here is a static byte array, so no
 * handler ever touches the Bukkit API from a foreign thread.</p>
 *
 * <p>Two honest limitations, both reported to the console at startup:</p>
 * <ul>
 *   <li>Clients must be able to reach the advertised host and port. A managed host that only
 *       forwards the game port will need {@code public-host} pointed at a proxy, or the external
 *       {@code url} mode instead.</li>
 *   <li>Minecraft refuses plain {@code http://} packs when the client cannot download them, so the
 *       console line tells you exactly which URL to test in a browser.</li>
 * </ul>
 */
public final class PackServer {

    /** Path inside the jar. Written by the Gradle {@code packZip} task, never by hand. */
    public static final String RESOURCE_PATH = "pack/Reliquary-ResourcePack.zip";

    private static final byte[] EMPTY = new byte[0];

    private final ReliquaryPlugin plugin;

    private ReliquaryConfig.ResourcePack cfg;
    private byte[] zip = EMPTY;
    private byte[] hash;
    private String sha1Hex = "";
    private UUID uuid;
    private String url = "";
    private HttpServer server;
    private ExecutorService pool;
    private boolean serving;
    private String fingerprint;

    public PackServer(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    /** (Re)starts the service from a validated config snapshot. Safe to call on reload. */
    public void start(ReliquaryConfig.ResourcePack config) {
        String next = fingerprint(config);
        if (next.equals(this.fingerprint) && (server != null || !url.isBlank())) {
            // Same listen address, same url: keep the socket open and only refresh prompt/force.
            this.cfg = config;
            return;
        }
        stop();
        this.fingerprint = next;
        this.cfg = config;

        if (!config.enabled) {
            plugin.getLogger().info("Resource pack delivery is disabled (resource-pack.enabled: false).");
            return;
        }

        if (!config.externalUrl.isBlank()) {
            // External mode: someone already hosts the file. Nothing to serve, only to announce.
            this.url = config.externalUrl;
            this.uuid = uuidFor(url);
            plugin.getLogger().info("Resource pack: using external url " + url);
            return;
        }

        if (!config.embedded) {
            plugin.getLogger().info("Resource pack: embedded server off and no url set - players must "
                    + "install resourcepack/ manually (or set items.mjolnir.model: '').");
            return;
        }

        this.zip = readBundledPack();
        if (this.zip.length == 0) {
            plugin.getLogger().severe("Resource pack: " + RESOURCE_PATH + " is missing from the jar, so the "
                    + "built-in pack server cannot start. This build is broken - report it. Players will see "
                    + "the missing-model texture unless items.mjolnir.model is set to ''.");
            return;
        }

        this.hash = sha1(this.zip);
        this.sha1Hex = hex(this.hash);

        try {
            InetSocketAddress address = new InetSocketAddress(config.bindAddress, config.port);
            HttpServer created = HttpServer.create(address, 0);
            String path = normalisePath(config.path);
            created.createContext(path, this::handlePack);
            created.createContext("/", this::handleIndex);
            this.pool = Executors.newFixedThreadPool(2, daemon("Reliquary-PackServer"));
            created.setExecutor(this.pool);
            created.start();
            this.server = created;
            this.serving = true;
        } catch (Throwable ex) {
            // BindException when the port is taken, but also LinkageError on the rare launcher that
            // starts the server with --limit-modules and leaves jdk.httpserver out. Either way the
            // plugin must keep working: gameplay never depends on the pack.
            plugin.getLogger().severe("Resource pack: could not start the built-in server on "
                    + config.bindAddress + ":" + config.port + " (" + ex.getClass().getSimpleName()
                    + ": " + ex.getMessage() + "). If the port is taken, change resource-pack.embedded.port. "
                    + "If this host blocks extra ports or restricts JDK modules, set resource-pack.url to "
                    + "an https link you host yourself and players get the pack that way.");
            stop();
            this.fingerprint = null;
            return;
        }

        this.url = resolveUrl(config);
        this.uuid = uuidFor(sha1Hex);

        plugin.getLogger().info("Resource pack: serving the built-in pack (" + zip.length + " bytes, sha1 "
                + sha1Hex + ") on " + config.bindAddress + ":" + config.port + normalisePath(config.path));
        plugin.getLogger().info("Resource pack url sent to clients: " + url);

        if (url.isBlank()) {
            plugin.getLogger().warning("Resource pack: the built-in server is listening, but no address players "
                    + "could reach was found, so NO pack is being sent. Set resource-pack.embedded.public-host "
                    + "to the hostname players connect to (or resource-pack.url to a pack you host yourself), "
                    + "then run /reliquary reload.");
        } else if (config.publicHost.isBlank() && isUnreachable(config.bindAddress)) {
            plugin.getLogger().warning("Resource pack: binding to " + config.bindAddress + " and advertising "
                    + url + ", which only works if players can reach this machine on port " + config.port
                    + ". If they cannot, set resource-pack.embedded.public-host.");
        } else {
            plugin.getLogger().info("Resource pack: open that url in a browser once - if it downloads the zip, "
                    + "clients can reach it too.");
        }
    }

    /** Stops the HTTP server, if it is running. Idempotent. */
    public void stop() {
        if (server != null) {
            try {
                server.stop(0);
            } catch (Throwable ignored) {
                // Shutting down anyway.
            }
            server = null;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        serving = false;
        fingerprint = null;
        zip = EMPTY;
        hash = null;
        sha1Hex = "";
        url = "";
        uuid = null;
    }

    /** True when there is something to send to clients. */
    public boolean available() {
        return cfg != null && cfg.enabled && (!url.isBlank() && (serving || !cfg.externalUrl.isBlank()));
    }

    /** Hands the pack to one player. Must be called from the main thread (it sends a packet). */
    public void send(Player player) {
        if (!available()) {
            return;
        }
        player.setResourcePack(uuid, url, hash, cfg.prompt, cfg.force);
    }

    public String url() {
        return url;
    }

    /** {@code external url}, {@code built-in server}, {@code disabled} or {@code no url}. */
    public String mode() {
        if (cfg == null) {
            return "not initialised";
        }
        if (!cfg.enabled) {
            return "disabled";
        }
        if (!cfg.externalUrl.isBlank()) {
            return "external url";
        }
        if (serving) {
            return "built-in server";
        }
        return "no url";
    }

    /** Size of the pack held in memory, or 0 in external mode (the file is not ours to measure). */
    public int packSize() {
        return zip.length;
    }

    /** sha1 of the bundled pack, empty in external mode. */
    public String sha1() {
        return sha1Hex.isBlank() ? "(external)" : sha1Hex;
    }

    /** One-line state for {@code /reliquary pack}. */
    public String describe() {
        if (cfg == null) {
            return "not initialised";
        }
        if (!cfg.enabled) {
            return "disabled (resource-pack.enabled: false)";
        }
        if (!url.isBlank()) {
            return (serving ? "embedded, " + zip.length + " bytes, " : (cfg.externalUrl.isBlank() ? "" : "external, "))
                    + "url " + url + (sha1Hex.isBlank() ? "" : " sha1 " + sha1Hex);
        }
        return "not available - see the console for the reason";
    }

    // ---- HTTP -----------------------------------------------------------------------------

    private void handlePack(HttpExchange exchange) {
        try {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                write(exchange, 405, "text/plain; charset=utf-8",
                        "Method not allowed. Use GET.\n".getBytes(StandardCharsets.UTF_8));
                return;
            }

            var headers = exchange.getResponseHeaders();
            headers.set("ETag", "\"" + sha1Hex + "\"");
            headers.set("Cache-Control", "public, max-age=86400");
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("Content-Disposition", "attachment; filename=\"Reliquary-ResourcePack.zip\"");

            String ifNoneMatch = exchange.getRequestHeaders().getFirst("If-None-Match");
            if (ifNoneMatch != null && ifNoneMatch.replace("\"", "").trim().equalsIgnoreCase(sha1Hex)) {
                exchange.sendResponseHeaders(304, -1);
                return;
            }

            write(exchange, 200, "application/zip", zip);
        } catch (IOException ignored) {
            // Client hung up mid-download. Normal, and nothing useful to log.
        } finally {
            exchange.close();
        }
    }

    private void handleIndex(HttpExchange exchange) {
        try {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                write(exchange, 405, "text/plain; charset=utf-8",
                        "Method not allowed. Use GET.\n".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String html = "<!doctype html><meta charset=utf-8><title>Reliquary resource pack</title>"
                    + "<h1>Reliquary resource pack</h1>"
                    + "<p>This server runs <b>Reliquary</b>, which serves its resource pack directly.</p>"
                    + "<p><a href=\"" + escape(normalisePath(cfg.path)) + "\">Download the pack</a> "
                    + "(" + zip.length + " bytes, sha1 <code>" + sha1Hex + "</code>)</p>"
                    + "<p>Players normally get it automatically on join.</p>";
            write(exchange, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // ignored
        } finally {
            exchange.close();
        }
    }

    private void write(HttpExchange exchange, int status, String contentType, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
    }

    // ---- helpers --------------------------------------------------------------------------

    private byte[] readBundledPack() {
        try (InputStream in = plugin.getResource(RESOURCE_PATH)) {
            return in == null ? EMPTY : in.readAllBytes();
        } catch (IOException ex) {
            plugin.getLogger().severe("Resource pack: could not read " + RESOURCE_PATH + " - " + ex);
            return EMPTY;
        }
    }

    private static byte[] sha1(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 is required by the Java platform", ex);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private String resolveUrl(ReliquaryConfig.ResourcePack config) {
        String host = config.publicHost.isBlank() ? autoHost() : config.publicHost.trim();
        // A full url in public-host is taken as the complete pack url (reverse proxy, https, ...).
        if (host.startsWith("http://") || host.startsWith("https://")) {
            return host;
        }
        if (host.isBlank()) {
            return "";
        }
        return "http://" + host + ":" + config.port + normalisePath(config.path);
    }

    /** Best guess at an address players can reach, or blank when only the admin knows. */
    private String autoHost() {
        String configured = plugin.getServer().getIp();
        if (configured != null && !configured.isBlank() && !isUnreachable(configured)) {
            return configured.trim();
        }
        try {
            String local = InetAddress.getLocalHost().getHostAddress();
            return isUnreachable(local) ? "" : local;
        } catch (IOException ex) {
            return "";
        }
    }

    private static boolean isUnreachable(String host) {
        return host == null || host.isBlank() || host.equals("0.0.0.0") || host.equals("::")
                || host.startsWith("127.") || host.equalsIgnoreCase("localhost");
    }

    private static String normalisePath(String path) {
        if (path == null || path.isBlank()) {
            return "/reliquary/pack.zip";
        }
        String trimmed = path.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    /** Changes only when something that affects binding or the advertised url changes. */
    private static String fingerprint(ReliquaryConfig.ResourcePack config) {
        return config.enabled + "|" + config.externalUrl + "|" + config.embedded + "|"
                + config.bindAddress + "|" + config.port + "|" + config.publicHost + "|" + config.path;
    }

    private static UUID uuidFor(String seed) {
        return UUID.nameUUIDFromBytes(("reliquary:resourcepack:" + seed).getBytes(StandardCharsets.UTF_8));
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    private static ThreadFactory daemon(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
