package thunder.hack.bk.systems.event;


public class EventCancellable extends Event {
   private boolean cancelled;

   public void cancel() {
      this.cancelled = true;
   }

   public boolean isCancelled() {
      return this.cancelled;
   }
}
