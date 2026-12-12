import javax.swing.*;
import java.awt.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;

/**
 * The BOT page: whether the Discord bot (discord-bot/GlobalDLC-Bot.jar, run by Start-Bot.bat) is running, and one
 * button that updates it - compile the new code first (if that fails the old bot keeps running), then stop the
 * bot, build the new jar and start it again hidden (Start-Bot-Hidden.vbs). Also restart / stop, and the bot's log.
 */
public final class BotPage extends JPanel {
    private final Consumer<String> say;
    private final JLabel status = new JLabel(" ");
    private final JLabel where = new JLabel(" ");
    private final JTextArea log = new JTextArea();
    private final UI.GlowButton update = new UI.GlowButton("AKTUALIZUJ BOTA", UI.ACCENT, UI.ACCENT2);
    private final UI.GhostButton restart = new UI.GhostButton("Uruchom ponownie");
    /** One switch for the bot: "WLACZ BOTA" while it is off, "WYLACZ BOTA" while it runs. */
    private final UI.GlowButton power = new UI.GlowButton("SPRAWDZAM...", UI.OK, new Color(34, 160, 90));
    /** Until the first status check is back the switch does not know which way it goes - it stays disabled. */
    private volatile boolean statusKnown;
    private final JCheckBox autostart = new JCheckBox("Włączaj bota z Windowsem");
    private volatile boolean running;
    private final UI.GhostButton showLog = new UI.GhostButton("Log bota");
    private volatile boolean busy;

    /** What the console tools (gradle, java) print in - Polish Windows: cp1250. */
    private static final Charset NATIVE = nativeCharset();

    public BotPage(Consumer<String> say) {
        this.say = say;
        setOpaque(false);
        setLayout(new BorderLayout(0, 12));

        UI.GlassPanel top = new UI.GlassPanel(20, 18);
        top.setLayout(new BorderLayout(14, 0));
        top.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        info.add(caption("BOT DISCORD"));
        info.add(Box.createRigidArea(new Dimension(0, 6)));
        status.setFont(new Font("Segoe UI", Font.BOLD, 16));
        status.setForeground(UI.TEXT_DIM);
        info.add(status);
        info.add(Box.createRigidArea(new Dimension(0, 4)));
        where.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        where.setForeground(UI.TEXT_DIM);
        info.add(where);
        info.add(Box.createRigidArea(new Dimension(0, 6)));
        // start the bot with Windows: a tiny launcher in the user's Startup folder that runs Start-Bot-Hidden.vbs
        autostart.setOpaque(false);
        autostart.setForeground(UI.TEXT);
        autostart.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        autostart.setFocusPainted(false);
        autostart.setSelected(Files.isRegularFile(startupLauncher()));
        autostart.addActionListener(e -> setAutostart(autostart.isSelected()));
        info.add(autostart);
        info.add(Box.createRigidArea(new Dimension(0, 8)));
        // the on / off switch where it is always seen: under the status, not at the end of a button row that
        // ran off the right edge of the window
        power.setAlignmentX(Component.LEFT_ALIGNMENT);
        power.setMaximumSize(new Dimension(200, 42));
        info.add(power);
        top.add(info, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        update.setPreferredSize(new Dimension(180, 42));
        restart.setPreferredSize(new Dimension(150, 42));
        power.setPreferredSize(new Dimension(170, 42));
        power.setEnabled(false); // until the first status check says which way the switch goes
        showLog.setPreferredSize(new Dimension(100, 42));
        update.addActionListener(e -> run("Aktualizacja bota", this::doUpdate));
        restart.addActionListener(e -> run("Restart bota", () -> {
            stopBot();
            startBot();
        }));
        power.addActionListener(e -> {
            // the switch flips as soon as the action is done - not a status check (seconds of PowerShell) later
            if (running) {
                power.setText("WYŁĄCZAM...");
                run("Wyłączanie bota", () -> {
                    stopBot();
                    showRunning(botPid());
                });
            } else {
                power.setText("WŁĄCZAM...");
                run("Włączanie bota", () -> {
                    startBot();
                    showRunning(botPid());
                });
            }
        });
        showLog.addActionListener(e -> showBotLog());
        buttons.add(showLog);
        buttons.add(restart);
        buttons.add(update);
        JPanel bwrap = new JPanel(new GridBagLayout());
        bwrap.setOpaque(false);
        bwrap.add(buttons);
        top.add(bwrap, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        UI.GlassPanel body = new UI.GlassPanel(20, 18);
        body.setLayout(new BorderLayout(0, 8));
        body.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        body.add(caption("PRZEBIEG"), BorderLayout.NORTH);
        log.setEditable(false);
        log.setFont(new Font("Consolas", Font.PLAIN, 12));
        log.setForeground(UI.TEXT);
        log.setBackground(new Color(20, 18, 28));
        log.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        log.setText("Kliknij AKTUALIZUJ BOTA - aplikacja skompiluje nowy kod bota, zatrzyma starego,\n"
                + "zbuduje GlobalDLC-Bot.jar i uruchomi go ponownie (w tle, bez okna).\n"
                + "Jak kompilacja się nie uda, stary bot dalej działa.\n");
        JScrollPane sp = new JScrollPane(log);
        sp.setBorder(BorderFactory.createLineBorder(new Color(150, 120, 210, 70)));
        StatusPage.styleScroll(sp);
        body.add(sp, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);

        File dir = botDir();
        where.setText(dir == null ? "Nie znaleziono folderu discord-bot" : dir.getAbsolutePath());
        refresh();
        // the status line follows the bot on its own
        Timer t = new Timer(15000, e -> { if (isShowing()) refresh(); });
        t.start();
    }

    /** The launcher in the Windows Startup folder ("Uruchamianie"). */
    private static java.nio.file.Path startupLauncher() {
        String appdata = System.getenv("APPDATA");
        java.nio.file.Path base = appdata != null ? java.nio.file.Paths.get(appdata) : java.nio.file.Paths.get(System.getProperty("user.home"), "AppData", "Roaming");
        return base.resolve("Microsoft").resolve("Windows").resolve("Start Menu").resolve("Programs").resolve("Startup").resolve("GlobalDLC Bot.vbs");
    }

    private void setAutostart(boolean on) {
        try {
            java.nio.file.Path launcher = startupLauncher();
            if (on) {
                File dir = botDir();
                if (dir == null) throw new Exception("nie znaleziono folderu discord-bot");
                File vbs = new File(dir, "Start-Bot-Hidden.vbs");
                // runs the bot's own hidden launcher, from its folder
                String script = "Set sh = CreateObject(\"WScript.Shell\")\r\n"
                        + "sh.CurrentDirectory = \"" + dir.getAbsolutePath() + "\"\r\n"
                        + "sh.Run \"wscript.exe \"\"" + vbs.getAbsolutePath() + "\"\"\", 0, False\r\n";
                Files.createDirectories(launcher.getParent());
                Files.writeString(launcher, script, Charset.forName("windows-1250")); // VBScript reads the ANSI code page
                say.accept("Bot będzie się włączał razem z Windowsem.");
            } else {
                Files.deleteIfExists(launcher);
                say.accept("Bot nie będzie się już włączał z Windowsem.");
            }
        } catch (Exception ex) {
            autostart.setSelected(!on);
            say.accept("Nie udało się zmienić autostartu: " + ex.getMessage());
        }
    }

    /** Shows the bot as running (its PID) or off - the switch's label follows: WYLACZ BOTA / WLACZ BOTA. */
    private void showRunning(String pid) {
        SwingUtilities.invokeLater(() -> {
            running = pid != null;
            statusKnown = true;
            power.setText(running ? "WYŁĄCZ BOTA" : "WŁĄCZ BOTA");
            if (running) {
                status.setText("●  Działa  (PID " + pid + ")");
                status.setForeground(UI.OK);
            } else {
                status.setText("●  Wyłączony");
                status.setForeground(UI.DANGER);
            }
        });
    }

    /** Re-reads whether the bot runs (off the Swing thread - it asks PowerShell). */
    public void refresh() {
        new Thread(() -> {
            String pid = botPid();
            if (busy) return; // an action is running - it reports the state itself when it is done
            SwingUtilities.invokeLater(() -> {
                running = pid != null;
                statusKnown = true;
                power.setText(running ? "WYŁĄCZ BOTA" : "WŁĄCZ BOTA");
                if (!busy) power.setEnabled(true);
                if (pid != null) {
                    status.setText("●  Działa  (PID " + pid + ")");
                    status.setForeground(UI.OK);
                } else {
                    status.setText("●  Wyłączony");
                    status.setForeground(UI.DANGER);
                }
            });
        }, "bot-status").start();
    }

    private interface Step {
        void run() throws Exception;
    }

    private void run(String what, Step step) {
        if (busy) return;
        if (botDir() == null) {
            append("Nie znaleziono folderu discord-bot (obok folderu injector).");
            return;
        }
        busy = true;
        setButtons(false);
        log.setText("");
        append("== " + what + " ==");
        new Thread(() -> {
            boolean ok = true;
            try {
                step.run();
            } catch (Exception ex) {
                ok = false;
                append("BŁĄD: " + ex.getMessage());
            }
            boolean done = ok;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                setButtons(true);
                say.accept(done ? what + " - gotowe" : what + " - nie udało się (zobacz zakładkę BOT)");
            });
            refresh();
        }, "bot-action").start();
    }

    private void setButtons(boolean on) {
        update.setEnabled(on);
        restart.setEnabled(on);
        power.setEnabled(on && statusKnown);
    }

    private void doUpdate() throws Exception {
        File dir = botDir();
        File gradlew = new File(dir.getParentFile(), "gradlew.bat");
        if (!gradlew.isFile()) throw new Exception("brak " + gradlew.getAbsolutePath());
        append("1/4  Kompilacja nowego kodu...");
        if (exec(dir, "cmd", "/c", gradlew.getAbsolutePath(), "-p", dir.getAbsolutePath(), "compileJava", "-q") != 0)
            throw new Exception("kompilacja się nie udała - stary bot dalej działa");
        append("2/4  Zatrzymuję starego bota...");
        stopBot();
        append("3/4  Buduję GlobalDLC-Bot.jar...");
        if (exec(dir, "cmd", "/c", gradlew.getAbsolutePath(), "-p", dir.getAbsolutePath(), "botJar", "-q") != 0) {
            append("Budowanie się nie udało - uruchamiam poprzednią wersję.");
            startBot();
            throw new Exception("budowanie jara się nie udało");
        }
        append("4/4  Uruchamiam nowego bota...");
        startBot();
        append("Gotowe - bot zaktualizowany.");
    }

    private void stopBot() throws Exception {
        // Start-Bot.bat's loop first, or it brings the old bot straight back; $PID: not this PowerShell itself
        powershellHidden(
                "Get-CimInstance Win32_Process | Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -match 'Start-Bot\\.bat|GlobalDLC-Bot\\.jar' } "
                        + "| Sort-Object { $_.Name -notlike 'cmd*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }");
        for (int i = 0; i < 20 && botPid() != null; i++) Thread.sleep(250);
        append(botPid() == null ? "Bot zatrzymany." : "Bot dalej działa - nie udało się go zatrzymać.");
        Thread.sleep(800); // Windows lets go of the jar file
    }

    private void startBot() throws Exception {
        // never a second copy: two bots answer every command twice
        String already = botPid();
        if (already != null) {
            append("Bot już działa (PID " + already + ") - nie uruchamiam drugiego.");
            return;
        }
        File dir = botDir();
        File vbs = new File(dir, "Start-Bot-Hidden.vbs");
        if (vbs.isFile()) new ProcessBuilder("wscript.exe", vbs.getAbsolutePath()).directory(dir).start();
        else new ProcessBuilder("cmd", "/c", "start", "\"GlobalDLC Bot\"", "/min", "Start-Bot.bat").directory(dir).start();
        for (int i = 0; i < 40 && botPid() == null; i++) Thread.sleep(250);
        if (botPid() == null) {
            append("Bot się nie uruchomił - zobacz Log bota.");
            return;
        }
        append("Bot uruchomiony, łączy się z Discordem...");
        // wait for "[Bot] Działa jako ..." in bot.log
        File logFile = new File(dir, "bot.log");
        long from = logFile.length();
        for (int i = 0; i < 60; i++) {
            Thread.sleep(500);
            String tail = readFrom(logFile, from);
            for (String line : tail.split("\\R"))
                if (line.startsWith("[Bot]")) append("   " + line);
            if (tail.contains("Komendy zarejestrowane") || tail.contains("Nie udało się zarejestrować")) return;
            if (botPid() == null) {
                append("Bot się wyłączył zaraz po starcie - zobacz Log bota.");
                return;
            }
        }
    }

    private void showBotLog() {
        File dir = botDir();
        if (dir == null) return;
        File f = new File(dir, "bot.log");
        if (!f.isFile()) {
            log.setText("Brak bot.log");
            return;
        }
        String all = readFrom(f, Math.max(0, f.length() - 20000));
        log.setText(all);
        log.setCaretPosition(log.getDocument().getLength());
    }

    private static String readFrom(File f, long from) {
        try (var raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            if (from >= len) return "";
            raf.seek(from);
            byte[] b = new byte[(int) Math.min(len - from, 200_000)];
            raf.readFully(b);
            return new String(b, NATIVE);
        } catch (Exception e) {
            return "";
        }
    }

    /** Runs a command, its output into the page; returns the exit code. */
    private int exec(File dir, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), NATIVE))) {
            String line;
            while ((line = r.readLine()) != null) {
                // gradle / JDK chatter that is not a problem
                if (line.isBlank() || line.startsWith("WARNING:") || line.startsWith("Note:")) continue;
                append("   " + line);
            }
        }
        return p.waitFor();
    }

    /**
     * Runs a PowerShell script with no window and returns what it printed.
     *
     * <p>A console program started straight from this (GUI) app opens a console window for a moment - that was the
     * flash every 15 seconds. Here wscript starts cmd with window style 0 (hidden), and cmd runs PowerShell with its
     * output sent to a file. Nothing is shown.
     */
    static String powershellHidden(String script) throws Exception {
        java.nio.file.Path ps1 = java.nio.file.Files.createTempFile("gdlc-bot-", ".ps1");
        java.nio.file.Path out = java.nio.file.Files.createTempFile("gdlc-bot-", ".txt");
        java.nio.file.Path vbs = java.nio.file.Files.createTempFile("gdlc-bot-", ".vbs");
        try {
            java.nio.file.Files.writeString(ps1, script, java.nio.charset.StandardCharsets.UTF_8);
            String cmd = "cmd /c powershell -NoProfile -ExecutionPolicy Bypass -File \"" + ps1 + "\" > \"" + out + "\" 2>&1";
            // inside a VBS string literal every quote is doubled
            java.nio.file.Files.writeString(vbs,
                    "CreateObject(\"WScript.Shell\").Run \"" + cmd.replace("\"", "\"\"") + "\", 0, True\r\n");
            new ProcessBuilder("wscript.exe", "//B", "//Nologo", vbs.toString()).start().waitFor();
            return java.nio.file.Files.readString(out, java.nio.charset.Charset.defaultCharset());
        } finally {
            java.nio.file.Files.deleteIfExists(ps1);
            java.nio.file.Files.deleteIfExists(out);
            java.nio.file.Files.deleteIfExists(vbs);
        }
    }

    /** The PID of the running bot (java ... GlobalDLC-Bot.jar), or null. */
    private static String botPid() {
        try {
            String out = powershellHidden(
                    "(Get-CimInstance Win32_Process -Filter \"Name like 'java%'\" | Where-Object { $_.CommandLine -match 'GlobalDLC-Bot\\.jar' } | Select-Object -First 1).ProcessId");
            // the first number it prints (it may add blank lines around it)
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b(\\d+)\\b").matcher(out);
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** discord-bot next to the injector folder: found from this jar's place, else from the working folder. */
    static File botDir() {
        List<File> tries = new java.util.ArrayList<>();
        try {
            File here = new File(BotPage.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            File injector = here.getParentFile(); // GlobalDLCApp.jar -> injector, or out/ -> injector
            tries.add(new File(injector.getParentFile(), "discord-bot"));
        } catch (Exception ignored) {
        }
        tries.add(new File("../discord-bot"));
        tries.add(new File("discord-bot"));
        for (File f : tries)
            if (new File(f, "build.gradle").isFile()) {
                try {
                    return f.getCanonicalFile();
                } catch (Exception e) {
                    return f.getAbsoluteFile();
                }
            }
        return null;
    }

    private void append(String line) {
        SwingUtilities.invokeLater(() -> {
            log.append(line + "\n");
            log.setCaretPosition(log.getDocument().getLength());
        });
    }

    private static Charset nativeCharset() {
        try {
            String n = System.getProperty("native.encoding");
            if (n != null) return Charset.forName(n);
        } catch (Exception ignored) {
        }
        return Charset.defaultCharset();
    }

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        l.setFont(UI.tracked(new Font("Segoe UI", Font.BOLD, 11), 0.14f));
        l.setForeground(UI.TEXT_DIM);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }
}
