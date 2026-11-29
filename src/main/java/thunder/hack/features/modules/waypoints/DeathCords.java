package thunder.hack.features.modules.waypoints;

import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.text.Text;
import thunder.hack.core.manager.client.ModuleManager;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;

import java.util.UUID;

/** BKClient's Death Cords: on death prints where you died and (optionally) marks it as the "Death" waypoint. */
public final class DeathCords extends Module {
    public DeathCords() {
        super("DeathCords", Category.WAYPOINTS);
    }

    private final Setting<Boolean> createWaypoint = new Setting<>("CreateWaypoint", true);
    private boolean armed = true;

    @Override
    public void onUpdate() {
        if (!(mc.currentScreen instanceof DeathScreen)) {
            armed = true;
            return;
        }
        if (!armed) return;
        armed = false;

        double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
        mc.player.sendMessage(Text.literal("Death coordinates: " + (int) x + " " + (int) y + " " + (int) z), false);
        if (!createWaypoint.getValue()) return;

        String scope = Waypoints.scope(), dimension = Waypoints.dimension();
        if (scope.isEmpty()) return;
        try {
            WaypointStore.INSTANCE.removeByName(scope, dimension, "Death");
            WaypointStore.INSTANCE.put(new WaypointStore.Point(UUID.randomUUID().toString(), scope, dimension, "Death",
                    x, y, z, 0xFFFCA5A5, true));
            ModuleManager.waypoints.refresh();
            if (!ModuleManager.waypoints.isEnabled()) ModuleManager.waypoints.enable();
        } catch (Exception failure) {
            mc.player.sendMessage(Text.literal("DeathCords: could not save the waypoint."), false);
        }
    }
}
