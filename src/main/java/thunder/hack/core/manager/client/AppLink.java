package thunder.hack.core.manager.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import thunder.hack.ThunderHack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The live link between the client and the GlobalDLC App.
 *
 * <p>The app runs a small HTTP server while it is open. The client asks it, at start and then every 20 seconds:
 * {@code GET /api/check?uid=<uid>&rel=<installed release>} and gets back {@code key=value} lines -
 * {@code release} (newest published release number), {@code banned} (0/1, for this UID) and
 * {@code changelog} (what was added, newlines escaped as {@code \n}). {@code GET /mod.jar} is the release itself.
 *
 * <p><b>Where the app is.</b> Four answers are tried in turn, so a player never configures anything and
 * still works wherever the app happens to be running:
 * <ol>
 *   <li>whoever answered last (kept for a minute, so the common case costs nothing);</li>
 *   <li>{@code GlobalDLC/app.txt} - a manual override nobody has to write;</li>
 *   <li>{@code gombal_app_address.txt}, the address the app stamped into this jar - a machine on the same
 *       network as this one, or a public one with a forwarded port;</li>
 *   <li>{@code gombal_relay_address.txt}, the relay - the address that works from anywhere, because the
 *       app dials out to the relay and the relay carries the answer back. Nothing to forward, nothing to
 *       open, and the app can be on the other side of the world (see Relay in the app).</li>
 * </ol>
 * A candidate that fails to answer is skipped, and the next one is tried on the next poll - which is also
 * how an address that goes down (a laptop closed, a VPN dropped) heals itself without a restart.
 *
 * <p><b>Updates.</b> A newer release is downloaded in the background into the mods folder as
 * {@code *.jar.pending} (Fabric ignores it), with the licence card files ({@code uid.txt} and friends) copied
 * over from the running jar so the UID survives. The running jar is locked by Windows, so the swap happens
 * after the game closes: a shutdown hook starts a detached {@code cmd} that waits for the JVM to exit and moves
 * the new jar over the old one. The title screen shows the AKTUALIZACJA screen with the changelog.
 *
 * <p><b>Bans.</b> A banned UID (from the app, or the card's own status) disables the client at once - the
 * player is thrown out of any world and kept on a ban screen. The verdict is remembered on disk
 * ({@code ban.flag}), so closing the app does not lift it; only the app saying "not banned" does.
 */
public final class AppLink {
    private AppLink() {
    }

    public static final String DEFAULT_ADDRESS = "http://127.0.0.1:7332";
    private static final long POLL_MS = 20_000L;

    private static volatile boolean banned;
    private static volatile int remoteRelease = -1;
    private static volatile String changelog = "";
    private static volatile String banReason = "";
    /** Which avatar (by size+hash) was already sent to the app, so it is uploaded once, not every 20 s. */
    private static volatile int sentAvatar;
    /** The address that answered last, and when - see {@link #base()}. */
    private static volatile String workingBase;
    private static volatile long workingAt;
    /** Which release a download was last attempted for, and when, so a broken one is not retried in a loop. */
    private static volatile int triedRelease = -1;
    private static volatile long triedAt;
    /** Downloaded and waiting for the game to close. */
    private static volatile boolean updateReady;
    private static volatile int readyRelease;
    private static boolean hookInstalled;

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    public static boolean banned() {
        ClientUid.Licence licence = ClientUid.licence();
        return banned || (licence != null && licence.banned());
    }

    public static boolean updateReady() {
        return updateReady;
    }

    public static int readyRelease() {
        return readyRelease;
    }

    /** Number of the newest release the app announced (for the menu's "Co nowego"), -1 if unknown. */
    public static int latestRelease() {
        return remoteRelease;
    }

    public static String changelog() {
        return changelog;
    }

    /** Why the app banned this UID (empty when it gave no reason, or the ban came from the card). */
    public static String banReason() {
        return banReason;
    }

    /**
     * What this client actually is, not what it was told.
     *
     * <p>The jar the app publishes carries its release number, so a swap that never happened - a locked jar,
     * a launcher that closed the game before the script ran - can no longer leave the client believing it is
     * on a newer build than the code it is running. The text file is only a fallback, for a jar built here.
     */
    public static int installedRelease() {
        int stamped = stampedRelease();
        if (stamped > 0) return stamped;
        try {
            return Integer.parseInt(Files.readString(dir().resolve("release.txt")).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** The release number stamped into the jar we are running from, or -1 when it was built locally. */
    private static int stampedRelease() {
        try (java.io.InputStream in = AppLink.class.getResourceAsStream("/gombal_release.txt")) {
            if (in == null) return -1;
            return Integer.parseInt(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
        } catch (Throwable e) {
            return -1;
        }
    }

    private static Path dir() {
        return FabricLoader.getInstance().getGameDir().resolve(ConfigManager.CONFIG_FOLDER_NAME);
    }

    /** Where the app is, as far as this machine knows right now - the first candidate. */
    static String address() {
        java.util.List<String> all = candidates();
        return all.isEmpty() ? DEFAULT_ADDRESS : all.get(0);
    }

    /**
     * Every address this client may talk to, best guess first.
     *
     * <p>Ordered by cost rather than by preference: the address that answered last is tried first because
     * nine times out of ten it is the right one and it is the cheapest, then a hand-written override, then
     * what the app stamped into this jar, then the relay, then this machine.
     */
    private static java.util.List<String> candidates() {
        java.util.List<String> out = new java.util.ArrayList<>();
        add(out, workingBase);
        add(out, override());
        add(out, stamped("gombal_app_address.txt"));
        add(out, stamped("gombal_relay_address.txt"));
        add(out, DEFAULT_ADDRESS);
        return out;
    }

    private static void add(java.util.List<String> out, String address) {
        if (address == null) return;
        String s = trimSlash(address.trim());
        if (!s.isEmpty() && !out.contains(s)) out.add(s);
    }

    /** {@code GlobalDLC/app.txt} - a manual override, read every poll so it can be changed in-game. */
    private static String override() {
        Path f = dir().resolve("app.txt");
        try {
            if (Files.exists(f))
                for (String line : Files.readAllLines(f)) {
                    String s = line.trim();
                    if (!s.isEmpty() && !s.startsWith("#")) return s;
                }
        } catch (IOException ignored) {
        }
        return null;
    }

    /** An address the GlobalDLC App wrote into this jar when it handed it out. */
    private static String stamped(String entry) {
        try (InputStream in = AppLink.class.getClassLoader().getResourceAsStream(entry)) {
            if (in != null) {
                String s = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
                if (!s.isEmpty()) return s;
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    /**
     * The address that is answering right now, or the first candidate when none has been proven yet.
     *
     * <p>A proven address is trusted for a minute: the poll is every twenty seconds, and re-probing four
     * addresses on every request would triple the traffic to find out what the last one already knew.
     */
    private static String base() {
        String good = workingBase;
        if (good != null && System.currentTimeMillis() - workingAt < 60_000L) return good;
        for (String candidate : candidates()) {
            try {
                HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(
                                URI.create(candidate + "/api/check?uid=none&rel=0"))
                        .timeout(Duration.ofSeconds(4)).GET().build(), HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() == 200) {
                    workingBase = candidate;
                    workingAt = System.currentTimeMillis();
                    return candidate;
                }
            } catch (Exception ignored) {
                // not this one; try the next
            }
        }
        return address();
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    /** The app on THIS machine, for the owner's in-game panel (admin calls are refused from anywhere else). */
    public static String localAddress() {
        String a = address();
        int colon = a.lastIndexOf(':');
        String port = colon > a.indexOf("//") + 2 ? a.substring(colon + 1) : "7332";
        return "http://127.0.0.1:" + port.replaceAll("[^0-9]", "");
    }

    /** One blocking request to the local app's admin API; null when it is not reachable. */
    public static String admin(String path, String body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(localAddress() + path)).timeout(Duration.ofSeconds(8));
            b = body == null ? b.GET() : b.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            HttpResponse<String> res = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return res.statusCode() == 200 ? res.body() : "ERR " + res.statusCode() + " " + res.body();
        } catch (Exception e) {
            return null;
        }
    }

    /** The avatar PNG the app has for a UID, or null. */
    public static byte[] avatarBytes(String uid) {
        try {
            HttpResponse<byte[]> res = HTTP.send(HttpRequest.newBuilder(URI.create(localAddress() + "/api/avatar/get?uid="
                    + URLEncoder.encode(uid, StandardCharsets.UTF_8))).timeout(Duration.ofSeconds(6)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            return res.statusCode() == 200 ? res.body() : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static void start() {
        banned = Files.exists(dir().resolve("ban.flag"));
        resumePending();
        Thread t = new Thread(() -> {
            boolean first = true;
            while (true) {
                try {
                    check(first);
                } catch (Throwable e) {
                    // app closed / unreachable: keep the last verdict and try again later
                }
                first = false;
                try {
                    Thread.sleep(POLL_MS);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "GlobalDLC-AppLink");
        t.setDaemon(true);
        t.start();
    }

    private static void check(boolean startup) throws Exception {
        String uid = ClientUid.get();
        String base = base();
        String url = base + "/api/check?uid=" + URLEncoder.encode(uid == null ? "none" : uid, StandardCharsets.UTF_8)
                + "&rel=" + installedRelease();
        HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() != 200) {
            // The address that worked a minute ago is down: forget it, so the next poll probes the others.
            if (base.equals(workingBase)) workingBase = null;
            return;
        }
        workingBase = base;
        workingAt = System.currentTimeMillis();

        int rel = -1;
        boolean ban = false;
        String notes = "";
        for (String line : res.body().split("\n")) {
            int i = line.indexOf('=');
            if (i < 0) continue;
            String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
            switch (k) {
                case "release" -> rel = Integer.parseInt(v);
                case "banned" -> ban = v.equals("1") || v.equalsIgnoreCase("true");
                case "changelog" -> notes = v.replace("\\n", "\n");
                case "banReason" -> banReason = v;
            }
        }
        setBanned(ban);
        remoteRelease = rel;
        changelog = notes;

        sendAvatar(uid);

        // Updates are taken whenever one is announced, not only at start: a release published while the
        // game is open is downloaded in the background and installed when the game closes. What is
        // throttled is the *attempt* - a release that keeps failing (no disk space, a half-written file)
        // must not be re-fetched every twenty seconds forever.
        if (rel > installedRelease() && !updateReady) {
            long now = System.currentTimeMillis();
            boolean fresh = rel != triedRelease || now - triedAt > 5 * 60_000L;
            if (fresh) {
                triedRelease = rel;
                triedAt = now;
                download(rel);
            }
        }
    }

    /**
     * Finishes an update a previous session could not.
     *
     * <p>The swap happens after the game closes, in a script that waits for the jar to be released. Kill
     * the game, cut the power, or let that script lose the race, and a downloaded {@code .pending} is
     * still sitting next to the old jar - which, without this, would only be noticed the next time the
     * app happened to offer a newer release than the one already downloaded, i.e. possibly never. So it
     * is picked up at start and the swap is armed again for this session's exit.
     */
    private static void resumePending() {
        try {
            Path own = ownJar();
            if (own == null) return;
            Path pending = own.resolveSibling(own.getFileName() + ".pending");
            if (!Files.exists(pending) || Files.size(pending) < 1024) return;

            // A pending file whose code is ALREADY what is running is a leftover, not news: the launcher
            // drops a fresh build into the mods folder itself, which leaves any .pending downloaded earlier
            // sitting next to it. Resuming that one meant the AKTUALIZACJA screen came back every single
            // launch, for an update that had already happened.
            int pendingRelease = releaseOf(pending);
            if (pendingRelease > 0 && pendingRelease <= installedRelease()) {
                Files.deleteIfExists(pending);
                ThunderHack.LOGGER.info("[GlobalDLC] dropped a stale pending update (already running its code)");
                return;
            }

            readyRelease = pendingRelease > 0 ? pendingRelease : installedRelease() + 1;
            updateReady = true;
            installSwapHook(pending, own, readyRelease);
            ThunderHack.LOGGER.info("[GlobalDLC] found an unfinished update next to the client - it installs when the game closes");
        } catch (Throwable ignored) {
        }
    }

    /** The release number inside a jar on disk, or -1 when it carries none (a build made here). */
    private static int releaseOf(Path jar) {
        try (ZipFile zf = new ZipFile(jar.toFile())) {
            ZipEntry entry = zf.getEntry("gombal_release.txt");
            if (entry == null) return -1;
            try (InputStream in = zf.getInputStream(entry)) {
                return Integer.parseInt(new String(in.readAllBytes(), StandardCharsets.UTF_8).trim());
            }
        } catch (Throwable e) {
            return -1;
        }
    }

    /**
     * Sends the Discord avatar (and name) DiscordIdentity found to the app, which shows it next to this UID.
     * Once per picture - the hash of the bytes is remembered.
     */
    private static void sendAvatar(String uid) {
        byte[] png = DiscordIdentity.avatarPng;
        if (uid == null || png == null) return;
        int sig = java.util.Arrays.hashCode(png);
        if (sig == sentAvatar) return;
        try {
            String name = DiscordIdentity.name();
            String url = base() + "/api/avatar?uid=" + URLEncoder.encode(uid, StandardCharsets.UTF_8)
                    + (name == null ? "" : "&name=" + URLEncoder.encode(name, StandardCharsets.UTF_8));
            HttpResponse<String> res = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(png)).build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) sentAvatar = sig;
        } catch (Exception ignored) {
            // app unreachable - try again on the next poll
        }
    }

    private static void setBanned(boolean ban) throws IOException {
        Path flag = dir().resolve("ban.flag");
        if (ban && !banned) {
            Files.createDirectories(flag.getParent());
            Files.writeString(flag, "banned\n");
        } else if (!ban && banned) {
            Files.deleteIfExists(flag);
        }
        banned = ban;
    }

    /** The jar this client is running from, when it is a plain file in a mods folder. */
    private static Path ownJar() {
        try {
            for (Path p : FabricLoader.getInstance().getModContainer("gombal").orElseThrow().getOrigin().getPaths())
                if (Files.isRegularFile(p) && p.toString().endsWith(".jar")) return p;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void download(int rel) throws Exception {
        Path own = ownJar();
        if (own == null) {
            ThunderHack.LOGGER.warn("[GlobalDLC] update {} available, but the client is not running from a mods jar - skipped", rel);
            return;
        }
        Path pending = own.resolveSibling(own.getFileName() + ".pending");
        Path raw = own.resolveSibling(own.getFileName() + ".download");
        HttpResponse<Path> res = HTTP.send(HttpRequest.newBuilder(URI.create(base() + "/mod.jar")).timeout(Duration.ofMinutes(2)).GET().build(),
                HttpResponse.BodyHandlers.ofFile(raw));
        if (res.statusCode() != 200 || Files.size(raw) < 1024) {
            Files.deleteIfExists(raw);
            return;
        }
        mergeCard(raw, own, pending);
        Files.deleteIfExists(raw);
        readyRelease = rel;
        updateReady = true;
        installSwapHook(pending, own, rel);
        ThunderHack.LOGGER.info("[GlobalDLC] update {} downloaded, installs when the game closes", rel);
    }

    /** New jar + every entry of the old one it does not have (the licence card: uid.txt, uid_avatar.png...). */
    private static void mergeCard(Path fresh, Path old, Path out) throws IOException {
        Set<String> names = new HashSet<>();
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(out))) {
            try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(fresh))) {
                ZipEntry e;
                while ((e = zis.getNextEntry()) != null) {
                    if (!names.add(e.getName())) continue;
                    zos.putNextEntry(new ZipEntry(e.getName()));
                    zis.transferTo(zos);
                    zos.closeEntry();
                }
            }
            try (ZipFile zf = new ZipFile(old.toFile())) {
                var it = zf.entries();
                while (it.hasMoreElements()) {
                    ZipEntry e = it.nextElement();
                    String n = e.getName();
                    if (names.contains(n) || !(n.startsWith("uid") || n.startsWith("licence") || n.startsWith("license"))) continue;
                    names.add(n);
                    zos.putNextEntry(new ZipEntry(n));
                    try (InputStream in = zf.getInputStream(e)) {
                        in.transferTo(zos);
                    }
                    zos.closeEntry();
                }
            }
        }
    }

    private static synchronized void installSwapHook(Path pending, Path target, int rel) {
        if (hookInstalled) return;
        hookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                // A tiny script outside the game: keeps trying to move the new jar over the old one until the
                // game has let go of it (Windows locks a running jar), then records the release it installed
                // and deletes itself. The number is written HERE and not above, because only the script knows
                // whether the move actually happened - writing it first is what made a failed swap look done.
                Path bat = dir().resolve("apply-update.bat");
                Files.writeString(bat, "@echo off\r\n"
                        + "for /l %%i in (1,1,60) do (\r\n"
                        + "  ping -n 2 127.0.0.1 >nul\r\n"
                        + "  move /y \"" + pending + "\" \"" + target + "\" >nul 2>&1 && goto done\r\n"
                        + ")\r\n"
                        + "goto end\r\n"
                        + ":done\r\n"
                        + "> \"" + dir().resolve("release.txt") + "\" echo " + rel + "\r\n"
                        + ":end\r\n"
                        + "del \"%~f0\"\r\n");
                new ProcessBuilder("cmd", "/c", "start", "\"\"", "/min", bat.toString()).start();
            } catch (Throwable ignored) {
            }
        }, "GlobalDLC-update-swap"));
    }

    /** Release whose "co nowego" card the player has already seen; -2 = not read from disk yet. */
    private static int seenNews = -2;

    /**
     * Whether the menu's "CO NOWEGO" card for this release was already shown.
     *
     * <p>The card is a one-shot notice, not furniture: it belongs to a release this jar has not been told
     * about yet, and once the player has opened the menu and left it again it is done - for good, so a
     * restart does not bring the same changelog back.
     */
    public static boolean newsSeen(int release) {
        if (release <= 0) return true;
        if (seenNews == -2) {
            try {
                seenNews = Integer.parseInt(Files.readString(dir().resolve("news_shown.txt")).trim());
            } catch (Throwable e) {
                seenNews = -1;
            }
        }
        return seenNews >= release;
    }

    /** Remembers that the card for {@code release} has been read, so it never comes back. */
    public static void markNewsSeen(int release) {
        if (release <= 0 || newsSeen(release)) return;
        seenNews = release;
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve("news_shown.txt"), String.valueOf(release));
        } catch (Throwable ignored) {
            // no disk, no memory: the card is then shown again next launch
        }
    }

    /** Called every client tick: keeps a banned player out. */
    public static void tick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (banned()) {
            if (mc.world != null) {
                mc.world.disconnect(net.minecraft.text.Text.literal("GlobalDLC: banned"));
                mc.disconnect(new thunder.hack.gui.misc.BanScreen(), false);
                return;
            }
            if (!(mc.currentScreen instanceof thunder.hack.gui.misc.BanScreen))
                mc.setScreen(new thunder.hack.gui.misc.BanScreen());
            return;
        }
        // ban lifted while the screen was up
        if (mc.currentScreen instanceof thunder.hack.gui.misc.BanScreen)
            mc.setScreen(new net.minecraft.client.gui.screen.TitleScreen());
        // No update window here any more. A downloaded update still installs itself when the game closes;
        // it just does not interrupt the menu with a screen about it.
    }
}
