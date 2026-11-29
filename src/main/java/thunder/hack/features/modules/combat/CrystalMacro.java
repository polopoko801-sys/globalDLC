package thunder.hack.features.modules.combat;

import net.minecraft.block.Blocks;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import thunder.hack.features.modules.Module;
import thunder.hack.setting.Setting;
import thunder.hack.utility.Timer;
import thunder.hack.utility.player.InventoryUtility;
import thunder.hack.utility.player.SearchInvResult;

/**
 * The crystal macro: while the use button is held, the crystal you are aiming at is placed and popped.
 *
 * <p>One pass does one thing, in this order: break a crystal already standing on the aimed block, or - when
 * there is none - place one. That order is the whole trick. Placing and then breaking in the same pass looks
 * right in code but usually finds nothing to hit, because the crystal exists client-side only from the next
 * tick; the result was a macro that placed crystal after crystal and never set one off. Breaking first turns
 * the hold into place, pop, place, pop, and the same-pass break is kept for servers fast enough to spawn the
 * entity before the next update.
 *
 * <p>Only obsidian and bedrock accept a crystal, so anything else under the crosshair is ignored rather than
 * sent as a failed placement. A screen being open stops it: this fires on the game's input, not in menus.
 */
public final class CrystalMacro extends Module {
    public CrystalMacro() {
        super("CrystalMacro", Category.COMBAT);
    }

    /** Between passes, in milliseconds - 0 is every tick, which is what a macro wants. */
    private final Setting<Integer> delay = new Setting<>("Delay", 0, 0, 500);
    /** Only break crystals, never place one - useful when the crystals are already down. */
    private final Setting<Boolean> popOnly = new Setting<>("PopOnly", false);

    private final Timer timer = new Timer();

    @Override
    public void onUpdate() {
        if (fullNullCheck() || mc.currentScreen != null) return;
        if (!mc.options.useKey.isPressed()) return;
        if (!timer.passedMs(delay.getValue())) return;

        if (pass()) timer.reset();
    }

    private boolean pass() {
        if (mc.crosshairTarget == null) return false;

        // Aiming at a crystal that is already standing gives an ENTITY hit, not a block hit - and the macro
        // only ever looked at block hits, so holding the button at a crystal did nothing at all. That is the
        // "it does not pop" case; the crystal under the crosshair is hit directly.
        if (mc.crosshairTarget instanceof EntityHitResult entityHit
                && entityHit.getEntity() instanceof EndCrystalEntity standing) {
            attack(standing);
            return true;
        }

        if (!(mc.crosshairTarget instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return false;

        BlockPos pos = hit.getBlockPos();
        BlockState base = mc.world.getBlockState(pos);
        if (!base.isOf(Blocks.OBSIDIAN) && !base.isOf(Blocks.BEDROCK)) return false;

        if (breakAbove(pos)) return true;
        if (popOnly.getValue()) return false;

        SearchInvResult crystal = InventoryUtility.findItemInHotBar(Items.END_CRYSTAL);
        if (!crystal.found()) return false;
        crystal.switchTo();

        // Always place against the TOP face. Looking at the side of the obsidian produced a side hit, and a
        // crystal cannot be placed on a side face: the click went out and nothing appeared, which read as the
        // macro being broken while the crosshair was simply pointing at the wrong part of the block.
        BlockHitResult top = new BlockHitResult(
                new Vec3d(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), Direction.UP, pos, false);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, top);
        mc.player.swingHand(Hand.MAIN_HAND);

        breakAbove(pos);
        return true;
    }

    /** One left-click on a crystal. */
    private void attack(EndCrystalEntity crystal) {
        mc.interactionManager.attackEntity(mc.player, crystal);
        mc.player.swingHand(Hand.MAIN_HAND);
    }

    /** Breaks the crystal standing on the block at {@code pos}, if there is one. */
    private boolean breakAbove(BlockPos pos) {
        Box above = new Box(pos.up());
        for (Entity entity : mc.world.getEntities()) {
            if (!(entity instanceof EndCrystalEntity)) continue;
            if (!entity.getBoundingBox().intersects(above)) continue;

            attack((EndCrystalEntity) entity);
            return true;
        }
        return false;
    }
}
