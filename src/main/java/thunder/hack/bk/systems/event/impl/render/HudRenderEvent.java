package thunder.hack.bk.systems.event.impl.render;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.bk.systems.event.Event;

public class HudRenderEvent extends Event {
    private final DrawContext context;
    private final float tickDelta;

    public HudRenderEvent(DrawContext context, float tickDelta) {
        this.context = context;
        this.tickDelta = tickDelta;
    }

    public DrawContext getContext() {
        return context;
    }

    public float getTickDelta() {
        return tickDelta;
    }
}
