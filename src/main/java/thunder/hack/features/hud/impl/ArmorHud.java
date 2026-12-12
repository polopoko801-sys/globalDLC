package thunder.hack.features.hud.impl;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import thunder.hack.features.hud.HudElement;
import thunder.hack.gui.font.FontRenderer;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.setting.Setting;

/**
 * 1:1 port of Rockstar's {@code ru.rockstar.client.features.impl.visuals.ArmorHUD}: the worn armor sits right of
 * the crosshair column, above the hotbar, each piece with its durability bar and its remaining durability below it.
 * Unlike Rockstar (fixed above the hotbar) it sits at its HUD editor position, so it can be dragged; neverlose500_14 -> sf_bold_mini.
 *
 * <p>Layout: a row (head -> boots, left to right) or a column (head on top), for players who park it down the side
 * of the screen instead of above the hotbar.
 */
public class ArmorHud extends HudElement {
    public ArmorHud() {
        super("ArmorHud", 80, 26);
    }

    private enum Layout {
        Horizontal,
        Vertical
    }

    private final Setting<Layout> layout = new Setting<>("Layout", Layout.Horizontal);
    private final Setting<Boolean> durability = new Setting<>("Durability", true);

    // mc.player.inventory.armorInventory order: feet, legs, chest, head
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};

    public void onRender2D(DrawContext context) {
        super.onRender2D(context);
        if (fullNullCheck()) return;

        int shown = 0;
        for (EquipmentSlot slot : ARMOR) if (!mc.player.getEquippedStack(slot).isEmpty()) shown++;
        if (shown == 0) {
            setBounds(getPosX(), getPosY(), 0, 0);
            return;
        }

        int x = (int) getPosX();
        int y = (int) getPosY();
        boolean vertical = layout.getValue() == Layout.Vertical;
        FontRenderer font = FontRenderers.sf_bold_mini;
        int drawn = 0;

        // head first in both layouts: the left of the row, the top of the column
        for (int i = ARMOR.length - 1; i >= 0; i--) {
            ItemStack is = mc.player.getEquippedStack(ARMOR[i]);
            if (is.isEmpty()) continue;
            int px = vertical ? x : x + drawn * 20;
            int py = vertical ? y + drawn * 20 : y;
            context.drawItem(is, px, py);
            context.drawStackOverlay(mc.textRenderer, is, px, py, "");
            String count = is.getCount() > 1 ? is.getCount() + "" : "";
            drawStringWithShadow(context, font, count, px + 19 - 2 - font.getStringWidth(count), py + 20, 0xFFFFFFFF);
            if (durability.getValue() && is.isDamageable()) {
                int left = Math.abs(is.getMaxDamage() - is.getDamage());
                drawStringWithShadow(context, font, left + "", px + 8 - font.getStringWidth(left + "") / 2f, py + 18, -1);
            }
            drawn++;
        }

        if (vertical) setBounds(x, y, 22, drawn * 20);
        else setBounds(x, y, drawn * 20, 26);
    }

    private static void drawStringWithShadow(DrawContext context, FontRenderer font, String s, float x, float y, int color) {
        if (s.isEmpty()) return;
        font.drawString(context, s, x + 0.5f, y + 0.5f, 0xFF3F3F3F);
        font.drawString(context, s, x, y, color);
    }
}
