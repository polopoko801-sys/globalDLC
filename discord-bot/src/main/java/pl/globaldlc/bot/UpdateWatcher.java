package pl.globaldlc.bot;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * The bot updates itself: every 30 s it looks at its own sources (discord-bot/src and build.gradle). When something
 * newer than what it started with has been saved - and nothing changed for 20 s, so it never restarts in the middle
 * of an edit - it compiles the new code first. Only if that compiles does it exit with code 10; Start-Bot.bat then
 * builds GlobalDLC-Bot.jar and starts the new version straight away. Code that does not compile is reported in
 * bot.log and the running bot stays up (it is tried again after the next change).
 */
public final class UpdateWatcher {
    public static final int UPDATE_EXIT_CODE = 10;
    private static final long QUIET_MS = 20_000;

    private final Path botDir;
    private long baseline;

    private UpdateWatcher(Path botDir) {
        this.botDir = botDir;
        this.baseline = newestSource();
    }

    /** Starts watching, from the bot's folder (the working directory Start-Bot.bat runs it in). */
    public static void start() {
        Path dir = Path.of("").toAbsolutePath();
        if (!Files.isDirectory(dir.resolve("src")) || !Files.isRegularFile(dir.getParent().resolve("gradlew.bat"))) {
            System.out.println("[Bot] Auto-aktualizacja wyłączona (brak src/ albo gradlew.bat obok)");
            return;
        }
        UpdateWatcher w = new UpdateWatcher(dir);
        Thread t = new Thread(w::loop, "bot-update-watcher");
        t.setDaemon(true);
        t.start();
        System.out.println("[Bot] Auto-aktualizacja włączona - bot sam się przebuduje po zmianie kodu");
    }

    private void loop() {
        while (true) {
            try {
                Thread.sleep(30_000);
                long newest = newestSource();
                if (newest <= baseline || System.currentTimeMillis() - newest < QUIET_MS) continue;
                System.out.println("[Bot] Nowy kod bota - sprawdzam, czy się kompiluje...");
                if (compiles()) {
                    System.out.println("[Bot] Kompiluje się - restart z nową wersją");
                    System.out.flush();
                    Runtime.getRuntime().halt(UPDATE_EXIT_CODE);
                }
                System.err.println("[Bot] Nowy kod się nie kompiluje - zostaje poprzednia wersja (szczegóły wyżej)");
                baseline = newest;
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                System.err.println("[Bot] Auto-aktualizacja: " + e);
            }
        }
    }

    private boolean compiles() throws IOException, InterruptedException {
        File gradlew = botDir.getParent().resolve("gradlew.bat").toFile();
        Process p = new ProcessBuilder("cmd", "/c", gradlew.getAbsolutePath(), "-p", botDir.toString(), "compileJava", "-q", "--console=plain")
                .directory(botDir.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        if (!p.waitFor(5, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            return false;
        }
        return p.exitValue() == 0;
    }

    private long newestSource() {
        long newest = 0;
        try (Stream<Path> files = Files.walk(botDir.resolve("src"))) {
            for (Path p : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator)
                newest = Math.max(newest, p.toFile().lastModified());
        } catch (IOException ignored) {
        }
        return Math.max(newest, botDir.resolve("build.gradle").toFile().lastModified());
    }
}
