package thunder.hack.bk.systems.modules.impl;

import thunder.hack.bk.BKClientInit;
import thunder.hack.bk.systems.setting.Setting;
import thunder.hack.bk.systems.setting.SettingsContainer;
import thunder.hack.bk.utility.interfaces.IMinecraft;

import java.util.ArrayList;
import java.util.List;

/**
 * BK's module base, as the ported AutoMarket needs it: its own setting list (BK settings register themselves
 * here), an enabled flag, tick, and BK-style event listeners subscribed while enabled. The thunder module that
 * owns it ({@code AutoMarketModule}) drives enable/disable and the tick.
 */
public abstract class BaseModule implements SettingsContainer, IMinecraft {
    private final List<Setting> settings = new ArrayList<>();
    private boolean enabled;

    @Override
    public List<Setting> getSettings() {
        return settings;
    }

    public List<Setting> getDisplaySettings() {
        return settings;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (value) {
            BKClientInit.getInstance().getEventManager().subscribe(this);
            onEnable();
        } else {
            BKClientInit.getInstance().getEventManager().unsubscribe(this);
            onDisable();
        }
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public void onEnable() {
    }

    public void onDisable() {
    }

    public void tick() {
    }

    protected boolean shouldAutoSaveOnToggle() {
        return true;
    }

    public String getName() {
        return "Auto-Market";
    }
}
