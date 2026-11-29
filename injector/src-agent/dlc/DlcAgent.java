package dlc;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent wstrzykiwany do DZIALAJACEGO Minecrafta (Attach API, bez restartu gry).
 *
 * <p>Agent jest celowo maly i glupi: nie dotyka klas gry sam z siebie. Znajduje warstwe 1 klienta
 * (mod wczytany przez gre przy starcie, z nalozonymi mixinami) i przez jej loader budzi warstwe 2
 * ({@code thunder.hack.agent.AgentBootstrap.inject}). Wszystko, co moze sie wywalic, jest
 * lapane i zapisywane do pliku raportu - agent nie ma prawa ubic gry, do ktorej sie podlaczyl.
 *
 * <p>Argumenty: {@code report=<plik>;jar=<jar klienta>}
 */
public final class DlcAgent {
    private DlcAgent() {
    }

    public static void agentmain(String args, Instrumentation inst) {
        Map<String, String> a = parse(args);
        Path report = Paths.get(a.getOrDefault("report",
                System.getProperty("java.io.tmpdir") + File.separator + "globaldlc-inject.txt"));
        Map<String, String> r = new LinkedHashMap<>();
        r.put("status", "error");
        try {
            r.put("pid", String.valueOf(ProcessHandle.current().pid()));
            r.put("java", System.getProperty("java.version"));

            ClassLoader game = gameLoader(inst);
            if (game == null) {
                r.put("message", "W tym procesie nie ma klas Minecrafta");
                write(report, r);
                return;
            }
            r.put("loader", game.getClass().getName());
            r.put("fabric", has(game, "net.fabricmc.loader.api.FabricLoader") ? "tak" : "nie");

            // layer 1 (the mod in mods/) is the copy the game loaded - its mixins are applied; wake it up
            ClassLoader layer1 = loaderOf(inst, "thunder.hack.ThunderHack");
            if (layer1 == null) {
                r.put("status", "ok");
                r.put("hooks", "missing");
                r.put("message", "W grze nie ma warstwy 1 (GlobalDLC w mods/ przy starcie gry)");
                write(report, r);
                return;
            }
            Class<?> boot = Class.forName("thunder.hack.agent.AgentBootstrap", true, layer1);
            String res = String.valueOf(boot.getMethod("inject").invoke(null));
            if (res.startsWith("error:")) {
                r.put("message", res.substring(6));
                write(report, r);
                return;
            }
            r.put("hooks", res);
            r.put("status", "ok");
            r.put("message", "Warstwa 2 dziala w PID " + r.get("pid"));
        } catch (Throwable t) {
            r.put("message", t.getClass().getSimpleName() + ": " + t.getMessage());
            Throwable c = t.getCause();
            if (c != null) r.put("cause", c.getClass().getSimpleName() + ": " + c.getMessage());
        }
        write(report, r);
    }

    /** Loader, ktory widzi klasy Minecrafta (Fabric: Knot, vanilla: AppClassLoader). */
    private static ClassLoader gameLoader(Instrumentation inst) {
        for (Class<?> c : inst.getAllLoadedClasses()) {
            String n = c.getName();
            if (!n.startsWith("net.minecraft.")) continue;
            ClassLoader l = c.getClassLoader();
            if (l != null) return l;
        }
        return null;
    }

    /** Loader of an already loaded class, or null when the game never loaded it. */
    private static ClassLoader loaderOf(Instrumentation inst, String name) {
        for (Class<?> c : inst.getAllLoadedClasses()) {
            if (c.getName().equals(name) && c.getClassLoader() != null) return c.getClassLoader();
        }
        return null;
    }

    private static boolean has(ClassLoader loader, String name) {
        try {
            Class.forName(name, false, loader);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static Map<String, String> parse(String args) {
        Map<String, String> m = new LinkedHashMap<>();
        if (args == null) return m;
        for (String part : args.split(";")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(part.substring(0, i).trim(), part.substring(i + 1).trim());
        }
        return m;
    }

    private static void write(Path p, Map<String, String> r) {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : r.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            Files.writeString(p, sb.toString(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }
}
