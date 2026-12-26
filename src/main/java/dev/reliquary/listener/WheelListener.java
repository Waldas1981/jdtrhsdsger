package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.AbilityWheel;
import dev.reliquary.item.ItemTags;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Turns sneak + a hotbar key into a wheel cast.
 *
 * <p>Two rules make this safe to run on a live server:</p>
 * <ul>
 *   <li><b>Sneak is required.</b> A plain number key is the hotbar, always. The wheel never eats
 *       inventory movement, so a player cannot get stuck holding a slot they did not choose.</li>
 *   <li><b>Only Reliquary items arm the wheel.</b> Sneak + number with a shovel in hand is still a
 *       sneak + number.</li>
 * </ul>
 *
 * <p>When a cast does fire the slot change is cancelled <em>and</em> the previous slot is left
 * alone, so the item the player was holding stays in hand and the cooldown is spent on the ability
 * rather than on a silent hotbar swap.</p>
 */
public final class WheelListener implements Listener {

    private final ReliquaryPlugin plugin;

    public WheelListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        if (!plugin.config().mjolnir.wheelEnabled) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.isSneaking()) {
            return; // plain hotbar keys stay plain hotbar keys
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (ItemTags.id(held) == null) {
            return; // the wheel only listens for Reliquary items
        }
        AbilityWheel wheel = plugin.wheel();
        int slot = event.getNewSlot() + 1; // hotbar slots are 0-8, binds are 1-9
        AbilityWheel.Ability ability = wheel.at(wheel.page(player.getUniqueId()), slot);
        if (ability == null) {
            return; // empty slot: let the hotbar do what it normally does
        }
        if (wheel.cast(player, held, ability)) {
            event.setCancelled(true);
            player.getInventory().setHeldItemSlot(event.getPreviousSlot());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.wheel().forget(event.getPlayer().getUniqueId());
    }
}
