package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.TimedFlags;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * The defensive half of the kit: Storm Ward, dive/leap fall immunity and the dash i-frames.
 *
 * <p>All three are plain multipliers or cancellations on the damage event, not potion effects, so
 * they cannot be seen through the inventory (no Resistance icon giving the game away), they stack
 * with nothing, and turning the ability off in config takes effect immediately.</p>
 */
public final class ProtectionListener implements Listener {

    private final ReliquaryPlugin plugin;

    public ProtectionListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        TimedFlags flags = plugin.flags();

        if (event.getCause() == EntityDamageEvent.DamageCause.FALL
                && flags.active(player.getUniqueId(), TimedFlags.FALL_IMMUNITY)) {
            event.setCancelled(true);
            return;
        }
        if (flags.active(player.getUniqueId(), TimedFlags.DASH_IMMUNITY)) {
            event.setCancelled(true);
            return;
        }
        if (flags.active(player.getUniqueId(), TimedFlags.WARD)) {
            double multiplier = plugin.config().mjolnir.ward.damageMultiplier;
            event.setDamage(event.getDamage() * multiplier);
        }
    }
}
