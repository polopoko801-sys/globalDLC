package thunder.hack.market.event;

import net.minecraft.client.gui.DrawContext;
import thunder.hack.market.event.Event;

public class HudRenderEvent extends Event {
   private final DrawContext context;
   private final float tickDelta;

   public DrawContext getContext() {
      return this.context;
   }

   public float getTickDelta() {
      return this.tickDelta;
   }

   public HudRenderEvent(DrawContext context, float tickDelta) {
      this.context = context;
      this.tickDelta = tickDelta;
   }
}
