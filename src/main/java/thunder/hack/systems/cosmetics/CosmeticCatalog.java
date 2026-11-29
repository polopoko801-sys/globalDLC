package thunder.hack.systems.cosmetics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * BK Client's cosmetic catalog, ported 1:1 - the same {@code catalog.json}, the same validation, the same
 * per-slot lists. The only change is the resource namespace: {@code assets/gombal} instead of
 * {@code assets/bkclient}.
 *
 * <p>Parsed by hand: record accessors are renamed by the obfuscator, so Gson cannot bind a record. Every row is
 * checked before it is accepted - a malformed entry is a crash in the wardrobe, and a catalog is not worth that.
 */
public final class CosmeticCatalog {
    private static final Map<CosmeticSlot, List<CosmeticEntry>> ENTRIES = load();

    private CosmeticCatalog() {
    }

    public static List<CosmeticEntry> entries(CosmeticSlot slot) {
        return ENTRIES.getOrDefault(slot, List.of());
    }

    public static CosmeticEntry find(CosmeticSlot slot, String id) {
        if (id == null || slot == null) return null;
        for (CosmeticEntry entry : entries(slot)) if (entry.id().equals(id)) return entry;
        return null;
    }

    private static Map<CosmeticSlot, List<CosmeticEntry>> load() {
        Map<CosmeticSlot, List<CosmeticEntry>> result = new EnumMap<>(CosmeticSlot.class);
        for (CosmeticSlot slot : CosmeticSlot.values()) result.put(slot, new ArrayList<>());
        try (InputStreamReader reader = new InputStreamReader(
                CosmeticCatalog.class.getResourceAsStream("/assets/gombal/cosmetics/catalog.json"),
                StandardCharsets.UTF_8)) {
            JsonElement root = JsonParser.parseReader(reader);
            HashSet<String> ids = new HashSet<>();
            for (JsonElement element : root.getAsJsonArray()) {
                CosmeticEntry entry = parse(element.getAsJsonObject());
                if (entry.slot() == null || entry.id() == null || !entry.id().matches("[a-z0-9_]+")
                        || entry.name() == null || entry.name().isBlank()
                        || !Float.isFinite(entry.scale()) || entry.scale() <= 0
                        || !Float.isFinite(entry.offsetY()) || !Float.isFinite(entry.offsetZ())
                        || !validPath(entry.model()) || !validPath(entry.texture())
                        || (entry.animation() != null && !validPath(entry.animation()))
                        || !ids.add(entry.slot() + ":" + entry.id()))
                    throw new IllegalArgumentException("Invalid cosmetic catalog entry");
                result.get(entry.slot()).add(entry);
            }
        } catch (Exception failure) {
            System.err.println("[Cosmetics] Cannot load catalog: " + failure);
            for (CosmeticSlot slot : CosmeticSlot.values()) result.get(slot).clear();
        }
        result.replaceAll((slot, list) -> List.copyOf(list));
        return Collections.unmodifiableMap(result);
    }

    private static CosmeticEntry parse(JsonObject json) {
        return new CosmeticEntry(text(json, "id"), text(json, "name"), slot(text(json, "slot")),
                text(json, "model"), text(json, "texture"), text(json, "animation"),
                number(json, "scale", 1f), number(json, "offsetY", 0f), number(json, "offsetZ", 0f));
    }

    private static String text(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static float number(JsonObject json, String key, float fallback) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? fallback : value.getAsFloat();
    }

    private static CosmeticSlot slot(String name) {
        if (name == null) return null;
        for (CosmeticSlot slot : CosmeticSlot.values()) if (slot.name().equals(name)) return slot;
        return null;
    }

    private static boolean validPath(String path) {
        return path != null && path.startsWith("cosmetics/") && !path.contains("..")
                && path.matches("[a-z0-9_./-]+");
    }
}
