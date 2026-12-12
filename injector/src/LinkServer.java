import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.function.Predicate;

/**
 * The server inside the GlobalDLC App that every running client talks to (see {@code AppLink} in the mod).
 *
 * <ul>
 *     <li>{@code GET /api/check?uid=..&rel=..} - {@code release=N}, {@code banned=0|1} (for that UID) and
 *     {@code changelog=...} (newlines as {@code \n}), one per line;</li>
 *     <li>{@code GET /mod.jar} - the published release.</li>
 * </ul>
 * The published release lives in {@code data/release}: {@code release.txt} (number), {@code changelog.txt},
 * {@code mod.jar}. Runs while the app is open; its address is stamped into every jar it hands out.
 */
public final class LinkServer {
    private LinkServer() {
    }

    static final Path RELEASE_DIR = Paths.get("data", "release");
    static final Path PORT_FILE = Paths.get("data", "server-port.txt");
    static final int DEFAULT_PORT = 7332;

    private static HttpServer server;
    private static volatile int requests;
    private static volatile long lastRequest;

    public static int port() {
        try {
            return Integer.parseInt(Files.readString(PORT_FILE).trim());
        } catch (Exception e) {
            return DEFAULT_PORT;
        }
    }

    public static boolean running() {
        return server != null;
    }

    public static int requests() {
        return requests;
    }

    public static long lastRequest() {
        return lastRequest;
    }

    public static int release() {
        try {
            return Integer.parseInt(Files.readString(RELEASE_DIR.resolve("release.txt")).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    public static String changelog() {
        try {
            return Files.readString(RELEASE_DIR.resolve("changelog.txt"), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * A UID in its comparable form: {@code CLOUDAN-0000-0005}, {@code 0000-0005} and {@code 5} are all "5".
     */
    public static String norm(String uid) {
        if (uid == null) return "";
        String s = uid.trim().toUpperCase();
        if (s.startsWith("CLOUDAN-")) s = s.substring(8);
        s = s.replace("-", "");
        if (!s.isEmpty() && s.chars().allMatch(Character::isDigit)) {
            s = s.replaceFirst("^0+", "");
            if (s.isEmpty()) s = "0";
        }
        return s;
    }

    /** Who the current release is for: empty = everybody. */
    public static java.util.Set<String> targets() {
        java.util.Set<String> out = new java.util.HashSet<>();
        try {
            for (String l : Files.readAllLines(RELEASE_DIR.resolve("targets.txt"))) if (!l.isBlank()) out.add(norm(l));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static String targetsText() {
        java.util.Set<String> t = targets();
        return t.isEmpty() ? "wszyscy" : String.join(", ", t);
    }

    /** Publishes {@code jar} as the next release, for everybody ({@code targets} empty) or only those UIDs. */
    public static synchronized int publish(Path jar, String notes, java.util.Collection<String> targets) throws IOException {
        int n = publish(jar, notes);
        StringBuilder sb = new StringBuilder();
        for (String t : targets) if (!t.isBlank()) sb.append(norm(t)).append('\n');
        Files.writeString(RELEASE_DIR.resolve("targets.txt"), sb.toString());
        return n;
    }

    /** Publishes {@code jar} as the next release with {@code notes} as what was added. Returns the new number. */
    public static synchronized int publish(Path jar, String notes) throws IOException {
        Files.createDirectories(RELEASE_DIR);
        int next = release() + 1;
        // Stamped with the app address, so whoever installs it connects back here without any setup, and
        // with the release number, so a client can tell which code it is actually running instead of
        // trusting a text file that the swap may never have honoured.
        stamp(jar, RELEASE_DIR.resolve("mod.jar.tmp"), next);
        Files.move(RELEASE_DIR.resolve("mod.jar.tmp"), RELEASE_DIR.resolve("mod.jar"), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(RELEASE_DIR.resolve("changelog.txt"), notes.trim(), StandardCharsets.UTF_8);
        Files.writeString(RELEASE_DIR.resolve("release.txt"), next + "\n");
        return next;
    }

    /* ------------------------------------------------------------------ */
    /* The address players' clients connect to - stamped into every jar    */
    /* ------------------------------------------------------------------ */

    static final Path ADDRESS_FILE = Paths.get("data", "public-address.txt");
    /** Entry name the client reads its built-in app address from. */
    static final String ADDRESS_ENTRY = "gombal_app_address.txt";

    /**
     * The relay through which clients reach this app when it is not on their machine.
     *
     * <p>Address of the relay including the tunnel token, e.g. {@code http://relay.example.com:7333/t/9f2c1b}.
     * A client that is handed a jar with this inside it talks to the app over the internet; the app
     * reaches the relay by connecting out, so nothing has to be forwarded on the owner's router.
     */
    static final Path RELAY_FILE = Paths.get("data", "relay-address.txt");
    /** Entry name the client reads its built-in relay address from. */
    static final String RELAY_ENTRY = "gombal_relay_address.txt";

    /** The relay address (with the token in the path), or empty when the relay is not configured. */
    public static synchronized String relayAddress() {
        try {
            String s = Files.readString(RELAY_FILE).trim();
            return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
        } catch (Exception e) {
            return "";
        }
    }

    public static synchronized void setRelayAddress(String address) {
        try {
            Files.createDirectories(RELAY_FILE.getParent());
            Files.writeString(RELAY_FILE,
                    address == null ? "" : address.trim().replaceAll("/+$", "") + "\n");
        } catch (IOException ignored) {
        }
    }

    /**
     * The address written into every jar this app hands out, so players never configure anything:
     * {@code data/public-address.txt}, or on first use this machine's public IP (asked from ipify) + the port.
     */
    private static boolean detectTried;

    public static synchronized String publicAddress() {
        try {
            String s = Files.readString(ADDRESS_FILE).trim();
            if (!s.isEmpty()) return s;
        } catch (Exception ignored) {
        }
        if (detectTried) return "http://127.0.0.1:" + port();
        detectTried = true;
        String ip = null;
        try {
            var http = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(4)).build();
            var res = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://api.ipify.org")).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200 && res.body().trim().matches("[0-9.]+")) ip = res.body().trim();
        } catch (Exception ignored) {
        }
        String address = "http://" + (ip == null ? "127.0.0.1" : ip) + ":" + port();
        if (ip != null) setPublicAddress(address);
        return address;
    }

    public static synchronized void setPublicAddress(String address) {
        try {
            Files.createDirectories(ADDRESS_FILE.getParent());
            Files.writeString(ADDRESS_FILE, address.trim() + "\n");
        } catch (IOException ignored) {
        }
    }

    /** Entry name the client reads the release it is running from. */
    static final String RELEASE_ENTRY = "gombal_release.txt";

    /** Copies {@code in} to {@code out} with the app address entry (re)written into it. */
    public static void stampAddress(Path in, Path out) throws IOException {
        stamp(in, out, release() + 1);
    }

    /** The same, also writing {@code release} into the jar as {@link #RELEASE_ENTRY}. */
    public static void stamp(Path in, Path out, int release) throws IOException {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(Files.newInputStream(in));
             java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(Files.newOutputStream(out))) {
            java.util.zip.ZipEntry e;
            java.util.Set<String> seen = new java.util.HashSet<>();
            while ((e = zis.getNextEntry()) != null) {
                // Both of ours go first, whatever the source jar carried: a jar that was stamped before
                // (a card, or an older release) already has the address entries in it, and re-adding
                // them would throw "duplicate entry" and lose the whole publish.
                if (e.getName().equals(ADDRESS_ENTRY) || e.getName().equals(RELAY_ENTRY)
                        || e.getName().equals(RELEASE_ENTRY) || !seen.add(e.getName())) continue;
                zos.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
                zis.transferTo(zos);
                zos.closeEntry();
            }
            zos.putNextEntry(new java.util.zip.ZipEntry(ADDRESS_ENTRY));
            zos.write(publicAddress().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            // and the relay, when one is configured: the client prefers it over an address on this
            // machine, because it is the one that works wherever the player happens to be
            String relay = relayAddress();
            if (!relay.isEmpty()) {
                zos.putNextEntry(new java.util.zip.ZipEntry(RELAY_ENTRY));
                zos.write(relay.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }

            zos.putNextEntry(new java.util.zip.ZipEntry(RELEASE_ENTRY));
            zos.write(String.valueOf(Math.max(1, release)).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
    }

    /* ------------------------------------------------------------------ */
    /* Admin API - used by the in-game GlobalPanel, from THIS machine only */
    /* ------------------------------------------------------------------ */

    /** What the in-game panel can do, implemented by the app (the UID book lives there). */
    public interface Admin {
        /** One row per UID: uid, rank, banned (0/1), ban reason. */
        java.util.List<String[]> users();

        void ban(String uid, String reason);

        void unban(String uid);
    }

    private static Admin admin;

    public static void setAdmin(Admin a) {
        admin = a;
    }

    static final Path AVATAR_DIR = Paths.get("data", "avatars");

    /** Avatar picture a client sent for this UID (normalised), or null. */
    public static Path avatarOf(String uid) {
        Path p = AVATAR_DIR.resolve(norm(uid) + ".png");
        return Files.exists(p) ? p : null;
    }

    /** Discord name a client sent for this UID, or null. */
    public static String discordNameOf(String uid) {
        try {
            return Files.readString(AVATAR_DIR.resolve(norm(uid) + ".txt"), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * @param isBanned  takes a UID in {@link #norm} form
     * @param banReason why it is banned (may be empty)
     * @param onAvatar  called (any thread) when a client sent its Discord avatar
     */
    public static synchronized void start(Predicate<String> isBanned, java.util.function.Function<String, String> banReason, Runnable onAvatar) {
        if (server != null) return;
        try {
            server = HttpServer.create(new InetSocketAddress(port()), 0);
        } catch (IOException e) {
            System.err.println("GlobalDLC server: port " + port() + " busy - " + e.getMessage());
            server = null;
            return;
        }
        bannedUids = isBanned;
        banReasonOf = banReason;
        avatarSeen = onAvatar;
        server.createContext("/api/", ex -> {
            count();
            Relay.answered(ex, handle(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                    ex.getRequestURI().getRawQuery(), bodyOf(ex), loopback(ex)));
        });
        server.createContext("/mod.jar", ex -> {
            count();
            Relay.answered(ex, handle(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                    ex.getRequestURI().getRawQuery(), bodyOf(ex), loopback(ex)));
        });
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "globaldlc-server");
            t.setDaemon(true);
            return t;
        }));
        server.start();
    }

    /* ------------------------------------------------------------------ */
    /* One request, answered without an HttpExchange                       */
    /* ------------------------------------------------------------------ */

    /** A status, a content type and bytes - everything the routes below can produce. */
    public record Response(int status, String type, byte[] body) {
        public static Response text(String s) {
            return new Response(200, "text/plain; charset=utf-8", s.getBytes(StandardCharsets.UTF_8));
        }

        public static Response of(int status, String type, byte[] body) {
            return new Response(status, type, body);
        }
    }

    private static boolean loopback(HttpExchange ex) {
        try {
            return ex.getRemoteAddress().getAddress().isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }

    static byte[] bodyOf(HttpExchange ex) {
        try {
            if ("GET".equalsIgnoreCase(ex.getRequestMethod())) return new byte[0];
            return ex.getRequestBody().readAllBytes();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    /**
     * The whole public API in one place.
     *
     * <p>Split out of the HTTP handlers because there are now two ways in: a client on this machine
     * talking to the local port, and a client anywhere talking through the relay. Both must get exactly
     * the same answers, so both call this. {@code loopback} is what keeps the admin routes - publishing
     * and banning - reachable only from this computer: the relay always calls this with it false.
     */
    public static Response handle(String method, String path, String rawQuery, byte[] body, boolean loopback) {
        if (path == null) return new Response(404, "text/plain", new byte[0]);

        if (path.equals("/api/check")) {
            String uid = queryParam(rawQuery, "uid");
            String n = uid == null || uid.equals("none") ? "" : norm(uid);
            boolean banned = !n.isEmpty() && bannedUids != null && bannedUids.test(n);
            java.util.Set<String> targets = targets();
            int rel = targets.isEmpty() || targets.contains(n) ? release() : -1;
            String reason = banned ? String.valueOf(banReasonOf.apply(n)) : "";
            return Response.text("release=" + rel + "\n"
                    + "banned=" + (banned ? 1 : 0) + "\n"
                    + "banReason=" + reason.replace("\r", "").replace("\n", " ") + "\n"
                    + "changelog=" + changelog().replace("\r", "").replace("\n", "\\n") + "\n");
        }

        if (path.equals("/api/avatar")) {
            String uid = queryParam(rawQuery, "uid");
            if (uid == null || uid.equals("none") || !"POST".equalsIgnoreCase(method))
                return new Response(400, "text/plain", new byte[0]);
            byte[] png = body == null ? new byte[0] : body;
            if (png.length > 8 && (png[0] & 0xFF) == 0x89 && png[1] == 0x50) {
                try {
                    Files.createDirectories(AVATAR_DIR);
                    Files.write(AVATAR_DIR.resolve(norm(uid) + ".png"), png);
                    String name = queryParam(rawQuery, "name");
                    if (name != null)
                        Files.writeString(AVATAR_DIR.resolve(norm(uid) + ".txt"), name, StandardCharsets.UTF_8);
                    if (avatarSeen != null) avatarSeen.run();
                } catch (IOException e) {
                    return new Response(500, "text/plain", String.valueOf(e.getMessage()).getBytes(StandardCharsets.UTF_8));
                }
            }
            return Response.text("ok");
        }

        if (path.equals("/api/avatar/get")) {
            String uid = queryParam(rawQuery, "uid");
            Path p = uid == null ? null : avatarOf(uid);
            if (p == null) return new Response(404, "text/plain", new byte[0]);
            try {
                return Response.of(200, "image/png", Files.readAllBytes(p));
            } catch (IOException e) {
                return new Response(404, "text/plain", new byte[0]);
            }
        }

        if (path.startsWith("/api/admin/")) {
            // the panel in the game on THIS computer only - nobody else can ban or publish
            if (!loopback || admin == null)
                return new Response(403, "text/plain", "forbidden".getBytes(StandardCharsets.UTF_8));
            try {
                switch (path) {
                    case "/api/admin/users" -> {
                        StringBuilder sb = new StringBuilder();
                        for (String[] u : admin.users()) {
                            String name = discordNameOf(u[0]);
                            sb.append(u[0]).append('|').append(u[1]).append('|').append(u[2]).append('|')
                                    .append(u[3].replace("|", "/")).append('|').append(name == null ? "" : name.replace("|", "/"))
                                    .append('\n');
                        }
                        return Response.text(sb.toString());
                    }
                    case "/api/admin/info" -> {
                        return Response.text("release=" + release() + "\ntargets=" + targetsText()
                                + "\naddress=" + publicAddress()
                                + "\nrelay=" + relayAddress()
                                + "\nchangelog=" + changelog().replace("\r", "").replace("\n", "\\n") + "\n");
                    }
                    case "/api/admin/ban" -> {
                        admin.ban(queryParam(rawQuery, "uid"), body == null ? "" : new String(body, StandardCharsets.UTF_8));
                        return Response.text("ok");
                    }
                    case "/api/admin/unban" -> {
                        admin.unban(queryParam(rawQuery, "uid"));
                        return Response.text("ok");
                    }
                    case "/api/admin/publish" -> {
                        String notes = body == null ? "" : new String(body, StandardCharsets.UTF_8);
                        java.util.List<String> who = new java.util.ArrayList<>();
                        String t = queryParam(rawQuery, "targets");
                        if (t != null) for (String s : t.split("[,;\\s]+")) if (!s.isBlank()) who.add(s.trim());
                        Path jar = UpdatePage.newestBuild();
                        if (jar == null) throw new IOException("brak jara klienta");
                        return Response.text("release=" + publish(jar, notes, who));
                    }
                    default -> {
                        return new Response(404, "text/plain", new byte[0]);
                    }
                }
            } catch (Exception e) {
                return new Response(500, "text/plain; charset=utf-8",
                        String.valueOf(e.getMessage()).getBytes(StandardCharsets.UTF_8));
            }
        }

        if (path.equals("/mod.jar")) {
            Path jar = RELEASE_DIR.resolve("mod.jar");
            if (!Files.exists(jar)) return new Response(404, "text/plain", "no release".getBytes(StandardCharsets.UTF_8));
            try {
                return Response.of(200, "application/java-archive", Files.readAllBytes(jar));
            } catch (IOException e) {
                return new Response(500, "text/plain", new byte[0]);
            }
        }

        return new Response(404, "text/plain", new byte[0]);
    }

    /** The ban predicate, ban-reason lookup and avatar ping the app handed to {@link #start}. */
    private static Predicate<String> bannedUids;
    private static java.util.function.Function<String, String> banReasonOf;
    private static Runnable avatarSeen;

    /** One parameter out of a raw query string. */
    public static String queryParam(String rawQuery, String key) {
        if (rawQuery == null) return null;
        for (String part : rawQuery.split("&")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(key))
                return URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
        }
        return null;
    }

    /** Counts one request served, however it arrived: the local port or the relay. */
    public static void count() {
        requests++;
        lastRequest = System.currentTimeMillis();
    }

    private static String query(HttpExchange ex, String key) {
        String q = ex.getRequestURI().getRawQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(key))
                return URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
        }
        return null;
    }

    private static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }
}
