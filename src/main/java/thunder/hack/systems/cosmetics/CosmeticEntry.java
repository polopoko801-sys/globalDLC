package thunder.hack.systems.cosmetics;

/** BK Client's catalog row. Resource paths are relative to {@code assets/gombal}; the animation may be absent. */
public record CosmeticEntry(String id, String name, CosmeticSlot slot, String model,
                            String texture, String animation, float scale, float offsetY, float offsetZ) {
}
