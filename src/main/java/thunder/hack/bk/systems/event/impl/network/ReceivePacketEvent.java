package thunder.hack.bk.systems.event.impl.network;

import thunder.hack.bk.systems.event.EventCancellable;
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
