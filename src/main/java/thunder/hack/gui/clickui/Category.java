package thunder.hack.gui.clickui;

import com.mojang.blaze3d.vertex.VertexFormat;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.*;
import net.minecraft.util.Identifier;
import thunder.hack.ThunderHack;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.BaritoneSettings;
import thunder.hack.features.modules.client.ClickGui;
import thunder.hack.features.modules.client.HudEditor;
import thunder.hack.gui.clickui.impl.SearchBar;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.utility.render.Render2DEngine;
import thunder.hack.utility.render.animation.AnimationUtility;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

public class Category extends AbstractCategory {
    private final Identifier ICON;

    private boolean scrollHover;
    private final List<AbstractButton> buttons;

    public float catHeight;
    /** 0 while closed, 1 once the open list has fully unrolled - what makes a big category arrive smoothly. */
    private float reveal;

    public Category(Module.Category category, ArrayList<Module> features, float x, float y, float width, float height) {
        super(category.getName(), x, y, width, height);
        buttons = new ArrayList<>();
        ICON = Identifier.of("gombal", "textures/gui/headers/" + (Module.Category.isCustomCategory(category) ? "stock" : category.getName().toLowerCase()) + ".png");

        if (category.getName().equals("Misc"))
            buttons.add(new SearchBar());

        features.forEach(feature -> {
            if (!(feature instanceof BaritoneSettings) || ThunderHack.baritone)
                buttons.add(new ModuleButton(feature));
        });
    }

    @Override
    public void init() {
        buttons.forEach(AbstractButton::init);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        setWidth(ModuleManager.clickGui.moduleWidth.getValue());

        scrollHover = Render2DEngine.isHovered(mouseX, mouseY, getX(), getY() + height, width, catHeight + 20);

        context.getMatrices().pushMatrix();

        boolean clipped = false;
        // The old code used the clipping flag to decide this too; the two are separate now, because the clip
        // is unconditional and this is still only true in scroll mode.
        boolean scrollLayout = !(ModuleManager.clickGui.scrollMode.getValue() == ClickGui.scrollModeEn.Old
                || getButtonsHeight() < ModuleManager.clickGui.catHeight.getValue());

        float height1;
        if (ModuleManager.clickGui.scrollMode.getValue() == ClickGui.scrollModeEn.Old || getButtonsHeight() < ModuleManager.clickGui.catHeight.getValue())
            height1 = (float) getButtonsHeight();
        else
            height1 = (float) ((ModuleManager.clickGui.catHeight.getValue()));

        catHeight = AnimationUtility.fast(catHeight, height1, 30f);
        // One shared arrival for the whole list. The panel used to keep a full-height scissor and let it ease open,
        // which uncovered the modules row by row; now every row is in place from the first frame and the list
        // itself zooms up as a single block.
        reveal = AnimationUtility.fast(reveal, isOpen() ? 1f : 0f, 28f);
        float revealT = Math.clamp(reveal, 0f, 1f);
        float ease = 1f - (1f - revealT) * (1f - revealT) * (1f - revealT);
        float shownHeight = catHeight * revealT;

        Color m1 = HudEditor.getColor(270);
        Color m2 = HudEditor.getColor(0);
        Color m3 = HudEditor.getColor(180);
        Color m4 = HudEditor.getColor(90);

        if (isOpen()) {
            Render2DEngine.drawHudBase(context, getX() + 3, getY() + height - 6, width - 6, shownHeight, 1, false);

            // The list is clipped to its own panel (full height, not the reveal - nothing is uncovered row by row
            // any more), so a long category can never draw outside its background and the scrolled part stays
            // inside.
            Render2DEngine.addWindow(context, getX() + 3, getY() + height - 6,
                    getX() + 3 + width - 6, (getY() + height - 6) + catHeight, 1f);
            clipped = true;

            Render2DEngine.drawBlurredShadow(context, (int) getX() + 4, (int) (getY() + height - 6), (int) width - 8, 8, 7, new Color(0, 0, 0, 180));

            // The zoom-in of the whole list: one transform around the list's top edge, so every module grows
            // into place together instead of each one arriving on its own.
            float listScale = 0.88f + 0.12f * ease;
            float pivotX = getX() + width / 2f;
            float pivotY = getY() + height;
            context.getMatrices().pushMatrix();
            context.getMatrices().translate(pivotX, pivotY);
            context.getMatrices().scale(listScale, listScale);
            context.getMatrices().translate(-pivotX, -pivotY);

            for (AbstractButton button : buttons) {
                if (button instanceof ModuleButton mb && SearchBar.listening && !mb.module.getName().toLowerCase().contains(SearchBar.moduleName.toLowerCase()))
                    continue;

                if (scrollLayout && buttons.getFirst().getY() + moduleOffset < getY() + height) {
                    button.setY(getY() + height + moduleOffset);
                } else {
                    button.setY(getY() + height);
                    moduleOffset = 0f;
                }
                button.setX(getX() + 2);
                button.setWidth(width - 4);
                button.setHeight(ModuleManager.clickGui.moduleHeight.getValue());
                button.render(context, mouseX, mouseY, delta);
            }
            context.getMatrices().popMatrix();
        }

        if (clipped)
            Render2DEngine.popWindow();

        Render2DEngine.drawHudBase(context, getX() + 2, getY() - 5, width - 4, height, 1, false);

        // 1.21.11: the decorative "gear orbit" behind the header built an EMPTY BufferBuilder
        // (renderGradientTextureInternal is a no-op stub post-port) and then called endNullable(),
        // which throws "BufferBuilder was empty" — this crashed the HUD editor on open, so HUD
        // modules couldn't be toggled. The effect was invisible anyway; removed entirely.

        Render2DEngine.drawBlurredShadow(context,
                ((int) getX() + (width - 4) / 2) - FontRenderers.categories.getStringWidth(getName()) / 2f, (int) getY() + (int) height / 2f - 10, FontRenderers.categories.getStringWidth(getName()) + 6, 13, 20, Render2DEngine.injectAlpha(Color.black, 170));

        // Category icon, drawn just to the LEFT of the centred title (PNGs in assets/gombal/textures/gui/headers).
        float iconSize = Math.max(9f, height * 0.5f);
        float textW = FontRenderers.categories.getStringWidth(getName());
        float centreX = getX() + 2 + (width - 4) / 2f;
        float iconX = centreX - textW / 2f - iconSize - 3f;
        float iconY = getY() + height / 2f - iconSize / 2f - 1f;
        Render2DEngine.renderTexture(context, ICON, iconX, iconY, iconSize, iconSize, 0, 0, 16, 16, 16, 16, new Color(-1));

        FontRenderers.categories.drawCenteredString(context, getName(), ((int) getX() + 2 + (width - 4) / 2), (int) getY() + (int) height / 2f - 7, new Color(-1).getRGB());
        context.getMatrices().popMatrix();
        updatePosition();
    }

    @Override
    public void mouseClicked(int mouseX, int mouseY, int button) {

        if (button == 1 && hovered) {
            setOpen(!isOpen());
        }

        if (isOpen() && scrollHover)
            buttons.forEach(b -> b.mouseClicked(mouseX, mouseY, button));
    }

    @Override
    public void mouseReleased(int mouseX, int mouseY, int button) {
        if (isOpen())
            buttons.forEach(b -> b.mouseReleased(mouseX, mouseY, button));
    }

    @Override
    public boolean keyTyped(int keyCode) {
        if (isOpen()) {
            for (AbstractButton button : buttons) {
                button.keyTyped(keyCode);
            }
        }
        return false;
    }

    @Override
    public void charTyped(char key, int keyCode) {
        if (isOpen()) {
            for (AbstractButton button : buttons) {
                button.charTyped(key, keyCode);
            }
        }
    }

    @Override
    public void onClose() {
        super.onClose();
        buttons.forEach(AbstractButton::onGuiClosed);
    }

    @Override
    public void tick() {
        buttons.forEach(AbstractButton::tick);
    }

    private void updatePosition() {
        float offsetY = 0;
        float openY = 0;
        for (AbstractButton button : buttons) {
            if (button instanceof ModuleButton mb && SearchBar.listening && !mb.module.getName().toLowerCase().contains(SearchBar.moduleName.toLowerCase())) {
                continue;
            }
            button.setTargetOffset(offsetY);
            if (button instanceof ModuleButton mbutton) {
                if (mbutton.isOpen()) {
                    for (AbstractElement element : mbutton.getElements()) {
                        if (element.isVisible())
                            offsetY += element.getHeight();
                    }
                    offsetY += 2f;
                }
            }
            offsetY += button.getHeight() + openY;
        }
    }

    @Override
    public void hudClicked(Module module) {
        for (AbstractButton button : buttons) {
            if (button instanceof ModuleButton mbutton && mbutton.module == module)
                mbutton.setOpen(true);
        }
    }

    public double getButtonsHeight() {
        double height = 8;
        for (AbstractButton button : buttons) {
            if (button instanceof ModuleButton mb && SearchBar.listening && !mb.module.getName().toLowerCase().contains(SearchBar.moduleName.toLowerCase()))
                continue;

            if (button instanceof ModuleButton mbutton) {
                if (mbutton.isOpen())
                    height += 2f;
                height += mbutton.getElementsHeight();
            }

            height += button.getHeight();
        }
        return height;
    }
}