package pl.globaldlc.bot;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The /download links, served by the bot itself and reachable from anywhere.
 *
 * <p>The mod (~58 MB) is too big for a Discord attachment, and the panel's address (this PC's public IP) only works
 * with port 7332 open in the Windows firewall and forwarded on the router - so from outside the link never loaded.
 * Here the bot serves ONLY {@code /dl/<token>/GlobalDLC.jar} on 127.0.0.1, and a Cloudflare quick tunnel
 * ({@code cloudflared}, free, no account) gives that a public https address. Nothing else is reachable through it -
 * the panel and its admin API stay local.
 *
 * <p>The tunnel's address changes whenever it restarts; links are made with the current one, so a link from before a
 * restart stops working and {@code /download} simply gives a new one.
 */
public final class DownloadServer {
    private static final int PORT = 7333;
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9]{32}");
    private static final Pattern TUNNEL_URL = Pattern.compile("https://[a-z0-9-]+\\.trycloudflare\\.com");
    private static final String CLOUDFLARED_URL =
            "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe";

    private static volatile String publicUrl;
    private static volatile Process tunnel;
    private static Path downloads;
    private static Path dataDirectory;

    private DownloadServer() {
    }

    /** The public base address ("https://....trycloudflare.com"), or null while the tunnel is not up. */
    public static String publicUrl() {
        return publicUrl;
    }

    /** The public address, waiting up to {@code ms} for a tunnel that is still starting; null if it does not come up. */
    public static String awaitPublicUrl(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (publicUrl == null && downloads != null && System.currentTimeMillis() < end) {
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                break;
            }
        }
        return publicUrl;
    }

    public static synchronized void start(Path dataDir) {
        if (downloads != null) return;
        downloads = dataDir.resolve("downloads");
        dataDirectory = dataDir;
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", PORT), 16);
            server.createContext("/dl/", DownloadServer::serve);
            server.createContext("/", ex -> send(ex, 404, "nie ma takiej strony"));
            server.setExecutor(Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "download-http");
                t.setDaemon(true);
                return t;
            }));
            server.start();
            System.out.println("[Bot] Serwer pobierania na 127.0.0.1:" + PORT);
        } catch (IOException e) {
            System.err.println("[Bot] Serwer pobierania nie wstał (port " + PORT + " zajęty?): " + e);
            return;
        }
        Thread keeper = new Thread(() -> keepTunnel(dataDir.resolve("tools")), "download-tunnel");
        keeper.setDaemon(true);
        keeper.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Process p = tunnel;
            if (p != null) p.destroy();
        }));
    }

    /** /dl/<token>/GlobalDLC.jar -> data/downloads/<token>.jar, as an attachment named GlobalDLC.jar. */
    private static void serve(HttpExchange ex) throws IOException {
        try (ex) {
            String[] parts = ex.getRequestURI().getPath().split("/");
            // "", "dl", token, name
            if (parts.length < 3 || !TOKEN.matcher(parts[2]).matches()) {
                send(ex, 404, "zły link");
                return;
            }
            Path file = downloads.resolve(parts[2] + ".jar");
            if (!Files.isRegularFile(file)) {
                send(ex, 404, "Link wygasł - wpisz /download na serwerze jeszcze raz.");
                return;
            }
            if (builtBeforeClient(file)) {
                // made from an older client: it would be missing features that the current build has
                send(ex, 410, "Ten link prowadzi do starszej wersji moda (sprzed ostatniej aktualizacji) - wpisz /download na serwerze jeszcze raz.");
                return;
            }
            ex.getResponseHeaders().set("Content-Type", "application/java-archive");
            ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"GlobalDLC.jar\"");
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            boolean head = "HEAD".equalsIgnoreCase(ex.getRequestMethod());
            ex.sendResponseHeaders(200, head ? -1 : Files.size(file));
            if (!head)
                try (InputStream in = Files.newInputStream(file); OutputStream out = ex.getResponseBody()) {
                    in.transferTo(out);
                }
        }
    }

    /**
     * True when the mod file was made before the client it was built from was last built. Such a jar is a snapshot of
     * an older client - a link handed out earlier (links live 7 days) must not deliver it as if it were the current mod.
     * If the client can't be found, the file is served as before.
     */
    static boolean builtBeforeClient(Path file) {
        try {
            Path client = new ModBuilder(dataDirectory).clientJar();
            return Files.getLastModifiedTime(file).compareTo(Files.getLastModifiedTime(client)) < 0;
        } catch (IOException e) {
            return false;
        }
    }

    private static void send(HttpExchange ex, int code, String text) throws IOException {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }

    /** Runs cloudflared and starts it again whenever it exits (after 5 s, then up to 2 min between tries). */
    private static void keepTunnel(Path tools) {
        long wait = 5_000;
        while (true) {
            try {
                Path exe = cloudflared(tools);
                Process p = new ProcessBuilder(exe.toString(), "tunnel", "--no-autoupdate", "--url", "http://127.0.0.1:" + PORT)
                        .redirectErrorStream(true).start();
                tunnel = p;
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        Matcher m = TUNNEL_URL.matcher(line);
                        if (m.find() && !m.group().equals(publicUrl)) {
                            publicUrl = m.group();
                            wait = 5_000;
                            System.out.println("[Bot] Linki /download idą przez " + publicUrl);
                        }
                    }
                }
                p.waitFor();
                System.err.println("[Bot] Tunel pobierania się zamknął (kod " + p.exitValue() + ") - startuję go ponownie");
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                System.err.println("[Bot] Tunel pobierania nie działa: " + e);
            }
            publicUrl = null;
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
            wait = Math.min(wait * 2, 120_000);
        }
    }

    /** data/tools/cloudflared.exe - downloaded from Cloudflare's GitHub releases the first time. */
    private static Path cloudflared(Path tools) throws IOException, InterruptedException {
        Path exe = tools.resolve("cloudflared.exe");
        if (Files.isRegularFile(exe) && Files.size(exe) > 1_000_000) return exe;
        Files.createDirectories(tools);
        System.out.println("[Bot] Pobieram cloudflared (tunel dla linków /download)...");
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).connectTimeout(Duration.ofSeconds(15)).build();
        Path tmp = tools.resolve("cloudflared.exe.part");
        HttpResponse<Path> res = http.send(HttpRequest.newBuilder(URI.create(CLOUDFLARED_URL)).timeout(Duration.ofMinutes(5)).build(),
                HttpResponse.BodyHandlers.ofFile(tmp));
        if (res.statusCode() != 200 || Files.size(tmp) < 1_000_000) {
            Files.deleteIfExists(tmp);
            throw new IOException("pobieranie cloudflared: HTTP " + res.statusCode());
        }
        Files.move(tmp, exe, StandardCopyOption.REPLACE_EXISTING);
        return exe;
    }
}
