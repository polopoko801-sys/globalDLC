import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * The app's end of the relay line.
 *
 * <p>It only ever makes <b>outbound</b> calls, which is the entire trick: a machine behind a router can
 * reach out, and having reached out it can be reached. The app says "anything for me?" and the relay
 * holds the question open for twenty seconds; when a player's client asks something, the answer to that
 * question is the player's request, and the reply the app sends back is the player's answer.
 *
 * <p>Requests are served by exactly the same code as the local port ({@link LinkServer#handle}), with
 * {@code loopback = false} - so bans, releases, avatars and the jar all work over the relay, while
 * publishing and banning stay impossible from outside, no matter which way they arrive.
 */
public final class RelayClient {

    private RelayClient() {
    }

    private static volatile boolean stop = true;
    private static volatile long lastPull;
    private static volatile String lastError = "";
    private static volatile int handled;
    private static volatile String tunnel = "";
    private static Thread thread;

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    /** True when the relay answered recently - what the app shows in its status line. */
    public static boolean connected() {
        return lastPull > 0 && System.currentTimeMillis() - lastPull < 60_000L;
    }

    public static int handled() {
        return handled;
    }

    public static String error() {
        return lastError;
    }

    public static String tunnel() {
        return tunnel;
    }

    /** (Re)connects using whatever address is configured now. Safe to call while it is already running. */
    public static synchronized void restart() {
        stop();
        String address = LinkServer.relayAddress();
        if (address.isBlank()) {
            lastError = "brak adresu relay (data/relay-address.txt)";
            return;
        }

        int at = address.indexOf("/t/");
        if (at < 0) {
            lastError = "adres relay musi zawierac /t/<token>";
            return;
        }
        String base = address.substring(0, at);
        String token = address.substring(at + 3).replaceAll("/+$", "");
        if (token.isBlank()) {
            lastError = "w adresie relay brakuje tokenu";
            return;
        }
        tunnel = token;
        lastError = "";
        stop = false;

        thread = new Thread(() -> loop(base, token), "globaldlc-relay-client");
        thread.setDaemon(true);
        thread.start();
    }

    public static synchronized void stop() {
        stop = true;
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    private static void loop(String base, String token) {
        long backoff = 1000L;
        while (!stop) {
            try {
                // One poll both fetches and answers: the request comes down the same call it arrives on.
                pull(base, token);
                lastPull = System.currentTimeMillis();
                backoff = 1000L;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                backoff = Math.min(30_000L, backoff * 2);
            }
        }
    }

    /**
     * One long poll. Returns the id of the request it received, or null when the relay had nothing.
     *
     * <p>The body comes back base64 because the same channel carries PNGs and a whole mod jar - text
     * framing would corrupt both.
     */
    private static String pull(String base, String token) throws Exception {
        if (stop) return null;
        String url = base + "/tunnel/pull?token=" + token + "&wait=20";
        HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(35)).GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new java.io.IOException("pull " + res.statusCode());

        String id = null, method = "GET", path = "/", query = "";
        byte[] body = new byte[0];
        for (String line : res.body().split("\n")) {
            int i = line.indexOf('=');
            if (i < 0) continue;
            String k = line.substring(0, i), v = line.substring(i + 1);
            switch (k) {
                case "id" -> id = v.trim();
                case "method" -> method = v.trim();
                case "path" -> path = v.trim();
                case "query" -> query = v;
                case "body" -> {
                    try {
                        body = Base64.getDecoder().decode(v.trim());
                    } catch (IllegalArgumentException ignored) {
                        body = new byte[0];
                    }
                }
                default -> {
                }
            }
        }
        if (id == null || id.equals("0")) return null;

        // Same code as a client on this machine would hit - minus the admin routes, which the relay
        // must never be able to reach.
        LinkServer.Response r = LinkServer.handle(method, path, query, body, false);
        LinkServer.count();
        reply(base, token, id, r);
        handled++;
        return id;
    }

    private static void reply(String base, String token, String id, LinkServer.Response r) throws Exception {
        String url = base + "/tunnel/reply?token=" + token + "&id=" + id;
        HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("X-Status", String.valueOf(r.status()))
                .header("X-Type", r.type())
                .POST(HttpRequest.BodyPublishers.ofByteArray(r.body() == null ? new byte[0] : r.body()))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) throw new java.io.IOException("reply " + res.statusCode());
    }
}
