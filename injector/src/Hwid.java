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

    /** "ok" (this computer, or now bound to it) or "mismatch" (bound to another). */
    static synchronized String check(String uid, String hwid) {
        Map<String, String> m = read();
        String bound = m.get(uid);
        if (bound == null || bound.isEmpty()) {
            m.put(uid, hwid);
            write(m);
            return "ok";
        }
        return bound.equalsIgnoreCase(hwid) ? "ok" : "mismatch";
    }

    private static Map<String, String> read() {
        Map<String, String> out = new LinkedHashMap<>();
        try {
            if (Files.exists(FILE))
                for (String l : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                    int eq = l.indexOf('=');
                    if (eq > 0) out.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
                }
        } catch (IOException ignored) {
        }
        return out;
    }

    private static void write(Map<String, String> m) {
        List<String> lines = new ArrayList<>();
        m.forEach((k, v) -> lines.add(k + "=" + v));
        try {
            Files.createDirectories(FILE.getParent());
            Path tmp = FILE.resolveSibling("uid-hwid.txt.tmp");
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
        }
    }
}
