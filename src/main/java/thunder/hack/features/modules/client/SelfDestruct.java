package thunder.hack.features.modules.client;

import net.minecraft.client.option.KeyBinding;
import thunder.hack.ThunderHack;
import thunder.hack.core.Managers;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.features.modules.misc.AutoBuild;
import thunder.hack.utility.render.Render3DEngine;

import java.util.ArrayList;

/**
 * BK Client's Panic, as "Self Destruct": one press stops GlobalDLC for the rest of this game session.
 *
 * <p>Your config is saved first, exactly as it is (modules on stay on in it), and from then on nothing is saved
 * any more - so turning everything off here never overwrites it. Then every module goes off, our screens close,
 * held keys are released, the camera goes back to you, music / Discord / background work stop and no bind,
 * GUI or HUD of the client reacts until Minecraft is restarted. The installed mod and its files are untouched.
 */
public class SelfDestruct extends Module {
    public SelfDestruct() {
        super("SelfDestruct", Category.CLIENT);
    }

    /** True after the self destruct, until the game restarts: binds, saving and the client's UI stay dead. */
    public static volatile boolean panic;

    @Override
    public void onEnable() {
        activate();
    }

    public static void activate() {
        if (!mc.isOnThread()) {
            mc.execute(SelfDestruct::activate);
            return;
        }
        if (panic) return;

        // 1. save the state as it is now - after this, nothing writes the config any more
        step(() -> Managers.FRIEND.saveFriends());
        step(() -> Managers.CONFIG.save(Managers.CONFIG.getCurrentConfig()));
        step(() -> Managers.WAYPOINT.saveWayPoints());
        step(() -> Managers.MACRO.saveMacro());
        panic = true;

        // 2. stop everything
        step(() -> {
            for (Module m : new ArrayList<>(Managers.MODULE.getEnabledModules()))
                try {
                    m.disable();
                } catch (Throwable ignored) {
                }
        });
        step(() -> {
            AutoBuild.building = false;
            AutoBuild.schematic = null;
            AutoBuild.rebuildQueue();
        });
        step(() -> {
            if (mc.currentScreen != null && mc.currentScreen.getClass().getName().startsWith("thunder.hack"))
                mc.setScreen(null);
        });
        step(() -> {
            KeyBinding.unpressAll();
            if (mc.player != null) mc.setCameraEntity(mc.player);
            if (mc.currentScreen == null && mc.player != null) mc.mouse.lockCursor();
        });
        step(() -> ModuleManager.rpc.disable());
        step(() -> Managers.ASYNC.cancelAll());
        step(() -> {
            Render3DEngine.FILLED_QUEUE.clear();
            Render3DEngine.OUTLINE_QUEUE.clear();
            Render3DEngine.FADE_QUEUE.clear();
            Render3DEngine.FILLED_SIDE_QUEUE.clear();
            Render3DEngine.OUTLINE_SIDE_QUEUE.clear();
            Render3DEngine.DEBUG_LINE_QUEUE.clear();
            Render3DEngine.LINE_QUEUE.clear();
        });
        ThunderHack.LOGGER.info("Self destruct active until Minecraft restart; configuration and installed mod preserved");
    }

    /** Every step on its own: one failing must not leave the client half alive. */
    private static void step(Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            ThunderHack.LOGGER.error("[SelfDestruct] step failed; continuing: {}", t.toString());
        }
    }
}
