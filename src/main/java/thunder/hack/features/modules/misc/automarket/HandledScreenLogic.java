package thunder.hack.features.modules.misc.automarket;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.collection.DefaultedList;
import org.lwjgl.glfw.GLFW;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.misc.AutoMarket;
import thunder.hack.market.util.ColorRGBA;

import java.util.ArrayList;

import static thunder.hack.features.modules.Module.mc;

/**
 * Logika, którą BK uruchamiał z mixina ekranu kontenera: co klatkę podaje sloty do kontrolera
 * AutoMarketu i rysuje podświetlenia tanich/drogich ofert. Wydzielone z mixina, żeby cała logika
 * rynku była w jednym miejscu.
 */
public final class HandledScreenLogic {
    private ItemStack[] autoMarketStacks;
    private AutoMarketScanner.ScanResult[] autoMarketResults;
    private int autoMarketSyncId = -1;
    private long autoMarketPriceVersion = -1L;

    public void render(DrawContext context, net.minecraft.text.Text title, int x, int y) {
        AutoMarket autoMarket = ModuleManager.autoMarket;
        if (autoMarket == null || !autoMarket.isEnabled() || autoMarket.getAutoMarketController() == null
                || mc.player == null || mc.player.currentScreenHandler == null) {
            return;
        }

        ScreenHandler handler = mc.player.currentScreenHandler;
        DefaultedList<Slot> slots = handler.slots;
        long priceVersion = autoMarket.getAutoMarketController().getPriceVersion();
        boolean priceChanged = priceVersion != this.autoMarketPriceVersion;

        ArrayList<Slot> slotSnapshot = new ArrayList<>(slots);
        autoMarket.getAutoMarketController().onScreenRender(title, handler, slotSnapshot);
        autoMarket.getLobbyController().onScreenRender(title, handler, slotSnapshot);

        boolean showHighlights = !autoMarket.highlightMode.is(autoMarket.highlightNone);
        if (!showHighlights && !autoMarket.getAutoMarketController().isActive()) {
            this.autoMarketStacks = null;
            this.autoMarketResults = null;
            autoMarket.getAutoMarketController().getCurrentMatches().clear();
            return;
        }

        if (handler.syncId != this.autoMarketSyncId
                || this.autoMarketStacks == null
                || this.autoMarketStacks.length != slots.size()
                || priceChanged) {
            this.autoMarketStacks = new ItemStack[slots.size()];
            this.autoMarketResults = new AutoMarketScanner.ScanResult[slots.size()];
            this.autoMarketSyncId = handler.syncId;
            this.autoMarketPriceVersion = priceVersion;
        }

        for (Slot slot : slots) {
            if (slot.inventory == mc.player.getInventory() || !slot.isEnabled()) continue;
            if (slot.id < 0 || slot.id >= this.autoMarketStacks.length) continue;

            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                this.autoMarketResults[slot.id] = null;
                this.autoMarketStacks[slot.id] = null;
                autoMarket.getAutoMarketController().getCurrentMatches().remove(slot.id);
                continue;
            }

            boolean changed = this.autoMarketStacks[slot.id] == null
                    || !ItemStack.areEqual(this.autoMarketStacks[slot.id], stack);
            if (changed || priceChanged) {
                this.autoMarketResults[slot.id] = autoMarket.getAutoMarketController().getScanner()
                        .evaluateSlot(slot, autoMarket.getAutoMarketController().getEntryMap(), false);
                this.autoMarketStacks[slot.id] = stack.copy();
                if (this.autoMarketResults[slot.id] != null && this.autoMarketResults[slot.id].matched) {
                    autoMarket.getAutoMarketController().getCurrentMatches().add(slot.id);
                } else {
                    autoMarket.getAutoMarketController().getCurrentMatches().remove(slot.id);
                }
            }

            AutoMarketScanner.ScanResult result = this.autoMarketResults[slot.id];
            if (showHighlights && result != null && result.matched) {
                ColorRGBA color = result.cheap ? autoMarket.cheapColor.getColor() : autoMarket.expensiveColor.getColor();
                drawAutoMarketHighlight(context, x + slot.x, y + slot.y, color,
                        autoMarket.highlightMode.is(autoMarket.highlightFill));
            }
        }
    }

    private void drawAutoMarketHighlight(DrawContext context, int sx, int sy, ColorRGBA color, boolean fill) {
        if (fill) {
            thunder.hack.utility.render.Render2DEngine.drawRect(context, sx, sy, 16f, 16f,
                    new java.awt.Color(color.getRed() / 255f, color.getGreen() / 255f,
                            color.getBlue() / 255f, 90 / 255f));
        }
        thunder.hack.utility.render.Render2DEngine.drawRectWithOutline(context, sx, sy, 16f, 16f,
                new java.awt.Color(0, 0, 0, 0),
                new java.awt.Color(color.getRed(), color.getGreen(), color.getBlue(), 255));
    }

    /** Ctrl + klik na slot wypisuje powód dopasowania/niedopasowania oferty. */
    public boolean consumeClick(java.util.function.Predicate<Slot> hoveredSlot) {
        if (mc == null || mc.player == null) return false;
        var window = mc.getWindow();
        boolean ctrl = InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_LEFT_CONTROL)
                || InputUtil.isKeyPressed(window, GLFW.GLFW_KEY_RIGHT_CONTROL);
        if (!ctrl) return false;

        AutoMarket autoMarket = ModuleManager.autoMarket;
        if (autoMarket == null || !autoMarket.isEnabled() || autoMarket.getAutoMarketController() == null) return false;

        Slot hovered = null;
        for (Slot slot : mc.player.currentScreenHandler.slots) {
            if (slot != null && slot.hasStack() && hoveredSlot.test(slot)) {
                hovered = slot;
                break;
            }
        }
        if (hovered == null) return false;

        boolean globalUnit = autoMarket.unitModeGlobal.is(autoMarket.unitModeVal);
        java.util.List<String> lines = autoMarket.getAutoMarketController().getScanner().debugCompare(
                hovered.getStack(), autoMarket.getAutoMarketController().getEntryMap(), globalUnit);
        for (String line : lines) {
            mc.player.sendMessage(net.minecraft.text.Text.literal(line), false);
        }
        return true;
    }
}
