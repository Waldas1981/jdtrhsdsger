package dev.reliquary.service;

import dev.reliquary.ReliquaryPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.Locale;

/**
 * The single door every point of Reliquary damage goes through.
 *
 * <p>Before this existed, seven call sites across the hammer and three ability tasks each called
 * {@code victim.damage(...)} themselves. That is fine until damage needs a rule - and Storm Marks are
 * a rule: a marked target takes extra damage from Mjolnir, and every hit that lands re-marks it. With
 * the logic copied into seven places, the one site somebody forgets becomes the strongest ability in
 * the plugin, and nobody ever notices.
 *
 * <p>Callers are still responsible for the {@link AbilityGuard} (so ability damage does not feed the
 * Stormcharge passive) - that stays at the call site because only the caller knows whether a hit is
 * an ability or a swing.</p>
 */
public final class StormDamage {

    private StormDamage() {
    }

    /**
     * Deals {@code amount} to {@code target}, scaled by the target's Storm Mark multiplier, then adds
     * one mark stack for the source.
     *
     * @return the damage actually applied before armour, or {@code 0} if nothing happened
     */
    public static double hurt(ReliquaryPlugin plugin, Player source, LivingEntity target, double amount) {
        if (source == null || target == null || amount <= 0.0D || target.isDead()) {
            return 0.0D;
        }
        double scaled = amount * plugin.marks().multiplier(target);
        target.damage(scaled, source);
        int stacks = plugin.marks().apply(target, source.getUniqueId());
        number(plugin, target, scaled, stacks);
        return scaled;
    }

    /**
     * The floating number over a hit.
     *
     * <p>Colour carries the information the number alone does not: aqua for a normal hammer hit,
     * white when the hit landed on an already-marked target (so the player can see the mark paying
     * off), and it prints the mark stack count once there is one.</p>
     */
    private static void number(ReliquaryPlugin plugin, LivingEntity target, double damage, int stacks) {
        if (!plugin.config().effects.damageNumbers || damage <= 0.0D) {
            return;
        }
        Location where = target.getLocation().add(0.0D, target.getHeight() + 0.35D, 0.0D);
        String text = String.format(Locale.ROOT, "%.1f", damage);
        Component label = Component.text(text,
                        stacks > 1 ? NamedTextColor.WHITE : NamedTextColor.AQUA)
                .append(stacks > 1 ? Component.text(" x" + stacks, NamedTextColor.DARK_AQUA)
                        : Component.empty());
        plugin.floatingText().show(where, label);
    }

    /**
     * Damage that must <em>not</em> re-mark its target - used by the mark discharge itself, so a
     * discharge that kills two bystanders cannot cascade into an unbounded chain of discharges.
     */
    public static void hurtWithoutMarking(Player source, LivingEntity target, double amount) {
        if (source == null || target == null || amount <= 0.0D || target.isDead()) {
            return;
        }
        target.damage(amount, source);
    }
}
