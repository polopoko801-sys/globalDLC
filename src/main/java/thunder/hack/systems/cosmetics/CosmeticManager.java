package thunder.hack.systems.cosmetics;

/** BK Client's cosmetic manager: one equipped entry per slot, shared by the wardrobe and the renderers. */
public final class CosmeticManager {
    private final CosmeticPreferences preferences;

    private CosmeticManager() {
        preferences = new CosmeticPreferences(CosmeticPreferences.defaultFile());
    }

    private static final class Holder {
        private static final CosmeticManager INSTANCE = new CosmeticManager();
    }

    public static CosmeticManager getInstance() {
        return Holder.INSTANCE;
    }

    public CosmeticEntry equipped(CosmeticSlot slot) {
        return preferences.equipped(slot);
    }

    public void equip(CosmeticEntry entry) {
        preferences.equip(entry);
    }

    public void unequip(CosmeticSlot slot) {
        preferences.unequip(slot);
    }

    public boolean isEquipped(CosmeticEntry entry) {
        CosmeticEntry current = entry == null ? null : equipped(entry.slot());
        return current != null && current.id().equals(entry.id());
    }

    public String persistenceError() {
        return preferences.persistenceError();
    }
}
