package thunder.hack.injection.accesors;

import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** BKClient's HandledScreenAccessor, for the ported AutoMarket. */
@Mixin(HandledScreen.class)
public interface BkHandledScreenAccessor {
    @Accessor("x")
    int getX();

    @Accessor("y")
    int getY();

    @Accessor("backgroundWidth")
    int getBackgroundWidth();

    @Accessor("backgroundHeight")
    int getBackgroundHeight();

    /** The slot vanilla highlights under the cursor (updated every frame while the screen draws). */
    @Accessor("focusedSlot")
    net.minecraft.screen.slot.Slot getFocusedSlot();
}
