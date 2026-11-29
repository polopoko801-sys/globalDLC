package thunder.hack.systems.cosmetics;

import thunder.hack.core.manager.client.ConfigManager;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Properties;

/**
 * BK Client's local cosmetic selections, ported 1:1 in behaviour: one id per slot, saved next to the client's
 * other files, restored on start, and never mixed into a module config - cosmetics are yours, not the
 * module's.
 *
 * <p>Stored as a plain properties file instead of BK's {@code SafeJsonFile}: the same three lines of data, and
 * one less thing that can fail to parse.
 */
public final class CosmeticPreferences {
    private final Path file;
    private final EnumMap<CosmeticSlot, CosmeticEntry> equipped = new EnumMap<>(CosmeticSlot.class);
    private String persistenceError;

    public CosmeticPreferences(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        Properties saved = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            saved.load(in);
            for (CosmeticSlot slot : CosmeticSlot.values()) {
                String id = saved.getProperty(slot.name());
                if (id == null) continue;
                CosmeticEntry entry = CosmeticCatalog.find(slot, id);
                if (entry != null) equipped.put(slot, entry);
            }
        } catch (Exception failure) {
            report(failure);
        }
    }

    public synchronized CosmeticEntry equipped(CosmeticSlot slot) {
        return equipped.get(slot);
    }

    public synchronized String persistenceError() {
        return persistenceError;
    }

    public synchronized void equip(CosmeticEntry entry) {
        if (entry == null) return;
        CosmeticEntry canonical = CosmeticCatalog.find(entry.slot(), entry.id());
        if (canonical == null) throw new IllegalArgumentException("Unknown cosmetic");
        if (equipped.put(entry.slot(), canonical) != canonical) save();
    }

    public synchronized void unequip(CosmeticSlot slot) {
        if (equipped.remove(slot) != null) save();
    }

    private void save() {
        Properties saved = new Properties();
        saved.setProperty("version", "1");
        equipped.forEach((slot, entry) -> saved.setProperty(slot.name(), entry.id()));
        try {
            Files.createDirectories(file.getParent());
            try (OutputStream out = Files.newOutputStream(file)) {
                saved.store(out, "GlobalDLC cosmetics");
            }
            persistenceError = null;
        } catch (Exception failure) {
            report(failure);
        }
    }

    private void report(Exception failure) {
        persistenceError = "Could not save or restore cosmetics";
        System.err.println("[Cosmetics] " + persistenceError + ": " + failure);
    }

    /** Where the equipped set lives unless a caller passes its own path. */
    public static Path defaultFile() {
        return ConfigManager.MAIN_FOLDER.toPath().resolve("cosmetics.properties");
    }
}
