package thunder.hack.market.event;

import thunder.hack.market.event.EventCancellable;
import net.minecraft.network.packet.Packet;

public class ReceivePacketEvent extends EventCancellable {
   private final Packet<?> packet;

   public Packet<?> getPacket() {
      return this.packet;
   }

   public ReceivePacketEvent(Packet<?> packet) {
      this.packet = packet;
   }
}
