package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Stamps the claim window on a dropped Mjölnir.
 *
 * <p>Without this the item would be liftable the instant the owner dies, which turns every kill
 * into an instant steal. With it, the hammer sits for the configured window and then chooses a new
 * owner - a deliberate, announced hand-over instead of a scramble.</p>
 */
public final class DeathListener implements Listener {

    private final ReliquaryPlugin plugin;

    public DeathListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        long claimableAt = System.currentTimeMillis() + plugin.config().claimWindowMs;
        boolean stamped = false;

        for (ItemStack drop : event.getDrops()) {
            if (ItemTags.is(drop, Mjolnir.ID)) {
                ItemTags.setClaimableAt(drop, claimableAt);
                stamped = true;
            }
        }
        if (!stamped) {
            return;
        }

        event.getEntity().sendMessage(Component.text(
                "Mjölnir will lie unclaimed for " + (plugin.config().claimWindowMs / 1000L) + "s.",
                NamedTextColor.GRAY));
        plugin.disarm().clear(event.getEntity().getUniqueId());
        plugin.cooldowns().clear(event.getEntity().getUniqueId());
    }
}
