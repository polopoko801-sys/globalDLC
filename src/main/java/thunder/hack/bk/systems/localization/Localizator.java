package thunder.hack.bk.systems.localization;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** BK's translations, read from BK's own Polish language file (assets/bkclient/lang/pl_pl.lang). */
public final class Localizator {
    private static Map<String, String> table;

    private Localizator() {
    }

    public static String translate(String key) {
        if (key == null) return "";
        if (table == null) load();
        String v = table.get(key);
        return v != null ? v : key;
    }

    public static String translate(String key, Object... args) {
        try {
            return String.format(translate(key), args);
        } catch (Exception e) {
            return translate(key);
        }
    }

    public static String translateOrEmpty(String key) {
        if (table == null) load();
        return table.getOrDefault(key, " ");
    }

    private static synchronized void load() {
        if (table != null) return;
        Map<String, String> map = new HashMap<>();
        try (InputStream in = Localizator.class.getClassLoader().getResourceAsStream("assets/bkclient/lang/pl_pl.lang")) {
            if (in != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    int hash = line.indexOf('#');
                    if (hash >= 0) line = line.substring(0, hash);
                    int eq = line.indexOf('=');
                    if (eq > 0) map.put(line.substring(0, eq).trim(), line.substring(eq + 1).replace("\\n", "\n"));
                }
            }
        } catch (Exception ignored) {
        }
        table = map;
    }
}
