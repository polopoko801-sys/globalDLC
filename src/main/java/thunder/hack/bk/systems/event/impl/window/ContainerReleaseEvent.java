package thunder.hack.bk.systems.event.impl.window;

import thunder.hack.bk.systems.event.Event;

public class ContainerReleaseEvent extends Event {
   private final float x;
   private final float y;
   private final int button;

   public float getX() {
      return this.x;
   }

   public float getY() {
      return this.y;
   }

   public int getButton() {
      return this.button;
   }

   public ContainerReleaseEvent(float x, float y, int button) {
      this.x = x;
      this.y = y;
      this.button = button;
   }
}
