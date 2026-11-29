package thunder.hack.lyrics3d.systems.modules.impl;

import thunder.hack.lyrics3d.systems.setting.Setting;

import java.util.List;

/**
 * Owner marker for the options object.
 *
 * <p>The ported options ask their owner for the setting list only to snapshot defaults for the old profile
 * format; we do not have that format, so the list is empty and the options are the single source of truth.
 */
public class BaseModule {
    public List<Setting> getSettings() {
        return List.of();
    }
}
