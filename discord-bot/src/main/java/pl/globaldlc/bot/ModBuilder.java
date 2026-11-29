package pl.globaldlc.bot;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

/**
 * Makes the mod for one licence, exactly like the GlobalDLC panel's "stamp": the built client plus {@code uid.txt}
 * (UID, status, rank) and {@code gombal_app_address.txt} (where the panel's server is). The mod is ~50 MB - more than
 * Discord lets a bot upload - so it is saved as {@code data/downloads/<random token>.jar} and handed out as a link
 * the panel's server answers ({@code <public address>/dl/<token>/GlobalDLC.jar}). Links older than 7 days are deleted.
 */
public final class ModBuilder {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final long KEEP_MS = 7L * 86_400_000L;

    private final Path dataDir, projectRoot;

    public ModBuilder(Path dataDir) {
        this.dataDir = dataDir;
        // data dir is <project>/injector/data
        Path p = dataDir.toAbsolutePath().getParent();
        this.projectRoot = p == null ? dataDir : p.getParent() == null ? p : p.getParent();
    }

    /** The built client: the newest GombalBeta-*.jar from build/libs (not -sources), else injector/out/client.jar. */
    public Path clientJar() throws IOException {
        Path libs = projectRoot.resolve("build").resolve("libs");
        if (Files.isDirectory(libs)) {
            try (Stream<Path> s = Files.list(libs)) {
                Optional<Path> newest = s.filter(p -> {
                            String n = p.getFileName().toString();
                            return n.endsWith(".jar") && !n.contains("sources") && (n.startsWith("GombalBeta-") || n.startsWith("thunderhack-"));
                        })
                        .max(Comparator.comparingLong(p -> p.toFile().lastModified()));
                if (newest.isPresent()) return newest.get();
            }
        }
        Path packed = projectRoot.resolve("injector").resolve("out").resolve("client.jar");
        if (Files.isRegularFile(packed)) return packed;
        throw new IOException("nie znalazłem zbudowanego klienta (build/libs albo injector/out/client.jar)");
    }

    String publicAddress() {
        try {
            String s = Files.readString(dataDir.resolve("public-address.txt")).trim();
            if (!s.isEmpty()) return s;
        } catch (IOException ignored) {
        }
        return "http://127.0.0.1:7332";
    }

    /** Builds the jar for this UID and returns its download link. */
    public synchronized String build(String uid, String rank, boolean banned) throws IOException {
        return buildWithFile(uid, rank, banned).link();
    }

    /** The built jar on disk and its download link - /download attaches the file itself when Discord allows it. */
    public record Built(Path file, String link) {
    }

    public synchronized Built buildWithFile(String uid, String rank, boolean banned) throws IOException {
        Path dir = dataDir.resolve("downloads");
        Files.createDirectories(dir);
        cleanup(dir);
        String token = token();
        Path out = dir.resolve(token + ".jar");
        byte[] licence = (uid + "\n" + (banned ? "banned" : "active") + "\n" + rank + "\n").getBytes(StandardCharsets.UTF_8);
        String address = publicAddress();
        Path tmp = dir.resolve(token + ".jar.tmp");
        try (JarFile source = new JarFile(clientJar().toFile());
             JarOutputStream jar = new JarOutputStream(Files.newOutputStream(tmp))) {
            Enumeration<JarEntry> entries = source.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.equals("uid.txt") || name.equals("uid_avatar.png") || name.equals("gombal_app_address.txt")) continue;
                jar.putNextEntry(new JarEntry(name));
                if (!entry.isDirectory())
                    try (InputStream in = source.getInputStream(entry)) {
                        in.transferTo(jar);
                    }
                jar.closeEntry();
            }
            jar.putNextEntry(new JarEntry("uid.txt"));
            jar.write(licence);
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("gombal_app_address.txt"));
            jar.write(address.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        Files.move(tmp, out);
        // the link goes through the bot's own tunnel (reachable from anywhere); the panel's address only as a fallback
        String base = DownloadServer.awaitPublicUrl(20_000);
        return new Built(out, (base != null ? base : address) + "/dl/" + token + "/GlobalDLC.jar");
    }

    private static String token() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return sb.toString();
    }

    private static void cleanup(Path dir) {
        long now = System.currentTimeMillis();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> now - p.toFile().lastModified() > KEEP_MS).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
