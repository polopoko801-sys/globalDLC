package thunder.hack.core.hooks;

import thunder.hack.core.Managers;

public class ManagerShutdownHook extends Thread {
    @Override
    public void run() {
        // after a self destruct the config was saved as it was - saving now would store "everything off"
        if (thunder.hack.features.modules.client.SelfDestruct.panic) return;
        Managers.FRIEND.saveFriends();
        Managers.CONFIG.save(Managers.CONFIG.getCurrentConfig());
        Managers.WAYPOINT.saveWayPoints();
        Managers.MACRO.saveMacro();
        Managers.PROXY.saveProxies();
        Managers.ADDON.shutDown();
    }
}
