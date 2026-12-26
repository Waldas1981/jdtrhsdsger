package dev.reliquary.service;

/**
 * Marks damage that came from a Reliquary ability.
 *
 * <p>Without this, the thrown hammer's damage would itself count as a melee hit and build
 * Stormcharge, which lets a player charge the passive by throwing instead of fighting. Depth is
 * tracked rather than a boolean because ability damage can nest (lightning hitting several
 * entities, each of which fires an EntityDamageEvent).</p>
 */
public final class AbilityGuard {

    private int depth;

    public void enter() {
        depth++;
    }

    public void exit() {
        if (depth > 0) {
            depth--;
        }
    }

    public boolean isAbilityDamage() {
        return depth > 0;
    }
}
