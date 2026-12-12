import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The relay: the piece that makes "the mod connects to the app even when the app is not on this
 * computer" true.
 *
 * <p><b>The problem.</b> The app is a server, and it runs on one machine - usually the owner's, behind a
 * home router. A player's client cannot reach it: the address is private, and asking every buyer to open
 * a port is not a product. What a player's machine <i>can</i> do is talk to a public address, and what
 * the app's machine <i>can</i> always do is make an outbound connection. So the app dials out to this
 * relay and keeps the line open, and the relay carries requests back down that line.
 *
 * <p><b>The line.</b> The app long-polls {@code /tunnel/pull}: the relay holds the call until there is a
 * request for that token, or until the wait runs out, then answers with it. The app does the work
 * locally - same code path as a client on the same machine, {@link LinkServer#handle} - and posts the
 * answer to {@code /tunnel/reply}. Meanwhile the player is sitting on
 * {@code /t/<token>/api/check?...}, waiting for that answer like any other HTTP call.
 *
 * <p><b>The token.</b> Every tunnel has a random one. It is not a password for the API - the API is
 * public by design - it is there so that different apps on the same relay cannot see each other's
 * traffic, and so that a tunnel cannot be guessed. Keep it out of screenshots; the address with the
 * token in it is exactly what gets stamped into the jars that are handed out.
 *
 * <p>Run it anywhere public: a cheap VPS, a free container host, a spare machine with a forwarded port.
 * {@code Relay.bat} starts it on 7333 and prints the address to paste into the app.
 */
public final class Relay {

    private Relay() {
    }

    /* ------------------------------------------------------------------ */
    /* Pairing an app with a player                                        */
    /* ------------------------------------------------------------------ */

    /** One request on its way to the app: what it asked for, and a latch the player is waiting on. */
    private static final class Pending {
        final long id;
        final String method, path, query;
        final byte[] body;
        final CountDownLatch latch = new CountDownLatch(1);

        Pending(long id, String method, String path, String query, byte[] body) {
            this.id = id;
            this.method = method;
            this.path = path;
            this.query = query;
            this.body = body;
        }

        volatile int status = 504;
        volatile String type = "text/plain";
        volatile byte[] reply = new byte[0];
    }

    /** Everything we hold for one tunnel token. */
    private static final class Tunnel {
        final java.util.Deque<Pending> queue = new java.util.ArrayDeque<>();
        final AtomicLong ids = new AtomicLong();
        volatile long lastPull;
        volatile int requests;
    }

    private static final Map<String, Tunnel> tunnels = new ConcurrentHashMap<>();

    /** How long an app may go without polling before requests are answered with "offline". */
    private static final long ALIVE_MS = 45_000L;

    private static Tunnel tunnel(String token) {
        return tunnels.computeIfAbsent(token, t -> new Tunnel());
    }

    /* ------------------------------------------------------------------ */
    /* The endpoints                                                       */
    /* ------------------------------------------------------------------ */

    /** Starts the relay and blocks forever. Args: {@code [--port N] [--token T]}. */
    public static void main(String[] args) throws Exception {
        int port = 7333;
        for (int i = 0; i < args.length - 1; i++) if (args[i].equals("--port")) port = Integer.parseInt(args[i + 1]);

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/tunnel/", Relay::tunnelCall);
        server.createContext("/t/", Relay::forward);
        server.createContext("/health", ex -> {
            byte[] body = ("relay ok\ntunnels=" + tunnels.size() + "\n").getBytes(StandardCharsets.UTF_8);
            send(ex, 200, "text/plain; charset=utf-8", body);
        });
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(16, r -> {
            Thread t = new Thread(r, "relay");
            t.setDaemon(true);
            return t;
        }));
        server.start();

        System.out.println("Relay slucha na porcie " + port + ".");
        System.out.println("Token: " + localToken());
        System.out.println("Adres do wklejenia w aplikacji: http://<ten-host>:" + port + "/t/" + localToken());
    }

    /** A token for the app on this machine, generated once and kept. */
    public static synchronized String localToken() {
        Path f = Paths.get("data", "relay-token.txt");
        try {
            String s = Files.readString(f).trim();
            if (!s.isEmpty()) return s;
            byte[] raw = new byte[12];
            new SecureRandom().nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            Files.createDirectories(f.getParent());
            Files.writeString(f, token + "\n");
            return token;
        } catch (IOException e) {
            return "gombal";
        }
    }

    /** {@code /tunnel/pull} and {@code /tunnel/reply} - the app's end of the line. */
    private static void tunnelCall(HttpExchange ex) throws IOException {
        URI uri = ex.getRequestURI();
        String path = uri.getPath();

        if (path.equals("/tunnel/pull")) {
            String token = LinkServer.queryParam(uri.getRawQuery(), "token");
            if (token == null || token.isBlank()) {
                send(ex, 400, "text/plain", "no token".getBytes(StandardCharsets.UTF_8));
                return;
            }
            int wait = parseInt(LinkServer.queryParam(uri.getRawQuery(), "wait"), 20);
            Tunnel t = tunnel(token);
            t.lastPull = System.currentTimeMillis();

            Pending job = null;
            long deadline = System.currentTimeMillis() + Math.max(1, Math.min(30, wait)) * 1000L;
            synchronized (t.queue) {
                while (job == null) {
                    job = t.queue.pollFirst();
                    if (job != null) break;
                    long left = deadline - System.currentTimeMillis();
                    if (left <= 0) break;
                    try {
                        t.queue.wait(left);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            if (job == null) {
                send(ex, 200, "text/plain; charset=utf-8", "id=0\n".getBytes(StandardCharsets.UTF_8));
                return;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("id=").append(job.id).append('\n');
            sb.append("method=").append(job.method).append('\n');
            sb.append("path=").append(job.path).append('\n');
            sb.append("query=").append(job.query == null ? "" : job.query).append('\n');
            sb.append("body=").append(Base64.getEncoder().encodeToString(job.body == null ? new byte[0] : job.body)).append('\n');
            send(ex, 200, "text/plain; charset=utf-8", sb.toString().getBytes(StandardCharsets.UTF_8));
            return;
        }

        if (path.equals("/tunnel/reply")) {
            String token = LinkServer.queryParam(uri.getRawQuery(), "token");
            long id = parseLong(LinkServer.queryParam(uri.getRawQuery(), "id"), 0);
            Tunnel t = token == null ? null : tunnels.get(token);
            if (t == null || id == 0) {
                send(ex, 404, "text/plain", "no request".getBytes(StandardCharsets.UTF_8));
                return;
            }
            // find the waiter by id; it is still in the map of pending calls
            Pending job = pendingById(id);
            if (job == null) {
                send(ex, 404, "text/plain", "gone".getBytes(StandardCharsets.UTF_8));
                return;
            }
            job.status = parseInt(ex.getRequestHeaders().getFirst("X-Status"), 200);
            job.type = orDefault(ex.getRequestHeaders().getFirst("X-Type"), "text/plain; charset=utf-8");
            job.reply = readAll(ex.getRequestBody());
            job.latch.countDown();
            send(ex, 200, "text/plain", "ok".getBytes(StandardCharsets.UTF_8));
            return;
        }

        send(ex, 404, "text/plain", new byte[0]);
    }

    /**
     * {@code /t/<token>/<path>} - what a player's client calls.
     *
     * <p>Identical in shape to the app's own API, so the client needs no idea that a relay is involved:
     * {@code /t/xyz/api/check?uid=..} is the same request as {@code /api/check?uid=..} on the local port.
     */
    private static void forward(HttpExchange ex) throws IOException {
        String raw = ex.getRequestURI().getPath();          // /t/<token>/<rest>
        String[] parts = raw.split("/", 4);
        String token = parts.length > 2 ? parts[2] : "";
        String rest = parts.length > 3 ? "/" + parts[3] : "/";
        if (token.isBlank()) {
            send(ex, 404, "text/plain", "no tunnel".getBytes(StandardCharsets.UTF_8));
            return;
        }

        Tunnel t = tunnel(token);
        if (System.currentTimeMillis() - t.lastPull > ALIVE_MS) {
            send(ex, 503, "text/plain; charset=utf-8",
                    "aplikacja jest offline - uruchom GlobalDLC App i zostaw je wlaczone".getBytes(StandardCharsets.UTF_8));
            return;
        }

        Pending job = new Pending(t.ids.incrementAndGet(), ex.getRequestMethod(), rest,
                ex.getRequestURI().getRawQuery(), readAll(ex.getRequestBody()));
        register(job);
        synchronized (t.queue) {
            t.queue.addLast(job);
            t.queue.notifyAll();
        }
        t.requests++;

        try {
            // Long enough for a slow phone tether, short enough that a dead app does not hang a player
            // through a whole loading screen.
            if (!job.latch.await(25, TimeUnit.SECONDS))
                send(ex, 504, "text/plain; charset=utf-8", "brak odpowiedzi aplikacji".getBytes(StandardCharsets.UTF_8));
            else
                send(ex, job.status, job.type, job.reply);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            send(ex, 500, "text/plain", new byte[0]);
        } finally {
            forget(job.id);
        }
    }

    /* ------------------------------------------------------------------ */
    /* Book-keeping                                                        */
    /* ------------------------------------------------------------------ */

    private static final Map<Long, Pending> inFlight = new ConcurrentHashMap<>();

    private static void register(Pending job) {
        inFlight.put(job.id, job);
    }

    private static Pending pendingById(long id) {
        return inFlight.get(id);
    }

    private static void forget(long id) {
        inFlight.remove(id);
    }

    /** Number of tunnels and in-flight calls, for the health endpoint and the app's status line. */
    public static String stats() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Tunnel> e : tunnels.entrySet())
            sb.append(e.getKey()).append(": ").append(e.getValue().requests).append(" zapytan, ")
                    .append(System.currentTimeMillis() - e.getValue().lastPull).append(" ms od ostatniego pull\n");
        return sb.toString();
    }

    /* ------------------------------------------------------------------ */
    /* Small HTTP helpers                                                  */
    /* ------------------------------------------------------------------ */

    /** Writes a response produced by {@link LinkServer#handle} - used by the local server too. */
    static void answered(HttpExchange ex, LinkServer.Response r) throws IOException {
        send(ex, r.status(), r.type(), r.body());
    }

    static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type == null ? "text/plain" : type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, body == null || body.length == 0 ? -1 : body.length);
        if (body != null && body.length > 0)
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
    }

    private static byte[] readAll(InputStream in) {
        try {
            return in.readAllBytes();
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static int parseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String orDefault(String s, String fallback) {
        return s == null || s.isBlank() ? fallback : s;
    }
}
