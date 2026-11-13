package thunder.hack.injection.accesors;

import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.collection.DefaultedList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** BKClient's ScreenHandlerAccessor, for the ported AutoMarket. */
@Mixin(ScreenHandler.class)
public interface BkScreenHandlerAccessor {
    @Accessor("trackedStacks")
    DefaultedList<ItemStack> getTrackedStacks();

    @Accessor("revision")
    int getRevision();

    @Accessor("slots")
    DefaultedList<Slot> getSlots();
}
