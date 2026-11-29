import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GlobalDLC Injector - male okno produktu: pokazuje, jaki Minecraft (1.21.x, Fabric) jest teraz
 * uruchomiony i wstrzykuje do niego klienta agentem (Attach API), bez zamykania gry.
 *
 * <p>Okno jest cienka skorupa: cala robota siedzi w agencie ({@code injector/src-agent}), ktory po
 * podlaczeniu zostawia raport w pliku tymczasowym - dlatego bledy agenta nigdy nie ubijaja gry,
 * tylko pojawiaja sie w logu pod przyciskiem.
 */
public class GlobalDLCInjector extends GlassFrame {
    private static final String AGENT_RES = "/agent.jar";
    private static final String CLIENT_RES = "/client.jar";

    private final JTextArea logArea = new JTextArea();
    private final InstanceCard card = new InstanceCard();
    private final ThunderInjector.StatusPill pill = new ThunderInjector.StatusPill();
    private final ThunderInjector.BigButton injectBtn =
            new ThunderInjector.BigButton("INJECT", ThunderInjector.Icons.ROCKET);

    private volatile Target target;
    private volatile boolean busy;

    public static void main(String[] args) {
        String a = args.length > 0 ? args[0].toLowerCase() : "";
        if (a.contains("selftest")) {
            List<Target> all = detect();
            all.forEach(t -> System.out.println(t));
            System.out.println("count=" + all.size());
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            GlobalDLCInjector f = new GlobalDLCInjector();
            f.setVisible(true);
            // straight to the front: double-clicked, it opened UNDER the other windows and looked like nothing happened
            f.setAlwaysOnTop(true);
            f.toFront();
            f.requestFocus();
            javax.swing.Timer back = new javax.swing.Timer(800, ev -> f.setAlwaysOnTop(false));
            back.setRepeats(false);
            back.start();
        });
    }

    private GlobalDLCInjector() {
        super("GlobalDLC Injector", "GlobalDLC Injector", 780, 640);
        setBody(buildBody());
        startWatching();
    }

    private JComponent buildBody() {
        JPanel body = new JPanel(new BorderLayout(16, 12));
        body.setOpaque(false);
        body.setBorder(BorderFactory.createEmptyBorder(4, 22, 18, 22));

        body.add(new ThunderInjector.BrandHeader(), BorderLayout.NORTH);

        JPanel column = new JPanel(new BorderLayout(0, 12));
        column.setOpaque(false);

        card.setAlignmentX(0f);
        // the instance card on liquid glass too
        UI.GlassPanel cardGlass = new UI.GlassPanel(18, 18);
        cardGlass.setLayout(new BorderLayout());
        cardGlass.add(card, BorderLayout.CENTER);
        column.add(cardGlass, BorderLayout.NORTH);
        column.add(buildActionRow(), BorderLayout.CENTER);

        body.add(column, BorderLayout.CENTER);
        return body;
    }

    private JComponent buildActionRow() {
        // liquid glass (the app's BK glass) instead of a flat opaque card
        UI.GlassPanel pane = new UI.GlassPanel(18, 18);
        pane.setLayout(new BorderLayout(0, 10));
        pane.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));

        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        JLabel title = new JLabel("Agent");
        title.setForeground(UI.TEXT);
        title.setFont(new Font("Segoe UI", Font.BOLD, 15));
        top.add(title, BorderLayout.WEST);
        top.add(pill, BorderLayout.EAST);

        injectBtn.addActionListener(e -> inject());
        injectBtn.setEnabled(false);

        logArea.setEditable(false);
        logArea.setOpaque(false);
        logArea.setForeground(UI.TEXT_DIM);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logArea.setBorder(BorderFactory.createEmptyBorder(6, 2, 0, 2));
        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(12);

        pane.add(top, BorderLayout.NORTH);
        pane.add(injectBtn, BorderLayout.CENTER);
        pane.add(scroll, BorderLayout.SOUTH);
        pane.addComponentListener(new java.awt.event.ComponentAdapter() {
            public void componentResized(java.awt.event.ComponentEvent e) {
                pane.getComponent(2).setPreferredSize(new Dimension(10, Math.max(90, pane.getHeight() - 190)));
                pane.revalidate();
            }
        });
        return pane;
    }

    // ===================== wykrywanie gry =====================

    /** Jedna uruchomiona instancja Minecrafta. */
    record Target(long pid, String version, String mainClass, Path gameDir, boolean fabric) {
        Path mods() {
            return gameDir == null ? null : gameDir.resolve("mods");
        }

        /** Plik-flaga trybu uspienia (warstwa 1): gdy jest, gra startuje uspiona i czeka na wstrzykniecie. */
        Path injectFlag() {
            return gameDir == null ? null : gameDir.resolve("config").resolve("globaldlc-inject.flag");
        }

        boolean modPresent() {
            Path m = mods();
            if (m == null || !Files.isDirectory(m)) return false;
            try (DirectoryStream<Path> s = Files.newDirectoryStream(m, "*.jar")) {
                for (Path p : s) {
                    String n = p.getFileName().toString().toLowerCase();
                    if (n.contains("globaldlc") || n.contains("gombal") || n.contains("thunderhack")) return true;
                }
            } catch (IOException ignored) {
            }
            return false;
        }

        @Override
        public String toString() {
            return "pid=" + pid + " mc=" + version + (fabric ? " fabric" : " vanilla")
                    + " dir=" + gameDir + " mod=" + modPresent();
        }
    }

    /** Wszystkie procesy, ktore wygladaja na uruchomiony Minecraft (Fabric albo vanilla). */
    /**
     * Running Minecrafts. The JVMs come from the Attach API's own list (what jps shows: main class + arguments) -
     * on Windows ProcessHandle gives no command line for most processes, so the game (e.g. Modrinth's
     * "com.modrinth.theseus.MinecraftLaunch ... KnotClient ...") was never found. ProcessHandle stays as a fallback.
     */
    static List<Target> detect() {
        List<Target> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        try {
            Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
            Class<?> descClass = Class.forName("com.sun.tools.attach.VirtualMachineDescriptor");
            List<?> vms = (List<?>) vmClass.getMethod("list").invoke(null);
            Method id = descClass.getMethod("id"), name = descClass.getMethod("displayName");
            for (Object d : vms) {
                long pid;
                try {
                    pid = Long.parseLong((String) id.invoke(d));
                } catch (NumberFormatException e) {
                    continue;
                }
                Target t = target(pid, (String) name.invoke(d));
                if (t != null && seen.add(pid)) out.add(t);
            }
        } catch (Throwable ignored) {
            // no jdk.attach (a bare JRE) - the fallback below still tries
        }
        for (ProcessHandle ph : ProcessHandle.allProcesses().toList()) {
            if (seen.contains(ph.pid())) continue;
            String cmd = ph.info().commandLine().orElse("");
            if (cmd.isEmpty()) continue;
            Target t = target(ph.pid(), cmd);
            if (t != null && seen.add(ph.pid())) out.add(t);
        }
        return out;
    }

    /** A Minecraft client from its command line / jps display name, or null when it is not one. */
    private static Target target(long pid, String cmd) {
        if (cmd == null) return null;
        boolean vanilla = cmd.contains("net.minecraft.client.main.Main");
        boolean fabric = cmd.contains("net.fabricmc.loader.impl.launch.knot.KnotClient");
        if (!vanilla && !fabric) return null;
        String version = arg(cmd, "--version");
        return new Target(pid, version == null ? "?" : version, fabric ? "KnotClient" : "Main", path(spacedArg(cmd, "--gameDir")), fabric);
    }

    /**
     * A path argument that may contain spaces ("...profiles\Fabric 1.21.11"): everything up to the next " --",
     * with quotes dropped. (Cutting at the first space lost the end of such paths.)
     */
    private static String spacedArg(String cmd, String key) {
        int i = cmd.indexOf(key + " ");
        if (i < 0) return null;
        int start = i + key.length() + 1;
        String rest = cmd.substring(start);
        if (rest.startsWith("\"")) {
            int close = rest.indexOf('"', 1);
            return close > 0 ? rest.substring(1, close) : rest.substring(1);
        }
        int end = rest.indexOf(" --");
        String v = (end < 0 ? rest : rest.substring(0, end)).trim();
        return v.isEmpty() ? null : v;
    }

    private static String arg(String cmd, String key) {
        int i = cmd.indexOf(key + " ");
        if (i < 0) return null;
        int start = i + key.length() + 1;
        int end = cmd.indexOf(' ', start);
        String v = end < 0 ? cmd.substring(start) : cmd.substring(start, end);
        v = v.trim();
        return v.isEmpty() ? null : v;
    }

    private static Path path(String s) {
        return s == null ? null : Paths.get(s.replace("\"", ""));
    }

    private void startWatching() {
        Thread watcher = new Thread(() -> {
            while (true) {
                List<Target> found = detect();
                Target best = found.isEmpty() ? null : found.get(0);
                SwingUtilities.invokeLater(() -> applyFound(best));
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "dlc-watch");
        watcher.setDaemon(true);
        watcher.start();
    }

    private void applyFound(Target t) {
        boolean changed = (t == null) != (target == null)
                || (t != null && target != null && t.pid() != target.pid());
        target = t;
        card.set(t);
        if (busy) return;
        if (t == null) {
            pill.set("NIE ZNALEZIONO", UI.TEXT_DIM);
            injectBtn.setEnabled(false);
            if (changed) log("Nie widze zadnego Minecrafta - wlacz gre (Fabric 1.21.11) i poczekaj sekunde.");
        } else {
            pill.set("GRA WYKRYTA", UI.OK);
            injectBtn.setEnabled(true);
            if (changed) log("Znaleziono Minecraft " + t.version + " (" + (t.fabric() ? "Fabric" : "vanilla")
                    + "), PID " + t.pid() + ".");
        }
    }

    // ===================== wstrzykiwanie =====================

    private void inject() {
        Target t = target;
        if (t == null || busy) return;
        busy = true;
        injectBtn.setEnabled(false);
        pill.set("WSTRZYKIWANIE...", UI.ACCENT);
        injectBtn.repaint();
        log("--- INJECT ---");
        Thread work = new Thread(() -> {
            int state = 0;
            try {
                Path agent = extract(AGENT_RES, "agent.jar", "dlc-agent.jar");
                log("Agent: " + agent);
                Path client = newestClient();
                log("Klient: " + client + " (" + Math.max(1, Math.round(Files.size(client) / 1048576.0)) + " MB)");
                Path report = Files.createTempFile("globaldlc-inject", ".txt");
                Files.deleteIfExists(report);
                Attach.attach(t.pid(), agent, "report=" + report + ";jar=" + client);
                Map<String, String> r = readReport(report);
                state = report(r, t, client);
            } catch (Throwable e) {
                log("Blad: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                if (e instanceof ClassNotFoundException) log("Ten injector potrzebuje JDK (modul jdk.attach), nie samego JRE.");
            } finally {
                int done = state;
                SwingUtilities.invokeLater(() -> {
                    busy = false;
                    injectBtn.setEnabled(target != null);
                    if (done == 1) pill.set("DZIALA", UI.OK);
                    else if (done == 2) pill.set("ZRESTARTUJ GRE", UI.GOLD);
                    else pill.set("BLAD", UI.DANGER);
                });
            }
        }, "dlc-inject");
        work.setDaemon(true);
        work.start();
    }

    /**
     * Wypisuje raport agenta. 0 = blad, 1 = GlobalDLC dziala w grze, 2 = agent wszedl, ale hookow (mixinow) nie da
     * sie wniesc do juz wczytanych klas - mod idzie do mods/ tej instancji i zadziala po restarcie gry.
     */
    private int report(Map<String, String> r, Target t, Path client) {
        if (r.isEmpty()) {
            log("Agent nie zostawil raportu - gra prawdopodobnie odrzucila podlaczenie.");
            return 0;
        }
        r.forEach((k, v) -> log("  " + k + ": " + v));
        if (!"ok".equals(r.get("status"))) {
            log("Gra odpowiedziala bledem: " + r.getOrDefault("message", "?"));
            return 0;
        }
        String hooks = r.getOrDefault("hooks", "missing");
        if ("active".equals(hooks)) {
            log("GlobalDLC juz dziala w tej instancji - P otwiera ClickGUI.");
            return 1;
        }
        if ("activated".equals(hooks)) {
            log("WSTRZYKNIETO: warstwa 2 wstala w dzialajacej grze - P otwiera ClickGUI, HUD i moduly sa aktywne.");
            return 1;
        }
        // "missing" = w grze nie ma warstwy 1 (moda w mods/). Wrzuc go i wlacz tryb uspienia, zeby po
        // restarcie gra wstala uspiona i dalo sie wstrzyknac bez restartu.
        log("NIE WSTRZYKNIETO: w tej grze nie ma warstwy 1 GlobalDLC. Mixiny nakladaja sie tylko przy starcie gry,");
        log("wiec mod musi byc w mods/ zanim gra ruszy. Przygotowuje instancje:");
        installToMods(t, client);
        return 2;
    }

    /**
     * Przygotowuje instancje do wstrzykiwania: wrzuca moda do mods/ (jesli go nie ma) i wlacza tryb uspienia
     * (plik-flaga w config/). Po restarcie gra wstanie uspiona (warstwa 1), a przycisk INJECT obudzi klienta.
     */
    private void installToMods(Target t, Path client) {
        Path mods = t.mods();
        if (mods == null) {
            log("Nie znam folderu gry (brak --gameDir) - wrzuc " + client.getFileName() + " do mods/ recznie i zrestartuj gre.");
            return;
        }
        try {
            if (!t.modPresent()) {
                Files.createDirectories(mods);
                String name = client.getFileName().toString();
                if (!name.toLowerCase().startsWith("globaldlc")) name = "GlobalDLC.jar";
                Files.copy(client, mods.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                log("  + wrzucilem moda do " + mods);
            } else {
                log("  + mod juz jest w " + mods);
            }
            Path flag = t.injectFlag();
            if (flag != null) {
                Files.createDirectories(flag.getParent());
                Files.writeString(flag, "GlobalDLC: ten plik wlacza tryb uspienia - gra startuje uspiona i czeka na injector.\n");
                log("  + wlaczylem tryb uspienia (" + flag.getParent().getFileName() + "/" + flag.getFileName() + ")");
            }
            log("GOTOWE: zamknij gre, wlacz ja ponownie, a potem kliknij INJECT - klient wejdzie bez restartu.");
        } catch (IOException e) {
            log("Nie udalo sie przygotowac instancji w " + t.gameDir() + ": " + e.getMessage());
        }
    }

    private static Map<String, String> readReport(Path p) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        if (!Files.isRegularFile(p)) return m;
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            int i = line.indexOf('=');
            if (i > 0) m.put(line.substring(0, i), line.substring(i + 1));
        }
        return m;
    }

    /**
     * The GlobalDLC mod to inject - always the newest one, not the copy baked into this jar when it was built:
     * 1. GlobalDLC*.jar in the Modrinth profile (the app puts every build there, stamped with the licence),
     * 2. the newest build in build/libs (GombalBeta-*.jar, not -sources),
     * 3. only then the copy inside the injector.
     */
    private Path newestClient() throws IOException {
        String appdata = System.getenv("APPDATA");
        Path roaming = appdata != null ? Paths.get(appdata) : Paths.get(System.getProperty("user.home"), "AppData", "Roaming");
        Path modrinth = newestJar(roaming.resolve("ModrinthApp/profiles/Fabric 1.21.11/mods"), "globaldlc");
        if (modrinth != null) {
            log("Mod: najnowszy GlobalDLC z Modrinth (z licencją)");
            return modrinth;
        }
        Path root = baseDir().getParent();
        Path built = root == null ? null : newestJar(root.resolve("build").resolve("libs"), "gombalbeta");
        if (built != null) {
            log("Mod: najnowszy build z build/libs");
            return built;
        }
        log("Mod: kopia wbudowana w injector (nie znalazłem nowszego)");
        return extract(CLIENT_RES, "client.jar", "GlobalDLC-client.jar");
    }

    /** The newest .jar in a folder whose name starts with {@code prefix} (not a -sources jar), or null. */
    private static Path newestJar(Path folder, String prefix) {
        if (!Files.isDirectory(folder)) return null;
        try (var files = Files.list(folder)) {
            return files.filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.startsWith(prefix) && n.endsWith(".jar") && !n.contains("sources");
                    })
                    .max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified()))
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** Wyciaga zasob (agent / klienta) obok jara albo do katalogu tymczasowego. */
    static Path extract(String resource, String fallbackName, String tempName) throws IOException {
        Path beside = baseDir().resolve(fallbackName);
        if (Files.isRegularFile(beside)) return beside;
        byte[] data;
        try (InputStream in = GlobalDLCInjector.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("brak " + resource + " w jarze injectora");
            data = in.readAllBytes();
        }
        // The game keeps an attached agent's jar open until it exits, so a fixed name can't be overwritten on the
        // next INJECT. The name carries a checksum of the content: same build -> same file (reused), new build ->
        // new file next to it.
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        int dot = tempName.lastIndexOf('.');
        String name = (dot < 0 ? tempName : tempName.substring(0, dot)) + "-" + Long.toHexString(crc.getValue())
                + (dot < 0 ? "" : tempName.substring(dot));
        Path dir = Files.createDirectories(Paths.get(System.getProperty("java.io.tmpdir"), "globaldlc-inject"));
        Path out = dir.resolve(name);
        if (Files.isRegularFile(out) && Files.size(out) == data.length) return out;
        Files.write(out, data);
        return out;
    }

    static Path baseDir() {
        try {
            File f = new File(GlobalDLCInjector.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return f.isDirectory() ? f.toPath() : f.toPath().getParent();
        } catch (Exception e) {
            return Paths.get(System.getProperty("user.dir"));
        }
    }

    private void log(String line) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(line + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    /** Attach API przez refleksje: injector ma sie skompilowac takze na JRE bez modulu jdk.attach. */
    static final class Attach {
        static void attach(long pid, Path agentJar, String args) throws Exception {
            Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
            Method attach = vmClass.getMethod("attach", String.class);
            Object vm = attach.invoke(null, String.valueOf(pid));
            try {
                Method load = vmClass.getMethod("loadAgent", String.class, String.class);
                load.invoke(vm, agentJar.toAbsolutePath().toString(), args);
            } finally {
                try {
                    vmClass.getMethod("detach").invoke(vm);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Karta z informacja o wykrytej instancji (wiersze label / wartosc). */
    static class InstanceCard extends JComponent {
        private Target t;
        private final List<String[]> rows = new ArrayList<>();

        InstanceCard() {
            setOpaque(false);
            setPreferredSize(new Dimension(10, 138));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 138));
        }

        void set(Target t) {
            this.t = t;
            rows.clear();
            if (t == null) {
                rows.add(new String[]{"Minecraft", "nie uruchomiony"});
                rows.add(new String[]{"Instancja", "-"});
                rows.add(new String[]{"Klient w mods/", "-"});
            } else {
                rows.add(new String[]{"Minecraft", t.version() + (t.fabric() ? "   Fabric" : "   vanilla")});
                rows.add(new String[]{"Proces", "PID " + t.pid()});
                rows.add(new String[]{"Folder gry", t.gameDir() == null ? "-" : t.gameDir().toString()});
                rows.add(new String[]{"Klient w mods/", t.modPresent() ? "jest" : "brak"});
                Path flag = t.injectFlag();
                boolean asleep = flag != null && Files.exists(flag);
                rows.add(new String[]{"Tryb", t.modPresent() ? (asleep ? "uspiony - gotowy do inject" : "zwykly mod") : "brak klienta"});
            }
            setPreferredSize(new Dimension(10, 34 + rows.size() * 24));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 34 + rows.size() * 24));
            revalidate();
            repaint();
        }

        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            // no own slab: it sits on a liquid-glass panel now

            g2.setFont(new Font("Segoe UI", Font.BOLD, 14));
            g2.setColor(UI.TEXT);
            g2.drawString("Minecraft", 18, 26);

            int y = 52;
            for (String[] row : rows) {
                g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
                g2.setColor(UI.TEXT_DIM);
                g2.drawString(row[0], 18, y);
                g2.setColor(UI.TEXT);
                FontMetrics fm = g2.getFontMetrics();
                String v = row[1] == null ? "-" : row[1];
                while (fm.stringWidth(v) > w - 190 && v.length() > 6) v = "..." + v.substring(1);
                g2.drawString(v, w - 18 - fm.stringWidth(v), y);
                y += 24;
            }
            g2.dispose();
        }
    }
}
