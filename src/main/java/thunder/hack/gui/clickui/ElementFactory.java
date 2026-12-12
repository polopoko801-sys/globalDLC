package thunder.hack.gui.clickui;

import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.client.ClickGui;
import thunder.hack.features.modules.render.Animations;
import thunder.hack.features.modules.render.ESP;
import thunder.hack.features.modules.render.Lyrics3D;
import thunder.hack.gui.anim.AnimationScreen;
import thunder.hack.gui.clickui.impl.*;
import thunder.hack.gui.esp.EspEditorScreen;
import thunder.hack.gui.lyrics.LyricsEditorScreen;
import net.minecraft.client.MinecraftClient;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a module's settings into the ClickGUI's setting widgets. Lives on its own so the standalone
 * windows (AutoBuild, ...) can show the very same controls the ClickGUI panel shows instead of
 * hand-rolling a second, poorer settings renderer.
 */
public final class ElementFactory {
    /** Settings the Edit GUI screen owns; the ClickGui panel hides them and leads with one "Edit GUI" row. */
    private static final java.util.Set<String> LOOK_SETTINGS = java.util.Set.of(
            "LiquidGlass", "GuiTransparency", "Matte", "MatteColor", "GlassBlur", "BlurStrength",
            "GlassDarkness", "GlassDistortion", "GlassGlare", "GlassChromatic", "PaletteColor");

    private ElementFactory() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static List<AbstractElement> build(Module module) {
        List<AbstractElement> elements = new ArrayList<>();

        // "Open editor" rows, as a button at the top of the panel. They used to be Boolean settings, which
        // read as an on/off feature (a switch, like every real toggle) and so were clicked expecting the
        // module to change; the editor is a window, so it gets a button that opens it.
        // The look settings moved into the Edit GUI screen, so the module that owns them carries a single
        // button instead of a dozen switches nobody could tell apart.
        if (module instanceof ClickGui)
            elements.add(new EditorButtonElement(new Setting<>("EditorButton", false), "Edit GUI",
                    GuiEditorScreen::open));
        else if (module instanceof ESP esp)
            elements.add(new EditorButtonElement(new Setting<>("EditorButton", false), "Open ESP editor",
                    () -> EspEditorScreen.open(esp)));
        else if (module instanceof Animations)
            elements.add(new EditorButtonElement(new Setting<>("EditorButton", false), "Open animation editor",
                    () -> MinecraftClient.getInstance().setScreen(new AnimationScreen())));
        else if (module instanceof Lyrics3D lyrics)
            elements.add(new EditorButtonElement(new Setting<>("EditorButton", false), "Open lyrics editor",
                    () -> LyricsEditorScreen.open(lyrics)));

        for (Setting setting : module.getSettings()) {
            // These are the Edit GUI screen's settings; showing them here as well would put the interface's
            // look back in two places, which is exactly what the screen exists to stop.
            if (module instanceof ClickGui && LOOK_SETTINGS.contains(setting.getName())) continue;
            if (setting.getValue() instanceof Boolean && !setting.getName().equals("Enabled") && !setting.getName().equals("Drawn"))
                elements.add(new BooleanElement(setting));
            else if (setting.getValue() instanceof ColorSetting)
                elements.add(new ColorPickerElement(setting));
            else if (setting.getValue() instanceof BooleanSettingGroup)
                elements.add(new BooleanParentElement(setting));
            else if (setting.isNumberSetting() && setting.hasRestriction())
                elements.add(new SliderElement(setting));
            else if (setting.getValue() instanceof ItemSelectSetting)
                elements.add(new ItemSelectElement(setting));
            else if (setting.getValue() instanceof SettingGroup)
                elements.add(new ParentElement(setting));
            else if (setting.isEnumSetting() && !(setting.getValue() instanceof PositionSetting))
                elements.add(new ModeElement(setting));
            else if (setting.getValue() instanceof Bind && !setting.getName().equals("Keybind"))
                elements.add(new BindElement(setting));
            else if ((setting.getValue() instanceof String || setting.getValue() instanceof Character) && !setting.getName().equalsIgnoreCase("displayName"))
                elements.add(new StringElement(setting));
        }
        elements.forEach(AbstractElement::init);
        return elements;
    }

    /** Row height the ClickGUI panel gives an element - color pickers and sliders are taller. */
    public static float height(AbstractElement el) {
        if (el instanceof ColorPickerElement picker) return picker.getHeight();
        if (el instanceof SliderElement) return 18;
        if (el instanceof ModeElement combo)
            return 13 + combo.listHeight();
        return 13;
    }

    /** Applies the per-type height an element expects before it is rendered. */
    public static void applyHeight(AbstractElement el) {
        el.setHeight(13);
        if (el instanceof ColorPickerElement picker) el.setHeight(picker.getHeight());
        else if (el instanceof SliderElement) el.setHeight(18);
        else if (el instanceof ModeElement combo) {
            combo.setWHeight(13);
            el.setHeight(13 + combo.listHeight());
        }
    }
}
