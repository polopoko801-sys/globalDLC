package thunder.hack.bk.systems.event.impl.window;

import thunder.hack.bk.systems.event.EventCancellable;

public class KeyPressEvent extends EventCancellable {
   private final int action;
   private final int key;

   public int getAction() {
      return this.action;
   }

   public int getKey() {
      return this.key;
   }

   public KeyPressEvent(int action, int key) {
      this.action = action;
      this.key = key;
   }
}
