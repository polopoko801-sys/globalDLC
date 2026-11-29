package thunder.hack.market.util;

import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.collection.DefaultedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Numer wersji kontenera, który klient musi wysłać w ClickSlotC2SPacket. */
@Mixin(ScreenHandler.class)
public interface ScreenHandlerAccessor {
    @Accessor("revision")
    int getRevision();

    @Accessor("slots")
    DefaultedList<Slot> getSlots();
}
