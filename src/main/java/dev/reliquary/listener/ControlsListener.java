package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.StormDiveTask;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;

/**
 * The extra "buttons" that are not mouse clicks.
 *
 * <p>Vanilla gives a plugin only a handful of inputs, so the rest of the kit is bound to the keys
 * every player already has: <b>F</b> (swap hands) and <b>Q</b> (drop item). Both are cancelled
 * before the vanilla behaviour happens, which is why the hammer cannot be dropped with Q while
 * those bindings are on - see {@code items.mjolnir.controls} in config.yml, both can be turned off,
 * and the hammer can always be dragged out of the inventory instead.</p>
 */
public final class ControlsListener implements Listener {

    private final ReliquaryPlugin plugin;

    public ControlsListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * F is the storm key. The hammer reads it differently depending on what the player is doing:
     *
     * <pre>
     *   F                    Skyward (flight)
     *   Sneak + F            Thunder Dash
     *   Sprint + F           Ragnarok
     *   Sneak + Sprint + F   Thunder Avatar
     *   F (no hammer in hand) Summon Mjolnir back to you
     * </pre>
     *
     * Sprint is the modifier that keeps the two ultimates on the same key without ever colliding
     * with the two utilities, and every one of them is listed in the item's own lore.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!plugin.config().mjolnir.useSwapKey) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack main = player.getInventory().getItemInMainHand();
        if (!ItemTags.is(main, Mjolnir.ID)) {
            // No hammer in hand: F can become the summon. Only swallow the keypress if the summon
            // actually fired - cancelling F for every player who is not holding Mjolnir would break
            // ordinary off-hand swapping for the whole server.
            if (!player.isSneaking() && plugin.items().get(Mjolnir.ID) instanceof Mjolnir idle) {
                if (idle.summon(player)) {
                    event.setCancelled(true);
                }
            }
            return; // a hammer in the off-hand may still be swapped normally
        }
        if (!(plugin.items().get(Mjolnir.ID) instanceof Mjolnir mjolnir)) {
            return;
        }
        event.setCancelled(true);
        if (player.isSprinting() && player.isSneaking()) {
            mjolnir.avatar(player, main);
        } else if (player.isSprinting()) {
            mjolnir.ragnarok(player, main);
        } else if (player.isSneaking()) {
            mjolnir.dash(player, main);
        } else {
            mjolnir.skyward(player, main);
        }
    }

    /**
     * Q is the strike key: Q = Storm Ward, sneak + Q = Chain Lightning, sprint + Q = Meteor.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!plugin.config().mjolnir.useDropKey) {
            return;
        }
        ItemStack dropped = event.getItemDrop().getItemStack();
        if (!ItemTags.is(dropped, Mjolnir.ID)) {
            return;
        }
        if (!(plugin.items().get(Mjolnir.ID) instanceof Mjolnir mjolnir)) {
            return;
        }
        Player player = event.getPlayer();
        event.setCancelled(true);

        ItemStack main = player.getInventory().getItemInMainHand();
        if (!ItemTags.is(main, Mjolnir.ID)) {
            main = dropped; // dropped from the off-hand: use the stack we were given
        }
        if (player.isSneaking()) {
            mjolnir.chainLightning(player, main);
        } else if (player.isSprinting()) {
            mjolnir.meteor(player, main);
        } else {
            mjolnir.ward(player, main);
        }
    }

    /** Sneak in mid-air (already falling) = Storm Dive. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        if (!event.isSneaking()) {
            return;
        }
        Player player = event.getPlayer();
        if (player.isOnGround() || player.isInWater() || player.isInsideVehicle() || player.isFlying()) {
            return;
        }
        // Only a real fall counts: sneaking on the way up (jump, leap) must not eat the dive.
        if (player.getVelocity().getY() > -0.05D && player.getFallDistance() < 1.0F) {
            return;
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        if (!ItemTags.is(main, Mjolnir.ID)) {
            return;
        }
        if (plugin.items().get(Mjolnir.ID) instanceof Mjolnir mjolnir) {
            mjolnir.dive(player, main);
        }
    }

    /** Never leave a flight or a timed buff behind when the player leaves. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cleanup(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        cleanup(event.getEntity());
    }

    private void cleanup(Player player) {
        plugin.flight().revoke(player);
        plugin.flags().clear(player.getUniqueId());
        StormDiveTask.cancel(player);
    }
}
