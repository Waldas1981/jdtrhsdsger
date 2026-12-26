package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.inventory.ItemStack;

/** Melee bonus damage and Stormcharge. */
public final class CombatListener implements Listener {

    private final ReliquaryPlugin plugin;

    public CombatListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (plugin.guard().isAbilityDamage()) {
            return; // ability damage must not feed the passive
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity victim)) {
            return;
        }

        ItemStack stack = attacker.getInventory().getItemInMainHand();
        if (!ItemTags.is(stack, Mjolnir.ID)) {
            return;
        }
        if (!plugin.canUseAbilities(attacker)) {
            return;
        }
        if (!(plugin.items().get(Mjolnir.ID) instanceof Mjolnir mjolnir)) {
            return;
        }

        double bonus = plugin.config().mjolnir.damageBonus;
        if (bonus > 0) {
            event.setDamage(event.getDamage() + bonus);
        }

        if (attacker.isSneaking()) {
            // sneak-attack is Ground Slam, not a charge: two different intents, two different buttons
            mjolnir.slam(attacker, stack, victim);
            attacker.getInventory().setItemInMainHand(stack);
            return;
        }

        // Every landed swing marks the target. Applied after the damage above so the hit that
        // applies a mark does not also benefit from it - otherwise the ramp would start at stack 1.
        plugin.marks().apply(victim, attacker.getUniqueId());

        mjolnir.addCharge(attacker, stack, victim);
        // addCharge mutates the stack's data; write it back so the client sees the new charges
        attacker.getInventory().setItemInMainHand(stack);
    }
}
