package thunder.hack.features.modules;

import com.mojang.logging.LogUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.network.SequencedPacketCreator;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import thunder.hack.ThunderHack;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.CommandManager;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.gui.notification.Notification;
import thunder.hack.features.modules.client.ClientSettings;
import thunder.hack.features.modules.client.Windows;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.Bind;

import java.lang.reflect.Field;
import java.util.*;

import static thunder.hack.ThunderHack.LOGGER;
import static thunder.hack.core.Managers.NOTIFICATION;
import static thunder.hack.features.modules.client.ClientSettings.isRu;

public abstract class Module {
    private final Setting<Bind> bind = new Setting<>("Keybind", new Bind(-1, false, false));
    private final Setting<Boolean> drawn = new Setting<>("Drawn", true);
    private final Setting<Boolean> enabled = new Setting<>("Enabled", false);

    private final String description;
    private final Category category;
    private final String displayName;

    private final List<String> ignoreSoundList = Arrays.asList(
            "ClickGui",
            "HudEditor"
    );

    public static final MinecraftClient mc = MinecraftClient.getInstance();

    public Module(@NotNull String name, @NotNull Category category) {
        this.displayName = name;
        this.description = "descriptions." + category.getName().toLowerCase() + "." + name.toLowerCase();
        this.category = category;
    }

    public void onEnable() {
    }

    public void onDisable() {
    }

    public void onLogin() {
    }

    public void onLogout() {
    }

    public void onUpdate() {
    }

    public void onRender2D(DrawContext event) {
    }

    /**
     * World-projected overlay that must stay BEHIND every HUD widget: trails, target ESP, ground circles.
     *
     * <p>These are not widgets - they are the world drawn on top of the frame - yet they were rendered in the
     * same pass as the HUD and in alphabetical module order, so "Trails" landed after "InventoryHud" and
     * "Kilaura" and painted its ribbon over their panels. Everything emitted here is submitted before the
     * HUD pass, so panels and text always win over it.
     */
    public void onRenderUnderHud(DrawContext event) {
    }


    public void onRender3D(MatrixStack event) {
    }

    public void onUnload() {
    }

    public boolean isToggleable() {
        return true;
    }

    protected void sendPacket(Packet<?> packet) {
        if (mc.getNetworkHandler() == null) return;

        mc.getNetworkHandler().sendPacket(packet);
    }

    protected void sendPacketSilent(Packet<?> packet) {
        if (mc.getNetworkHandler() == null) return;
        ThunderHack.core.silentPackets.add(packet);
        mc.getNetworkHandler().sendPacket(packet);
    }

    protected void sendSequencedPacket(SequencedPacketCreator packetCreator) {
        if (mc.getNetworkHandler() == null || mc.world == null) return;
        try (PendingUpdateManager pendingUpdateManager = mc.world.getPendingUpdateManager().incrementSequence();) {
            int i = pendingUpdateManager.getSequence();
            mc.getNetworkHandler().sendPacket(packetCreator.predict(i));
        }
    }

    public String getDisplayInfo() {
        return null;
    }

    public boolean isOn() {
        return enabled.getValue();
    }

    public boolean isOff() {
        return !enabled.getValue();
    }

    public void setEnabled(boolean enabled) {
        this.enabled.setValue(enabled);
    }

    public void onThread() {
    }

    /**
     * Enables without the toggle sound, the notification or the island announcement - for features that are not
     * a user switch (the wardrobe), which still need their world pass and their update loop to run.
     */
    public void silentEnable() {
        enabled.setValue(true);
        if (!fullNullCheck()) onEnable();
        ThunderHack.EVENT_BUS.subscribe(this);
    }

    public void enable() {
        enabled.setValue(true);

        if (!fullNullCheck() || (this instanceof Windows))
            onEnable();

        if (isOn()) ThunderHack.EVENT_BUS.subscribe(this);
        if (fullNullCheck()) return;

        LogUtils.getLogger().info("[Cloudan] enabled " + this.getName());
        Managers.MODULE.sortModules();

        if (!ignoreSoundList.contains(getDisplayName())) {
            NOTIFICATION.publicity(getDisplayName(), isRu() ? "Модуль включен!" : "Was Enabled!", 2, Notification.Type.ENABLED);
            // one toggle, one sound: when the Dynamic Island is set to chime for toggles (ClientSound's
            // "DynamicIsland" switch), the island IS the announcement and SoundFX's enable sound skips
            var di = thunder.hack.core.manager.client.ModuleManager.dynamicIsland;
            if (di == null || !di.willChimeOnToggle()) {
                // The ported BK sound pack replaces the enable sound when its module is on.
                if (!thunder.hack.features.modules.render.BkSounds.playToggle(true)) Managers.SOUND.playEnable();
            }
            if (thunder.hack.core.manager.client.ModuleManager.dynamicIsland != null)
                thunder.hack.core.manager.client.ModuleManager.dynamicIsland.onToggle(this, true);
        }
    }

    public void disable(String reason) {
        sendMessage(reason);
        disable();
    }

    /**
     * @see #disable(String)
     */
    public void disable() {
        try {
            ThunderHack.EVENT_BUS.unsubscribe(this);
        } catch (Exception ignored) {
        }

        enabled.setValue(false);

        Managers.MODULE.sortModules();

        if (fullNullCheck()) return;

        onDisable();

        LOGGER.info("[Cloudan] disabled {}", getName());

        if (!ignoreSoundList.contains(getDisplayName())) {
            NOTIFICATION.publicity(getDisplayName(), isRu() ? "Модуль выключен!" : "Was Disabled!", 2, Notification.Type.DISABLED);
            // the same one-toggle-one-sound rule as in enable(), mirrored for the disable sound
            var di = thunder.hack.core.manager.client.ModuleManager.dynamicIsland;
            if (di == null || !di.willChimeOnToggle()) {
                if (!thunder.hack.features.modules.render.BkSounds.playToggle(false)) Managers.SOUND.playDisable();
            }
            if (thunder.hack.core.manager.client.ModuleManager.dynamicIsland != null)
                thunder.hack.core.manager.client.ModuleManager.dynamicIsland.onToggle(this, false);
        }
    }

    public void toggle() {
        if (enabled.getValue()) disable();
        else enable();
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public boolean isDrawn() {
        return drawn.getValue();
    }

    /**
     * Hidden modules are real modules - registered, ticked, event-driven - that simply do not appear in
     * any menu, because something else owns their on/off switch.
     *
     * <p>The alternative is to skip registering them, which also takes them out of the event bus, and a
     * module that gets no events cannot do anything for the module that is driving it.
     */
    public boolean isHidden() {
        return false;
    }

    public void setDrawn(boolean d) {
        drawn.setValue(d);
    }

    public Category getCategory() {
        return category;
    }

    public Bind getBind() {
        return bind.getValue();
    }

    public void setBind(int key, boolean mouse, boolean hold) {
        setBind(new Bind(key, mouse, hold));
    }

    public void setBind(Bind b) {
        bind.setValue(b);
    }

    public boolean listening() {
        return isOn();
    }

    public String getFullArrayString() {
        return getDisplayName() + Formatting.GRAY + (getDisplayInfo() != null ? " [" + Formatting.WHITE + getDisplayInfo() + Formatting.GRAY + "]" : "");
    }

    public static boolean fullNullCheck() {
        return mc.player == null || mc.world == null;
    }

    public String getName() {
        return getDisplayName();
    }

    public List<Setting<?>> getSettings() {
        ArrayList<Setting<?>> settingList = new ArrayList<>();
        Class<?> currentSuperclass = getClass();

        while (currentSuperclass != null) {
            for (Field field : currentSuperclass.getDeclaredFields()) {
                if (!Setting.class.isAssignableFrom(field.getType()))
                    continue;

                try {
                    field.setAccessible(true);
                    settingList.add((Setting<?>) field.get(this));
                } catch (IllegalAccessException error) {
                    LOGGER.warn(error.getMessage());
                }
            }

            currentSuperclass = currentSuperclass.getSuperclass();
        }

        settingList.forEach(s -> s.setModule(this));

        return settingList;
    }

    public boolean isEnabled() {
        return isOn();
    }

    public boolean isDisabled() {
        return !isEnabled();
    }

    public static void clickSlot(int id) {
        if (id == -1 || mc.interactionManager == null || mc.player == null) return;
        mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, id, 0, SlotActionType.PICKUP, mc.player);
    }

    public static void clickSlot(int id, SlotActionType type) {
        if (id == -1 || mc.interactionManager == null || mc.player == null) return;
        mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, id, 0, type, mc.player);
    }

    public static void clickSlot(int id, int button, SlotActionType type) {
        if (id == -1 || mc.interactionManager == null || mc.player == null) return;
        mc.interactionManager.clickSlot(mc.player.currentScreenHandler.syncId, id, button, type, mc.player);
    }

    public void sendMessage(String message) {
        if (fullNullCheck() || !ClientSettings.clientMessages.getValue()) return;
        if (mc.isOnThread()) {
            mc.player.sendMessage(Text.of(CommandManager.getClientMessage() + " " + Formatting.GRAY + "[" + Formatting.DARK_PURPLE + getDisplayName() + Formatting.GRAY + "] " + message), false);
        } else {
            mc.executeSync(() ->
                mc.player.sendMessage(Text.of(CommandManager.getClientMessage() + " " + Formatting.GRAY + "[" + Formatting.DARK_PURPLE + getDisplayName() + Formatting.GRAY + "] " + message), false)
            );
        }
    }

    public void sendChatMessage(String message) {
        if (fullNullCheck()) return;
        mc.getNetworkHandler().sendChatMessage(message);
    }

    public void sendChatCommand(String command) {
        if (fullNullCheck()) return;

        mc.getNetworkHandler().sendChatCommand(command);
    }

    public void debug(String message) {
        if (fullNullCheck() || !ClientSettings.debug.getValue()) return;
        if (mc.isOnThread()) {
            mc.player.sendMessage(Text.of(CommandManager.getClientMessage() + " " + Formatting.GRAY + "[" + Formatting.DARK_PURPLE + getDisplayName() + Formatting.GRAY + "] [\uD83D\uDD27] " + message), false);
        } else {
            mc.executeSync(() -> {
                mc.player.sendMessage(Text.of(CommandManager.getClientMessage() + " " + Formatting.GRAY + "[" + Formatting.DARK_PURPLE + getDisplayName() + Formatting.GRAY + "] [\uD83D\uDD27] " + message), false);
            });
        }
    }

    public boolean isKeyPressed(int button) {
        if (button == -1)
            return false;

        if (Managers.MODULE.activeMouseKeys.contains(button)) {
            Managers.MODULE.activeMouseKeys.clear();
            return true;
        }

        if (button < 10) // check
            return false;

        return InputUtil.isKeyPressed(mc.getWindow(), button);
    }

    public boolean isKeyPressed(Setting<Bind> bind) {
        if (bind.getValue().getKey() == -1)
            return false;
        return isKeyPressed(bind.getValue().getKey());
    }

    public @Nullable Setting<?> getSettingByName(String name) {
        for (Setting<?> setting : getSettings()) {
            if (!setting.getName().equalsIgnoreCase(name)) continue;
            return setting;
        }

        return null;
    }

    public static class Category {
        private final String name;
        private static final Map<String, Category> CATEGORIES = new LinkedHashMap<>();

        // Predefined categories as static instances
        public static final Category COMBAT = new Category("Combat");
        public static final Category MISC = new Category("Misc");
        public static final Category RENDER = new Category("Render");
        public static final Category MOVEMENT = new Category("Movement");
        public static final Category PLAYER = new Category("Player");
        public static final Category WAYPOINTS = new Category("Waypoints");
        public static final Category HUD = new Category("HUD");
        public static final Category CLIENT = new Category("Client");

        // Initialize predefined categories
        static {
            CATEGORIES.put("Combat", COMBAT);
            CATEGORIES.put("Misc", MISC);
            CATEGORIES.put("Render", RENDER);
            CATEGORIES.put("Movement", MOVEMENT);
            CATEGORIES.put("Player", PLAYER);
            CATEGORIES.put("Waypoints", WAYPOINTS);
            CATEGORIES.put("HUD", HUD);
            CATEGORIES.put("Client", CLIENT);
        }

        // Private constructor to control creation
        private Category(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        // Static method to get or create a category
        public static Category getCategory(String name) {
            return CATEGORIES.computeIfAbsent(name, Category::new);
        }

        public static Collection<Category> values() {
            return CATEGORIES.values();
        }

        public static boolean isCustomCategory(Category category) {
            Set<String> predefinedCategoryNames = Set.of("Combat", "Misc", "Render", "Movement", "Player", "Waypoints", "HUD", "Client");

            return !predefinedCategoryNames.contains(category.getName());
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Category category = (Category) o;
            return Objects.equals(name, category.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name);
        }
    }
}