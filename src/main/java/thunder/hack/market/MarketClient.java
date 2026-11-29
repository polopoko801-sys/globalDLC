package thunder.hack.market;

import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.misc.AutoMarket;
import thunder.hack.market.notify.NotificationManager;

/**
 * Punkt zaczepienia przeniesionego z BK AutoMarket-u. W oryginale wszystko wisiało na klasie głównej
 * klienta (MarketClient); tutaj jest mały fasadowy obiekt, który podaje to samo API, ale sięga do
 * naszych managerów - dzięki temu kod rynku nie musi wiedzieć, w jakim kliencie działa.
 */
public final class MarketClient {
    public static final String MOD_ID = "gombal";
    public static final Logger LOGGER = LoggerFactory.getLogger("GlobalDLC/AutoMarket");

    private static final MarketClient INSTANCE = new MarketClient();
    private final NotificationManager notificationManager = new NotificationManager();

    public static MarketClient getInstance() {
        return INSTANCE;
    }

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    public NotificationManager getNotificationManager() {
        return notificationManager;
    }

    /** Panic mode wyłącza zapis configów; nasz klient nie ma trybu panic, więc zapis jest zawsze dozwolony. */
    public boolean isPanic() {
        return false;
    }

    public ModuleLookup getModuleManager() {
        return ModuleLookup.INSTANCE;
    }

    /** BK-owy config manager zapisywał tu profil przy zmianie ustawień; nasz config zapisuje AutoMarket sam. */
    public AutoSave getConfigManager() {
        return AutoSave.INSTANCE;
    }

    /** Zdarzenia BK rozsyła nasz moduł; ten obiekt tylko przyjmuje subskrypcje. */
    public EventManager getEventManager() {
        return EventManager.INSTANCE;
    }

    public AutoMarket autoMarket() {
        return ModuleManager.autoMarket;
    }

    public static final class EventManager {
        private static final EventManager INSTANCE = new EventManager();

        public void subscribe(Object listener) {
        }

        public void unsubscribe(Object listener) {
        }
    }

    public static final class ModuleLookup {
        private static final ModuleLookup INSTANCE = new ModuleLookup();

        public <T> T getModule(Class<T> type) {
            if (type == AutoMarket.class) return type.cast(ModuleManager.autoMarket);
            return null;
        }
    }

    public static final class AutoSave {
        private static final AutoSave INSTANCE = new AutoSave();

        public AutoSaveConfig getAutoSaveConfig() {
            return AutoSaveConfig.INSTANCE;
        }
    }

    public static final class AutoSaveConfig {
        private static final AutoSaveConfig INSTANCE = new AutoSaveConfig();

        public void save() {
            AutoMarket market = ModuleManager.autoMarket;
            if (market != null) market.saveActiveProfile();
        }
    }

    private MarketClient() {
    }
}
