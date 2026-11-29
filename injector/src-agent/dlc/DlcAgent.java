package dlc;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent wstrzykiwany do DZIALAJACEGO Minecrafta (Attach API, bez restartu gry).
 *
 * <p>Agent jest celowo maly i glupi: nie dotyka klas gry sam z siebie. Znajduje loader gry,
 * sprawdza, czy to Fabric, laduje jar klienta w osobnym loaderze i przekazuje sterowanie do
 * {@code thunder.hack.agent.AgentBootstrap} z tego jara. Wszystko, co moze sie wywalic, jest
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

            File jar = new File(a.getOrDefault("jar", ""));
            if (!jar.isFile()) {
                r.put("message", "Nie znaleziono jara klienta: " + jar);
                write(report, r);
                return;
            }
            r.put("jar", jar.getAbsolutePath());
            r.put("jarMb", String.valueOf(Math.round(jar.length() / 1048576.0)));

            URLClassLoader client = new URLClassLoader(new URL[]{jar.toURI().toURL()}, game);
            r.put("clientLoader", "ok");
            Class<?> boot = Class.forName("thunder.hack.agent.AgentBootstrap", true, client);
            Object hooks = boot.getMethod("start", Instrumentation.class, ClassLoader.class)
                    .invoke(null, inst, client);
            r.put("hooks", String.valueOf(hooks));
            r.put("status", "ok");
            r.put("message", "Agent podlaczony do PID " + r.get("pid"));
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
