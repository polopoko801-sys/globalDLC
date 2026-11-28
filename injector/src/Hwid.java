import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which computer each UID is locked to: {@code data/uid-hwid.txt}, {@code UID=hwid} lines (the client sends a hash of
 * its machine, never anything readable). The first computer that runs a UID is written down; any other gets
 * "mismatch". The Discord bot's /resethwid removes the line, so the next computer to start the UID takes it.
 */
final class Hwid {
    private Hwid() {
    }

    static final Path FILE = Paths.get("data", "uid-hwid.txt");

    static final Path NICKS = Paths.get("data", "uid-nicks.txt");

    /** Remembers the Minecraft nick a UID last played as (data/uid-nicks.txt) - the Discord bot finds licences by it. */
    static synchronized void nick(String uid, String nick) {
        if (uid == null || uid.isEmpty() || nick == null || !nick.matches("[A-Za-z0-9_]{1,16}")) return;
        Map<String, String> m = read(NICKS);
        if (nick.equals(m.get(uid))) return;
        m.put(uid, nick);
        write(NICKS, m);
    }

    /** "ok" (this computer, or now bound to it) or "mismatch" (bound to another). */
    static synchronized String check(String uid, String hwid) {
        Map<String, String> m = read(FILE);
        String bound = m.get(uid);
        if (bound == null || bound.isEmpty()) {
            m.put(uid, hwid);
            write(FILE, m);
            return "ok";
        }
        return bound.equalsIgnoreCase(hwid) ? "ok" : "mismatch";
    }

    private static Map<String, String> read(Path file) {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            if (Files.exists(file))
                for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    int eq = l.indexOf('=');
                    if (eq > 0) out.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
                }
        } catch (IOException ignored) {
        }
        return out;
    }

    private static void write(Path file, Map<String, String> m) {
        List<String> lines = new ArrayList<>();
        m.forEach((k, v) -> lines.add(k + "=" + v));
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }
}
