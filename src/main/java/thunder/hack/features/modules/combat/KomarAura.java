package thunder.hack.features.modules.combat;

/**
 * Komar's own aura: the Kilaura engine (targeting, rotations, ray-trace, hits) as a separate, hidden instance.
 * It is not in the module list - Komar turns it on while gliding and off on landing, and copies its "Aura"
 * settings into it every tick. Your own Kilaura module stays exactly as you set it.
 */
public final class KomarAura extends Kilaura {
    public KomarAura() {
        super("Komar Aura");
        // on an elytra there is no crit and no ground movement: hit on cooldown, never touch the slot or movement
        smartCrits.setValue(false);
        onlyCrit.setValue(false);
        noSlotSwitch.setValue(true);
        autoWeapon.setValue(false);
        autoSword.setValue(false);
        strafeMode.setValue(StrafeMode.Off);
        autoJump.setValue(false);
        pullDown.setValue(false);
        autoDisable.setValue(false);
    }
}
