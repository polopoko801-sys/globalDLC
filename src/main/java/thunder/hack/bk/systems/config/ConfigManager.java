package thunder.hack.bk.systems.config;

/** BK's ConfigManager, as far as AutoMarket uses it: name sanitising; there is no global autosave config here. */
public final class ConfigManager {
    public interface AutoSave {
        void save();
    }

    public AutoSave getAutoSaveConfig() {
        return null;
    }

    public static String sanitizeConfigName(String value) {
        return sanitizeConfigName(value, "imported_config");
    }

    public static String sanitizeConfigName(String value, String fallback) {
        String source = value;
        if (source == null || source.isBlank()) source = fallback;
        if (source == null || source.isBlank()) source = "imported_config";
        String sanitized = source.trim()
                .replaceAll("\\s+", "_")
                .replaceAll("[^a-zA-Z0-9_-]", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");
        return sanitized.isBlank() ? "imported_config" : sanitized;
    }

    public static String sanitizeProfileName(String value) {
        return sanitizeConfigName(value, "default");
    }
}
