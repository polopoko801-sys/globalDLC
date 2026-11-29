package thunder.hack;

import com.mojang.logging.LogUtils;
import meteordevelopment.orbit.EventBus;
import meteordevelopment.orbit.IEventBus;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import org.slf4j.Logger;
import thunder.hack.core.Core;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.*;
import thunder.hack.core.hooks.ManagerShutdownHook;
import thunder.hack.utility.ThunderUtility;
import thunder.hack.utility.render.Render2DEngine;

import java.awt.*;
import java.lang.invoke.MethodHandles;

public class ThunderHack implements ModInitializer {
    public static final ModMetadata MOD_META;

    public static final String MOD_ID = "gombal";
    public static final String VERSION = "1.7b2407";
    public static String GITHUB_HASH = "0";
    public static String BUILD_DATE = "1 Jan 1970";

    public static final Logger LOGGER = LogUtils.getLogger();
    public static final Runtime RUNTIME = Runtime.getRuntime();

    public static final boolean baritone = FabricLoader.getInstance().isModLoaded("baritone")
            || FabricLoader.getInstance().isModLoaded("baritone-meteor");

    public static final IEventBus EVENT_BUS = new EventBus();
    public static String[] contributors = new String[32];
    public static Color copy_color = new Color(-1);
    public static KeyListening currentKeyListener;
    public static boolean isOutdated = false;
    public static BlockPos gps_position;
    public static float TICK_TIMER = 1f;
    public static MinecraftClient mc;
    public static long initTime;

    public static Core core = new Core();

    static {
        MOD_META = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow().getMetadata();
    }

    /**
     * Layer 2 is running: config loaded, modules / binds / HUD / commands / menus live. Until then (inject mode)
     * every hook of layer 1 stays inert - see {@link #onInitialize} and {@link thunder.hack.agent.AgentBootstrap}.
     */
    public static volatile boolean active;

    /** Inject mode marker: with this file in the config folder the client starts asleep and waits for the injector. */
    public static final String INJECT_FLAG = "globaldlc-inject.flag";

    /**
     * LAYER 1 - runs at game start, always: only what can't be done later (sound registry, shaders, GUI element
     * renderer) and nothing anyone can see. Without the inject flag layer 2 follows straight away (normal mod).
     */
    @Override
    public void onInitialize() {
        mc = MinecraftClient.getInstance();
        initTime = System.currentTimeMillis();

        BUILD_DATE = ThunderUtility.readManifestField("Build-Timestamp");
        GITHUB_HASH = ThunderUtility.readManifestField("Git-Commit");

        EVENT_BUS.registerLambdaFactory("thunder.hack",
                (lookupInMethod, klass) -> (MethodHandles.Lookup) lookupInMethod.invoke(null, klass, MethodHandles.lookup()));

        // registries freeze after start-up and the renderers are collected once: these can't wait for the injector
        Managers.SOUND.registerSounds();
        Render2DEngine.initShaders();
        // cosmetics (ported from BKClient): GUI preview renderer, asset reload hook, melee tick hook
        thunder.hack.features.cosmetics.render.CosmeticPreviewGui.register();

        if (injectMode()) {
            LOGGER.info("[GlobalDLC] Inject mode: layer 1 loaded, waiting for the injector");
        } else {
            activate();
        }
    }

    public static boolean injectMode() {
        try {
            return java.nio.file.Files.exists(FabricLoader.getInstance().getConfigDir().resolve(INJECT_FLAG));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * LAYER 2 - the client itself: config, modules, managers, panel link. At start-up in normal mode, or later from
     * the injector's agent on the game thread. Runs once.
     */
    public static synchronized void activate() {
        if (active) return;
        long start = System.currentTimeMillis();
        ThunderUtility.syncVersion();
        EVENT_BUS.subscribe(core);

        Managers.init();
        Managers.subscribe();

        WatchReporter.start();
        thunder.hack.core.manager.client.AppLink.start();
        RUNTIME.addShutdownHook(new ManagerShutdownHook());
        active = true;

        LOGGER.info("[GlobalDLC] Layer 2 active in {} ms.", System.currentTimeMillis() - start);
        initTime = System.currentTimeMillis();
    }

    public static boolean isFuturePresent() {
        return FabricLoader.getInstance().getModContainer("future").isPresent();
    }

    public enum KeyListening {
        ClickGui, Search, Sliders, Strings
    }
}