package thunder.hack.market.setting;

import java.util.List;

/**
 * Kontener ustawień przeniesionych z BK. Nasz {@code Module} ma własną listę ustawień
 * ({@code getSettings()} zwraca {@code Setting<?>}), więc rynek trzyma swoje ustawienia w osobnej
 * liście pod inną nazwą i nie koliduje z mechanizmem GUI klienta.
 */
public interface SettingsContainer {
   List<Setting> getMarketSettingsList();
}
