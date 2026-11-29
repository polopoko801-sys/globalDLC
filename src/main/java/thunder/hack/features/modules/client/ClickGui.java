package thunder.hack.features.modules.client;

import baritone.api.BaritoneAPI;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.util.Identifier;
import thunder.hack.ThunderHack;
import thunder.hack.events.impl.EventSetting;
import thunder.hack.gui.clickui.ClickGUI;
import thunder.hack.gui.font.FontRenderers;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.BooleanSettingGroup;
import thunder.hack.setting.impl.ColorSetting;

import java.awt.Color;

public class ClickGui extends Module {
    public final Setting<Gradient> gradientMode = new Setting<>("Gradient", Gradient.LeftToRight);
    public final Setting<TextSide> textSide = new Setting<>("TextSide", TextSide.Left);
    public final Setting<scrollModeEn> scrollMode = new Setting<>("ScrollMode", scrollModeEn.Old);
    public final Setting<Integer> catHeight = new Setting<>("CategoryHeight", 300, 100, 720, v -> scrollMode.is(scrollModeEn.New));
    public final Setting<Boolean> descriptions = new Setting<>("Descriptions", true);
    public final Setting<Boolean> blur = new Setting<>("Blur", true);
    public final Setting<Boolean> tips = new Setting<>("Tips", true);
    public final Setting<Boolean> pauseBaritone = new Setting<>("PauseBaritone", false);
    public final Setting<Integer> moduleWidth = new Setting<>("ModuleWidth", 100, 50, 200);
    public final Setting<Integer> moduleHeight = new Setting<>("ModuleHeight", 14, 8, 25);
    public final Setting<Integer> settingFontScale = new Setting<>("SettingFontScale", 12, 6, 24);
    public final Setting<Integer> modulesFontScale = new Setting<>("ModulesFontScale", 14, 6, 24);
    public static final Setting<BooleanSettingGroup> gear = new Setting<>("Gear", new BooleanSettingGroup(true));
    public final Setting<Integer> gearScale = new Setting<>("GearScale", 60, 6, 300).addToGroup(gear);
    public static Setting<Float> gearDuration = new Setting<>("GearDuration", 0.5f, 0.1f, 2f).addToGroup(gear);
    public static Setting<Integer> gearStop = new Setting<>("GearStop", 25, 10, 45).addToGroup(gear);
    public final Setting<Boolean> closeAnimation = new Setting<>("CloseAnimation", true);
    /**
     * The whole ClickGUI, zoomed: 1.0 is the size it always had, above that every card, font and row grows
     * together (the window is scaled about its own centre, and clicks are mapped back through the same scale).
     */
    public final Setting<Float> guiScale = new Setting<>("GuiScale", 1f, 0.6f, 1.6f);
    /**
     * ARGB of the palette swatch picked under the GUI, 0 when none is active. Hidden from the settings
     * panel (it is driven by the swatch bar) but saved with the config, so the choice survives a restart.
     */
    public final Setting<Integer> paletteColor = new Setting<>("PaletteColor", 0, v -> false);

    /** Frosted glass: the window samples and blurs the game behind it instead of being a solid slab. */
    public final Setting<Boolean> glass = new Setting<>("GlassBlur", true);
    /**
     * BK's own blur scale: 0.0 to 3.0 in tenths, 0.6 by default - exactly what its Interface module ships.
     * {@code Render2DEngine} maps it onto the blur it can actually apply (0.6 is the 12px it always used).
     */
    public final Setting<Float> glassBlur = new Setting<>("BlurStrength", 0.6f, 0f, 3f, v -> glass.getValue());
    /** How dark the veil over the blurred backdrop is - low = clear glass, high = smoked glass. */
    public final Setting<Integer> glassDarkness = new Setting<>("GlassDarkness", 178, 0, 240, v -> glass.getValue());
    /**
     * The rest of BK's glass uniforms, on BK's values: distortion 0.3, glare 0.2, chromatic 0.05. They scale the
     * shader's edge refraction, its two diagonal glares and its colour fringe.
     */
    public final Setting<Float> glassDistortion = new Setting<>("GlassDistortion", 0.3f, 0f, 1f, v -> glass.getValue());
    public final Setting<Float> glassGlare = new Setting<>("GlassGlare", 0.2f, 0f, 1f, v -> glass.getValue());
    public final Setting<Float> glassChromatic = new Setting<>("GlassChromatic", 0.05f, 0f, 0.3f, v -> glass.getValue());
    /**
     * One switch for the whole interface instead of one per panel: off gives solid panes everywhere.
     */
    public final Setting<Boolean> liquidGlass = new Setting<>("LiquidGlass", true);
    /**
     * How clear every pane is, 0 (solid) to 100 (as clear as the glass allows). This is the one transparency
     * control the windows, menus, HUD panels and screens all read, so they always match each other.
     */
    public final Setting<Integer> guiTransparency = new Setting<>("GuiTransparency", 55, 0, 100);
    /**
     * BK's other material: the panes stop sampling the world and turn into solid matte black - no blur, no
     * refraction, no tint. Read by {@code Render2DEngine.drawLiquidGlass}, so every window follows one switch.
     */
    public final Setting<Boolean> matte = new Setting<>("Matte", false);
    /**
     * The matte's own shade. BK's interface is black, but a solid pane in graphite, midnight or plum is the same
     * material with a different tint - so the switch and the colour are separate settings.
     */
    public final Setting<ColorSetting> matteColor = new Setting<>("MatteColor",
            new ColorSetting(new Color(4, 4, 6)), v -> matte.getValue());
    public final Setting<Boolean> threeColumns = new Setting<>("3Columns", true);

    /** Edit GUI: Liquid Glass (the frosted window) or Matt (BKClient's solid dark GUI). */
    public enum GuiStyle {LiquidGlass, Matt}

    public final Setting<GuiStyle> guiStyle = new Setting<>("GuiStyle", GuiStyle.LiquidGlass);
    /** Edit GUI: the whole window's size. */
    public final Setting<Float> guiSize = new Setting<>("GuiSize", 1f, 0.75f, 1.3f);

    public ClickGui() {
        super("ClickGui", Module.Category.MISC);
    }

    @Override
    public void onEnable() {
        if(pauseBaritone.getValue() && !fullNullCheck() && ThunderHack.baritone){
            BaritoneAPI.getProvider().getPrimaryBaritone().getCommandManager().execute("pause");
        }
        setGui();
    }

    @Override
    public void onDisable() {
        if(pauseBaritone.getValue() && !fullNullCheck() && ThunderHack.baritone){
            BaritoneAPI.getProvider().getPrimaryBaritone().getCommandManager().execute("resume");
        }
    }

    public void setGui() {
        mc.setScreen(ClickGUI.getClickGui());
    }

    @Override
    public void onUpdate() {
        if (!(ClickGui.mc.currentScreen instanceof ClickGUI))
            disable();
    }

    @EventHandler
    public void onSetting(EventSetting e) {
        try {
            if (e.getSetting() == settingFontScale)
                FontRenderers.sf_medium_mini = FontRenderers.create(settingFontScale.getValue(), "sf_medium");

            if (e.getSetting() == modulesFontScale)
                FontRenderers.sf_medium_modules = FontRenderers.create(modulesFontScale.getValue(), "sf_medium");

        } catch (Exception ignored) {
        }
    }

    public enum colorModeEn {
        Static,
        Sky,
        LightRainbow,
        Rainbow,
        Fade,
        DoubleColor,
        Analogous
    }

    public enum scrollModeEn {
        New,
        Old
    }

    public enum TextSide {
        Left,
        Center
    }

    public enum Gradient {
        UpsideDown,
        LeftToRight,
        both
    }

}

