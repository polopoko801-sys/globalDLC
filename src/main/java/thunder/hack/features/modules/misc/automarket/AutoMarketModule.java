package thunder.hack.features.modules.misc.automarket;

import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.DrawContext;
import thunder.hack.bk.BKClientInit;
import thunder.hack.bk.systems.event.impl.network.ReceivePacketEvent;
import thunder.hack.bk.systems.event.impl.player.InputEvent;
import thunder.hack.bk.systems.event.impl.render.HudRenderEvent;
import thunder.hack.bk.systems.event.impl.window.KeyPressEvent;
import thunder.hack.bk.systems.modules.modules.bkmods.AutoMarket;
import thunder.hack.bk.systems.modules.modules.bkmods.AutoMarketHistoryManager;
import thunder.hack.events.impl.PacketEvent;
import thunder.hack.features.modules.Module;
import thunder.hack.gui.clickui.ClickGUI;

/**
 * BKClient's Auto-Market (MIT, bkubiakdev), ported 1:1 into {@code thunder.hack.bk}: buying, auto-sell, reconnect,
 * the lobby flow, Anarchia / MineStar / Rapy, the item registry and BK's profile files. This module is only the
 * plug: it switches BK's module on and off, gives it the tick, the received packets, the keys and the anti-AFK
 * jump, and opens its page in the click GUI.
 */
public class AutoMarketModule extends Module {
    private static AutoMarket market;
    private static boolean initialised;

    public AutoMarketModule() {
        super("AutoRynek", Category.MISC);
    }

    /** The BK module, created on first use (its settings and profile manager touch the game folder). */
    public static AutoMarket market() {
        if (market == null) {
            market = new AutoMarket();
            initialise();
        }
        return market;
    }

    /** BK loads the active profile once the client config is in; here: the first tick after start. */
    private static void initialise() {
        if (initialised) return;
        initialised = true;
        AutoMarket m = market;
        m.finishInitialization();
        AutoMarketHistoryManager.getInstance();
        migrateOldOffers(m);
    }

    /**
     * One-time import of the offers the previous Rynek module kept in config/mcrynek/buywatch.json: item id,
     * display name, max price, required / unwanted enchants and min days. The old file is renamed afterwards so
     * it is not imported twice.
     */
    private static void migrateOldOffers(AutoMarket m) {
        java.nio.file.Path file = net.minecraft.client.MinecraftClient.getInstance().runDirectory.toPath()
                .resolve("config").resolve("mcrynek").resolve("buywatch.json");
        if (!java.nio.file.Files.exists(file)) return;
        try {
            String json = java.nio.file.Files.readString(file);
            com.google.gson.JsonArray arr = com.google.gson.JsonParser.parseString(json).getAsJsonArray();
            int added = 0;
            for (com.google.gson.JsonElement el : arr) {
                com.google.gson.JsonObject o = el.getAsJsonObject();
                String id = o.has("name") ? o.get("name").getAsString() : null;
                if (id == null || id.isBlank()) continue;
                String display = o.has("displayName") ? o.get("displayName").getAsString() : "";
                thunder.hack.bk.systems.setting.settings.rynek.PriceEntry e =
                        new thunder.hack.bk.systems.setting.settings.rynek.PriceEntry(display, id);
                if (o.has("maxPrice")) e.setMaxPrice(o.get("maxPrice").getAsDouble());
                java.util.Map<String, Integer> req = new java.util.LinkedHashMap<>();
                if (o.has("requiredEnchants"))
                    for (com.google.gson.JsonElement r : o.getAsJsonArray("requiredEnchants")) {
                        String[] parts = r.getAsString().trim().split("\\s+");
                        int lvl = 1;
                        try {
                            if (parts.length > 1) lvl = Integer.parseInt(parts[parts.length - 1]);
                        } catch (NumberFormatException ignored) {
                        }
                        req.put(parts[0], lvl);
                    }
                e.setEnchantments(req);
                if (o.has("unwantedEnchants"))
                    for (com.google.gson.JsonElement u : o.getAsJsonArray("unwantedEnchants"))
                        e.getBannedEnchantsList().add(u.getAsString().trim().split("\\s+")[0]);
                if (o.has("minDays") && o.get("minDays").getAsInt() > 0) e.setMinDaysLeft(o.get("minDays").getAsInt());
                e.setBuyEnabled(true);
                m.addEntry(e);
                added++;
            }
            java.nio.file.Files.move(file, file.resolveSibling("buywatch.json.migrated"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            if (added > 0) m.configManager.save(m.activeProfile);
            BKClientInit.LOGGER.info("[AutoRynek] imported {} offers from the old Rynek", added);
        } catch (Exception e) {
            BKClientInit.LOGGER.warn("[AutoRynek] could not import the old Rynek offers", e);
        }
    }

    public static boolean marketOn() {
        return thunder.hack.core.manager.client.ModuleManager.autoRynek.isEnabled();
    }

    public static void turnOn() {
        thunder.hack.core.manager.client.ModuleManager.autoRynek.enable();
    }

    /**
     * BK Quick Add without leaving the container: the hovered item goes into the registry (BK's extractor),
     * selected for editing the next time the Auto Rynek tab opens. Switching screens here would make vanilla
     * close the market server-side, so nothing is opened.
     */
    private static boolean ctrlDown() {
        long w = mc.getWindow().getHandle();
        return org.lwjgl.glfw.GLFW.glfwGetKey(w, org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL) == org.lwjgl.glfw.GLFW.GLFW_PRESS
                || org.lwjgl.glfw.GLFW.glfwGetKey(w, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
    }

    private static net.minecraft.screen.slot.Slot slotUnderMouse(net.minecraft.client.gui.screen.ingame.HandledScreen<?> hs) {
        double mx = mc.mouse.getX() * mc.getWindow().getScaledWidth() / mc.getWindow().getWidth();
        double my = mc.mouse.getY() * mc.getWindow().getScaledHeight() / mc.getWindow().getHeight();
        var acc = (thunder.hack.injection.accesors.BkHandledScreenAccessor) hs;
        for (net.minecraft.screen.slot.Slot s : hs.getScreenHandler().slots) {
            int sx = acc.getX() + s.x, sy = acc.getY() + s.y;
            if (mx >= sx && mx < sx + 16 && my >= sy && my < sy + 16) return s;
        }
        return null;
    }

    /** BK: the Quick Add popup (buy / sell price, then add) over the container. */
    public static void openQuickAdd(net.minecraft.client.gui.screen.Screen parent, net.minecraft.item.ItemStack stack) {
        thunder.hack.bk.systems.setting.settings.rynek.PriceEntry entry = thunder.hack.bk.utility.inventory.ItemStackExtractor.extract(stack);
        if (entry == null) {
            thunder.hack.core.Managers.NOTIFICATION.publicity("Auto Rynek", "Nie da sie dodac tego itemu", 2, thunder.hack.gui.notification.Notification.Type.ERROR);
            return;
        }
        market();
        mc.setScreen(new thunder.hack.gui.misc.QuickAddScreen(parent, entry, stack));
    }

    public static boolean quickAdd(net.minecraft.item.ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        thunder.hack.bk.systems.setting.settings.rynek.PriceEntry entry =
                thunder.hack.bk.utility.inventory.ItemStackExtractor.extract(stack);
        if (entry == null) return false;
        AutoMarket m = market();
        m.addEntry(entry);
        AutoMarket.editingEntry = entry;
        thunder.hack.core.Managers.NOTIFICATION.publicity("Auto Rynek",
                "Dodano: " + thunder.hack.bk.utility.inventory.ItemStackExtractor.toReadablePlain(stack.getName().getString())
                        + " - ustaw cene w zakladce Auto Rynek", 3, thunder.hack.gui.notification.Notification.Type.SUCCESS);
        return true;
    }

    public static void openMarketTab() {
        ClickGUI.openPage("rynek");
    }

    /** True while BK's anti-AFK wants the jump key held this tick (KeyboardInput mixin). */
    public static boolean wantsJump() {
        if (market == null || !market.isEnabled()) return false;
        InputEvent e = BKClientInit.getInstance().getEventManager().post(new InputEvent(false));
        return e.isJump();
    }

    @Override
    public void onEnable() {
        market().setEnabled(true);
    }

    @Override
    public void onDisable() {
        if (market != null) market.setEnabled(false);
    }

    @Override
    public void onUpdate() {
        // Turned on from the saved config in the menu, onEnable never ran (no player yet) - BK's module would stay
        // off underneath: Start then opens /ah but no tick, no screen handling, nothing buys.
        if (!market().isEnabled()) market.setEnabled(true);
        if (market.isEnabled()) market.tick();
    }

    @Override
    public void onRender2D(DrawContext context) {
        if (market != null && market.isEnabled())
            BKClientInit.getInstance().getEventManager().post(new HudRenderEvent(context, 1f));
    }

    @EventHandler
    public void onPacket(PacketEvent.Receive event) {
        if (market == null) return;
        ReceivePacketEvent e = BKClientInit.getInstance().getEventManager().post(new ReceivePacketEvent(event.getPacket()));
        if (e.isCancelled()) event.cancel();
    }

    /** BK's HandledScreenMixin.onRender: every frame of an open container drives the market and lobby controllers. */
    /** The BK module if it was ever created, without creating it (for HUDs). */
    public static AutoMarket marketOrNull() {
        return market;
    }

    private static Object lastLoggedScreen;

    public static void screenRender(net.minecraft.client.gui.screen.ingame.HandledScreen<?> hs) {
        if (hs != lastLoggedScreen) {
            lastLoggedScreen = hs;
            thunder.hack.ThunderHack.LOGGER.info("[AutoRynek] container {} '{}' market={} enabled={} active={}",
                    hs.getClass().getSimpleName(), hs.getTitle().getString(), market != null,
                    market != null && market.isEnabled(), market != null && market.getAutoMarketController().isActive());
        }
        if (market == null || (!market.isEnabled() && !market.getAutoMarketController().isActive())) return;
        var handler = hs.getScreenHandler();
        try {
            market.getLobbyController().onScreenRender(hs.getTitle(), handler, handler.slots);
            market.getAutoMarketController().onScreenRender(hs.getTitle(), handler, handler.slots);
        } catch (Throwable t) {
            thunder.hack.ThunderHack.LOGGER.error("[AutoRynek] screen render failed", t);
        }
    }

    /** BK's HandledScreenMixin.removed: the container went away. */
    public static void screenClosed() {
        if (market == null) return;
        market.getAutoMarketController().onScreenClosed();
    }

    /** Every key press or release from the keyboard mixin, screens included (BK's KeyPressEvent). */
    public static void rawKey(int action, int key) {
        if (action == 1 && key == org.lwjgl.glfw.GLFW.GLFW_KEY_A)
            thunder.hack.ThunderHack.LOGGER.info("[AutoRynek] A pressed, ctrl={}, screen={}", ctrlDown(),
                    mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getName());
        // BK: Ctrl+A over an item in any container adds it to the Auto Rynek list - always, module on or off
        if (action == 1 && key == org.lwjgl.glfw.GLFW.GLFW_KEY_A && ctrlDown()
                && mc.currentScreen instanceof net.minecraft.client.gui.screen.ingame.HandledScreen<?> hs) {
            net.minecraft.screen.slot.Slot slot = ((thunder.hack.injection.accesors.BkHandledScreenAccessor) hs).getFocusedSlot();
            if (slot == null) slot = slotUnderMouse(hs);
            thunder.hack.ThunderHack.LOGGER.info("[AutoRynek] Ctrl+A in {} -> slot {}", hs.getClass().getSimpleName(),
                    slot == null ? "none" : slot.id + (slot.hasStack() ? " " + slot.getStack().getItem() : " empty"));
            if (slot != null && slot.hasStack()) {
                try {
                    openQuickAdd(hs, slot.getStack());
                } catch (Throwable t) {
                    thunder.hack.ThunderHack.LOGGER.error("[AutoRynek] Quick Add failed", t);
                }
            }
            return;
        }
        if (market == null || !market.isEnabled()) return;
        BKClientInit.getInstance().getEventManager().post(new KeyPressEvent(action, key));
    }
}
