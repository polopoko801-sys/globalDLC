package thunder.hack.features.modules.combat;

import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import thunder.hack.setting.Setting;
import thunder.hack.setting.impl.SettingGroup;

/**
 * Kilaura for the mace: the same engine - targeting, rotations, ray-trace, crits, movement, shield breaker,
 * TargetHUD and TargetESP - but it only ever aims and hits with a mace. The sword / axe weapon options are
 * replaced by mace ones: switch to the mace in the hotbar, and optionally hit only as a smash (after a fall).
 */
public final class MaceAura extends Kilaura {
    public MaceAura() {
        super("MaceAura");
        // the sword / axe weapon options make no sense here: the mace options below replace them
        noSlotSwitch.setValue(false);
        autoWeapon.setValue(false);
        noSlotSwitch.setVisibility(v -> false);
        autoWeapon.setVisibility(v -> false);
        weaponOnly.setVisibility(v -> false);
        autoSword.setVisibility(v -> false);
        autoSwordBack.setVisibility(v -> false);
        // a mace hits once per charge: a full charge by default, from a little further for a smash out of the air
        attackCoolDown.setValue(1.0f);
    }

    public final Setting<SettingGroup> gMace = new Setting<>("Mace", new SettingGroup(true, 0));
    /** Switches to the mace in the hotbar when another item is in hand. */
    public final Setting<Boolean> autoMace = new Setting<>("Auto Mace", true).addToGroup(gMace);
    /** Back to the previous slot once there is no target. */
    public final Setting<Boolean> switchBack = new Setting<>("Switch Back", true, v -> autoMace.getValue()).addToGroup(gMace);
    /** Hits only while falling, so every hit is a smash (its bonus grows with the fall). */
    public final Setting<Boolean> smashOnly = new Setting<>("Smash Only", false).addToGroup(gMace);
    public final Setting<Float> minFall = new Setting<>("Min Fall", 1.5f, 0.1f, 10f, v -> smashOnly.getValue()).addToGroup(gMace);

    private int previousSlot = -1;

    private int maceSlot() {
        for (int i = 0; i < 9; i++)
            if (mc.player.getInventory().getStack(i).isOf(Items.MACE)) return i;
        return -1;
    }

    private static boolean isMace(ItemStack stack) {
        return stack.isOf(Items.MACE);
    }

    @Override
    protected boolean weaponAllowed() {
        // aims and hits only with the mace - or while Auto Mace is about to take it out
        return isMace(mc.player.getMainHandStack()) || autoMace.getValue() && maceSlot() != -1;
    }

    @Override
    protected boolean shouldSwitchWeapon() {
        boolean need = autoMace.getValue() && !isMace(mc.player.getMainHandStack()) && maceSlot() != -1;
        if (need && previousSlot == -1) previousSlot = mc.player.getInventory().getSelectedSlot();
        return need;
    }

    @Override
    protected int weaponSlot() {
        int slot = maceSlot();
        return slot != -1 ? slot : mc.player.getInventory().getSelectedSlot();
    }

    @Override
    protected boolean attackAllowed() {
        if (!isMace(mc.player.getMainHandStack())) return false;
        if (smashOnly.getValue())
            return !mc.player.isOnGround() && mc.player.getVelocity().y < 0 && mc.player.fallDistance >= minFall.getValue();
        return true;
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        // no target any more: give back the slot that was in hand before the mace came out
        if (switchBack.getValue() && previousSlot != -1 && getTarget() == null && mc.player != null) {
            if (previousSlot != mc.player.getInventory().getSelectedSlot()) {
                mc.player.getInventory().setSelectedSlot(previousSlot);
                sendPacket(new net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket(previousSlot));
            }
            previousSlot = -1;
        }
    }

    @Override
    public void onDisable() {
        previousSlot = -1;
        super.onDisable();
    }
}
