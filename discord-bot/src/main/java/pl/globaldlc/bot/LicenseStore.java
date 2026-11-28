package pl.globaldlc.bot;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The GlobalDLC panel's licence files (injector/data), read and written exactly the way the panel does:
 * <ul>
 *     <li>{@code uid-store.txt} - one UID per line;</li>
 *     <li>{@code uid-ranks.txt} - {@code UID=RANK};</li>
 *     <li>{@code uid-banned.txt} / {@code uid-ban-reasons.txt} - banned UIDs and {@code UID=reason}.</li>
 * </ul>
 * Two files are the bot's own: {@code uid-expiry.txt} ({@code UID=epochMillis}, 0 = lifetime) and
 * {@code uid-owners.txt} ({@code UID=discordUserId}). The panel reloads these files when they change, and its
 * LinkServer tells every client its UID is blocked once the bot bans it - which is how an expired licence stops.
 *
 * <p>Every method reads the files fresh and writes them back whole (through a temp file), so the panel and the
 * bot never work on a stale copy for long.
 */
public final class LicenseStore {
    public static final String[] RANKS = {"CUSTOMER", "SELLER", "OWNER"};
    public static final String PREFIX = "CLOUDAN";
    private static final Pattern VALID = Pattern.compile(PREFIX + "-[A-Z0-9]{4}-[A-Z0-9]{4}");
    public static final String EXPIRED_REASON = "Licencja wygasla";

    private final Path store, ranks, banned, banReasons, expiry, owners;

    public LicenseStore(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        store = dataDir.resolve("uid-store.txt");
        ranks = dataDir.resolve("uid-ranks.txt");
        banned = dataDir.resolve("uid-banned.txt");
        banReasons = dataDir.resolve("uid-ban-reasons.txt");
        expiry = dataDir.resolve("uid-expiry.txt");
        owners = dataDir.resolve("uid-owners.txt");
    }

    /** Everything known about one UID. {@code expires} 0 = lifetime. */
    public record License(String uid, String rank, long expires, boolean banned, String banReason, long ownerId) {
        public boolean expired(long now) {
            return expires > 0 && now >= expires;
        }
    }

    public static boolean isValid(String uid) {
        return uid != null && VALID.matcher(uid).matches();
    }

    /**
     * The panel's form of a UID. A plain number ("12", "#12") is how people type and see it on Discord - it becomes
     * CLOUDAN-0000-0012, the form the panel and the client store.
     */
    public static String normalize(String uid) {
        if (uid == null) return "";
        String s = uid.trim().toUpperCase().replace("#", "");
        if (s.matches("\\d{1,8}")) {
            String n = String.format("%08d", Long.parseLong(s));
            return PREFIX + "-" + n.substring(0, 4) + "-" + n.substring(4);
        }
        return s;
    }

    /** How a UID is shown on Discord: CLOUDAN-0000-0012 -> 12 (other forms as they are). */
    public static String display(String uid) {
        if (uid == null) return "";
        String s = uid.trim().toUpperCase();
        if (s.matches(PREFIX + "-\\d{4}-\\d{4}")) return String.valueOf(Long.parseLong(s.substring(PREFIX.length() + 1).replace("-", "")));
        return s;
    }

    /* ------------------------------------------------------------------ reading */

    public synchronized List<License> all() {
        Map<String, String> r = map(ranks), reasons = map(banReasons), exp = map(expiry), own = map(owners);
        Set<String> bans = new LinkedHashSet<>(lines(banned));
        List<License> out = new ArrayList<>();
        for (String uid : lines(store)) out.add(build(uid, r, reasons, exp, own, bans));
        return out;
    }

    public synchronized License get(String uid) {
        uid = normalize(uid);
        if (!lines(store).contains(uid)) return null;
        return build(uid, map(ranks), map(banReasons), map(expiry), map(owners), new LinkedHashSet<>(lines(banned)));
    }

    private static License build(String uid, Map<String, String> r, Map<String, String> reasons, Map<String, String> exp,
                                 Map<String, String> own, Set<String> bans) {
        return new License(uid, r.getOrDefault(uid, RANKS[0]), parseLong(exp.get(uid)), bans.contains(uid),
                reasons.getOrDefault(uid, ""), parseLong(own.get(uid)));
    }

    /** The next free UID: the highest numbered CLOUDAN-XXXX-XXXX plus one. */
    public synchronized String nextUid() {
        long max = 0;
        for (String uid : lines(store)) {
            String digits = uid.replace(PREFIX + "-", "").replace("-", "");
            if (digits.matches("\\d{8}")) max = Math.max(max, Long.parseLong(digits));
        }
        String n = String.format("%08d", max + 1);
        return PREFIX + "-" + n.substring(0, 4) + "-" + n.substring(4);
    }

    /* ------------------------------------------------------------------ writing */

    /** Adds the UID (or updates it if it exists): rank, expiry, owner. Clears an old expiry ban. */
    public synchronized void put(String uid, String rank, long expires, long ownerId) throws IOException {
        uid = normalize(uid);
        List<String> s = lines(store);
        if (!s.contains(uid)) {
            s.add(0, uid); // the panel shows the newest on top
            write(store, s);
        }
        Map<String, String> r = map(ranks);
        r.put(uid, rank);
        writeMap(ranks, r);
        Map<String, String> e = map(expiry);
        e.put(uid, String.valueOf(expires));
        writeMap(expiry, e);
        if (ownerId > 0) {
            Map<String, String> o = map(owners);
            o.put(uid, String.valueOf(ownerId));
            writeMap(owners, o);
        }
        if (EXPIRED_REASON.equals(map(banReasons).get(uid))) unban(uid);
    }

    public synchronized void setExpiry(String uid, long expires) throws IOException {
        Map<String, String> e = map(expiry);
        e.put(normalize(uid), String.valueOf(expires));
        writeMap(expiry, e);
    }

    public synchronized void ban(String uid, String reason) throws IOException {
        uid = normalize(uid);
        List<String> b = lines(banned);
        if (!b.contains(uid)) {
            b.add(uid);
            write(banned, b);
        }
        Map<String, String> r = map(banReasons);
        r.put(uid, reason == null ? "" : reason.replace('\n', ' ').trim());
        writeMap(banReasons, r);
    }

    public synchronized void unban(String uid) throws IOException {
        uid = normalize(uid);
        List<String> b = lines(banned);
        if (b.remove(uid)) write(banned, b);
        Map<String, String> r = map(banReasons);
        if (r.remove(uid) != null) writeMap(banReasons, r);
    }

    public synchronized boolean remove(String uid) throws IOException {
        uid = normalize(uid);
        List<String> s = lines(store);
        if (!s.remove(uid)) return false;
        write(store, s);
        for (Path p : new Path[]{ranks, banReasons, expiry, owners}) {
            Map<String, String> m = map(p);
            if (m.remove(uid) != null) writeMap(p, m);
        }
        List<String> b = lines(banned);
        if (b.remove(uid)) write(banned, b);
        return true;
    }

    /* ------------------------------------------------------------------ HWID */

    /** The panel's HWID locks (LinkServer / Hwid.java): {@code data/uid-hwid.txt}, keyed by the UID without "CLOUDAN-" and dashes. */
    /** The licence a Minecraft nick last played on (the panel writes uid-nicks.txt when the client starts), or null. */
    public synchronized String uidByNick(String nick) {
        if (nick == null || nick.isBlank()) return null;
        for (var en : map(store.resolveSibling("uid-nicks.txt")).entrySet())
            if (en.getValue().equalsIgnoreCase(nick.trim())) return normalize(en.getKey());
        return null;
    }

    /** The Minecraft nick a licence last played as, or null. */
    public synchronized String nickOf(String uid) {
        return map(store.resolveSibling("uid-nicks.txt")).get(hwidKey(uid));
    }

    private Path hwidFile() {
        return store.resolveSibling("uid-hwid.txt");
    }

    private static String hwidKey(String uid) {
        String s = normalize(uid);
        if (s.startsWith(PREFIX + "-")) s = s.substring(PREFIX.length() + 1);
        s = s.replace("-", "");
        // the panel (LinkServer.norm) keys files by the number without leading zeros: CLOUDAN-0000-0012 -> 12
        if (!s.isEmpty() && s.chars().allMatch(Character::isDigit)) {
            s = s.replaceFirst("^0+", "");
            if (s.isEmpty()) s = "0";
        }
        return s;
    }

    /** Whether this UID is locked to a computer yet (it locks the first time the client runs). */
    public synchronized boolean hwidBound(String uid) {
        String v = map(hwidFile()).get(hwidKey(uid));
        return v != null && !v.isEmpty();
    }

    /** Frees the UID: the next computer that runs it is locked in instead. @return false when it was not locked. */
    public synchronized boolean resetHwid(String uid) throws IOException {
        Map<String, String> m = map(hwidFile());
        if (m.remove(hwidKey(uid)) == null) return false;
        writeMap(hwidFile(), m);
        return true;
    }

    /** The licences a Discord user owns (set by /stworz uzytkownik). */
    public synchronized List<License> ownedBy(long userId) {
        List<License> out = new ArrayList<>();
        for (License l : all()) if (l.ownerId() == userId) out.add(l);
        return out;
    }

    /* ------------------------------------------------------------------ files */

    private static List<String> lines(Path p) {
        List<String> out = new ArrayList<>();
        try {
            if (Files.exists(p))
                for (String l : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    String t = l.trim();
                    if (!t.isEmpty() && !out.contains(t)) out.add(t);
                }
        } catch (IOException ignored) {
        }
        return out;
    }

    private static Map<String, String> map(Path p) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String l : lines(p)) {
            int eq = l.indexOf('=');
            if (eq > 0) out.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
        }
        return out;
    }

    private static void writeMap(Path p, Map<String, String> m) throws IOException {
        List<String> l = new ArrayList<>();
        m.forEach((k, v) -> l.add(k + "=" + v));
        write(p, l);
    }

    /** Whole file through a temp file, so the panel never reads half of it. */
    private static void write(Path p, List<String> lines) throws IOException {
        Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static long parseLong(String s) {
        try {
            return s == null ? 0L : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
