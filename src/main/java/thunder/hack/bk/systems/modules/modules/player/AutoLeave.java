package thunder.hack.bk.systems.modules.modules.player;

/** BK's AutoLeave stash flag; this client has no stash flow, so AutoMarket is never paused by it. */
public final class AutoLeave {
    private AutoLeave() {
    }

    public static boolean isStashing() {
        return false;
    }
}
