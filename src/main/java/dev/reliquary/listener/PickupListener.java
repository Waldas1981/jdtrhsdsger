package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * The "Worthy" rule.
 *
 * <p>Only the owner can lift Mjölnir. After the owner dies the item is unclaimed for
 * {@code worthy.claim-window-ms}, then the next player to pick it up becomes the new owner - the
 * hammer changes hands instead of being locked to one account forever.</p>
 */
public final class PickupListener implements Listener {

    private final ReliquaryPlugin plugin;

    public PickupListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(PlayerAttemptPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        if (!ItemTags.is(stack, Mjolnir.ID)) {
            return;
        }

        Player player = event.getPlayer();
        if (player.hasPermission("reliquary.bypass.worthy")) {
            return;
        }

        UUID owner = ItemTags.ownerId(stack);
        if (owner == null || owner.equals(player.getUniqueId())) {
            if (owner == null) {
                ItemTags.setOwner(stack, player.getUniqueId());
                announceNewOwner(player);
            }
            return;
        }

        long claimableAt = ItemTags.claimableAt(stack);
        if (claimableAt > 0 && System.currentTimeMillis() >= claimableAt) {
            ItemTags.setOwner(stack, player.getUniqueId());
            ItemTags.setClaimableAt(stack, 0L);
            event.getItem().setItemStack(stack);
            announceNewOwner(player);
            return;
        }

        event.setCancelled(true);
        player.sendActionBar(Component.text("Mjölnir refuses you.", NamedTextColor.DARK_AQUA));
    }

    private void announceNewOwner(Player player) {
        plugin.getServer().broadcast(Component.text("Mjölnir has chosen ", NamedTextColor.AQUA)
                .append(Component.text(player.getName(), NamedTextColor.WHITE))
                .append(Component.text(".", NamedTextColor.AQUA)));
        plugin.getLogger().info(player.getName() + " is now the owner of Mjolnir");
    }
}
