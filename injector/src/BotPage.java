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
    private final UI.GhostButton stop = new UI.GhostButton("Zatrzymaj");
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
        top.add(info, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        update.setPreferredSize(new Dimension(190, 42));
        restart.setPreferredSize(new Dimension(160, 42));
        stop.setPreferredSize(new Dimension(110, 42));
        showLog.setPreferredSize(new Dimension(100, 42));
        update.addActionListener(e -> run("Aktualizacja bota", this::doUpdate));
        restart.addActionListener(e -> run("Restart bota", () -> {
            stopBot();
            startBot();
        }));
        stop.addActionListener(e -> run("Zatrzymanie bota", this::stopBot));
        showLog.addActionListener(e -> showBotLog());
        buttons.add(showLog);
        buttons.add(stop);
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
        sp.setBorder(BorderFactory.createLineBorder(UI.BORDER));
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

    /** Re-reads whether the bot runs (off the Swing thread - it asks PowerShell). */
    public void refresh() {
        new Thread(() -> {
            String pid = botPid();
            SwingUtilities.invokeLater(() -> {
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
        stop.setEnabled(on);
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
        exec(botDir(), "powershell", "-NoProfile", "-Command",
                "Get-CimInstance Win32_Process | Where-Object { $_.ProcessId -ne $PID -and $_.CommandLine -match 'Start-Bot\\.bat|GlobalDLC-Bot\\.jar' } "
                        + "| Sort-Object { $_.Name -notlike 'cmd*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }");
        for (int i = 0; i < 20 && botPid() != null; i++) Thread.sleep(250);
        append(botPid() == null ? "Bot zatrzymany." : "Bot dalej działa - nie udało się go zatrzymać.");
        Thread.sleep(800); // Windows lets go of the jar file
    }

    private void startBot() throws Exception {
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

    /** The PID of the running bot (java ... GlobalDLC-Bot.jar), or null. */
    private static String botPid() {
        try {
            Process p = new ProcessBuilder("powershell", "-NoProfile", "-Command",
                    "(Get-CimInstance Win32_Process -Filter \"Name like 'java%'\" | Where-Object { $_.CommandLine -match 'GlobalDLC-Bot\\.jar' } | Select-Object -First 1).ProcessId")
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor();
            return out.matches("\\d+") ? out : null;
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
