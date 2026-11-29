package thunder.hack.market.config;

/** Nazwy profili: te same reguły sanityzacji, co w config managerze BK. */
public final class ConfigManager {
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

    private ConfigManager() {
    }
}
