package pl.globaldlc.bot;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** bot.properties, next to the jar (see bot.properties.example). */
public record Config(String token, long guildId, long staffRoleId, long ticketCategoryId, long logChannelId, Path dataDir) {

    public static Config load(Path file) throws IOException {
        if (!Files.isRegularFile(file))
            throw new IOException("Brak pliku " + file.toAbsolutePath() + " - skopiuj bot.properties.example jako bot.properties i uzupelnij.");
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        String token = p.getProperty("token", "").trim();
        if (token.isEmpty() || token.startsWith("WKLEJ"))
            throw new IOException("Wpisz token bota w " + file.toAbsolutePath());
        Path base = file.toAbsolutePath().getParent();
        Path data = base.resolve(p.getProperty("dataDir", "../injector/data").trim()).normalize();
        return new Config(token, id(p, "guildId"), id(p, "staffRoleId"), id(p, "ticketCategoryId"), id(p, "logChannelId"), data);
    }

    private static long id(Properties p, String key) throws IOException {
        String v = p.getProperty(key, "0").trim();
        try {
            long id = Long.parseLong(v);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException e) {
            throw new IOException("Ustaw " + key + " w bot.properties (ID z Discorda, tryb dewelopera -> Kopiuj ID).");
        }
    }
}
