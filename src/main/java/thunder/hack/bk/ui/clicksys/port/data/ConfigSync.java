package thunder.hack.bk.ui.clicksys.port.data;

import java.util.function.Consumer;

/** BK's cloud config sync; no backend here. */
public final class ConfigSync {
    private static final ConfigSync INSTANCE = new ConfigSync();

    public static ConfigSync getInstance() {
        return INSTANCE;
    }

    public void onConsumerString2(Consumer<String> result, String code) {
        result.accept(null);
    }
}
