package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Turns right-click into abilities.
 *
 * <p>The two things that go wrong in almost every custom-item plugin are handled here explicitly:
 * the event fires once per hand (so off-hand is ignored), and it fires again for
 * {@code RIGHT_CLICK_BLOCK} (so the vanilla item use and the block interaction are both denied
 * before the ability runs, otherwise the ability fires twice and the cooldown is wasted).</p>
 */
public final class UseListener implements Listener {

    private final ReliquaryPlugin plugin;

    public UseListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return; // main hand only: this is what stops the ability firing twice
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        ItemStack stack = player.getInventory().getItemInMainHand();
        String id = ItemTags.id(stack);
        if (id == null) {
            return;
        }
        if (Mjolnir.ID.equals(id) && !player.hasPermission("reliquary.item.mjolnir")) {
            return;
        }

        // Take control of the interaction before doing anything else.
        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);

        if (Mjolnir.ID.equals(id) && plugin.items().get(id) instanceof Mjolnir mjolnir) {
            if (player.isSneaking()) {
                mjolnir.stormcall(player, stack);
            } else if (player.isSprinting() && player.isOnGround()) {
                mjolnir.leap(player, stack);
            } else {
                mjolnir.throwHammer(player, stack);
            }
        }
    }
}
