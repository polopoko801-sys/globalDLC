package thunder.hack.bk.systems.event.impl.player;

import thunder.hack.bk.systems.event.Event;

/** BK's movement input event, as far as AutoMarket's anti-AFK jump uses it. */
public class InputEvent extends Event {
    private boolean jump;

    public InputEvent(boolean jump) {
        this.jump = jump;
    }

    public boolean isJump() {
        return jump;
    }

    public void setJump(boolean jump) {
        this.jump = jump;
    }
}
