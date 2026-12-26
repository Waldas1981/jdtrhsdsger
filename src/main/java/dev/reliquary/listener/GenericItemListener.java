package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.GenericAbilities;
import dev.reliquary.item.CustomItemSpec;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.item.ItemTags;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * Inputs and melee for the sixty data-driven items.
 *
 * <p>Right-click casts the item's ability. The hammer is deliberately excluded - it has ten
 * bespoke abilities of its own and its own listener, and letting both fire would double-cast
 * everything it does.</p>
 */
public final class GenericItemListener implements Listener {

    private final ReliquaryPlugin plugin;

    public GenericItemListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onRightClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack stack = event.getItem();
        if (stack == null) {
            return;
        }
        Player player = event.getPlayer();
        if (ItemTags.is(stack, Mjolnir.ID)) {
            return; // the hammer owns its own right-click
        }
        CustomItemSpec spec = plugin.customItems().of(stack);
        if (spec == null || !spec.hasAbility()) {
            return;
        }
        if (GenericAbilities.use(plugin, player, stack, spec)) {
            event.setCancelled(true); // casting must not also place a block / use an item
        }
    }

    /** The "held damage bonus" every weapon in the set has, from items.yml. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (plugin.guard().isAbilityDamage()) {
            return;
        }
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof LivingEntity)) {
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (ItemTags.is(held, Mjolnir.ID) || !plugin.canUseAbilities(player)) {
            return;
        }
        CustomItemSpec spec = plugin.customItems().of(held);
        if (spec == null || spec.damageBonus() <= 0.0D) {
            return;
        }
        event.setDamage(event.getDamage() + spec.damageBonus());
    }
}
