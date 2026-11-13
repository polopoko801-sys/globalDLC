package thunder.hack.bk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import thunder.hack.bk.systems.config.ConfigManager;
import thunder.hack.bk.systems.event.EventManager;
import thunder.hack.bk.systems.notifications.NotificationManager;

/**
 * The slice of BKClient's {@code BKClientInit} singleton the ported AutoMarket reaches for, wired to this client:
 * notifications go to our notification manager, events to the small bridge in {@link EventManager}, and the
 * module lookup knows the one BK module that lives here.
 */
public final class BKClientInit {
    public static final Logger LOGGER = LoggerFactory.getLogger("GlobalDLC/BK");
    private static final BKClientInit INSTANCE = new BKClientInit();
    public static final net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();

    private final ConfigManager configManager = new ConfigManager();
    private final EventManager eventManager = new EventManager();
    private final NotificationManager notificationManager = new NotificationManager();
    private final ModuleManager moduleManager = new ModuleManager();

    public static BKClientInit getInstance() {
        return INSTANCE;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public EventManager getEventManager() {
        return eventManager;
    }

    public NotificationManager getNotificationManager() {
        return notificationManager;
    }

    public ModuleManager getModuleManager() {
        return moduleManager;
    }

    public boolean isPanic() {
        return false;
    }

    public static final class ModuleManager {
        @SuppressWarnings("unchecked")
        public <T> T getModule(Class<T> type) {
            Object market = thunder.hack.features.modules.misc.automarket.AutoMarketModule.market();
            return type.isInstance(market) ? (T) market : null;
        }
    }
}
