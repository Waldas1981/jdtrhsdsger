package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.bounty.BountyService;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import net.kyori.adventure.sound.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Everything that happens when a player dies: the hammer's claim window, and bounty settlement.
 *
 * <p>Two separate systems meet here and neither may starve the other - a player can die without
 * dropping a hammer and still have a price on their head, and a hammer can drop with no bounty
 * anywhere. The old version returned early as soon as no Mjölnir drop was found, which would have
 * silently swallowed every bounty payout the day it was added.</p>
 */
public final class DeathListener implements Listener {

    private static final Sound PAYOUT_SOUND =
            Sound.sound(Key.key("minecraft:entity.player.levelup"), Sound.Source.PLAYER, 1.0f, 1.1f);
    private static final Sound STORM_KILL_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 1.0f, 1.3f);

    private final ReliquaryPlugin plugin;

    public DeathListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        settleBounties(victim, victim.getKiller());
        stampClaimWindow(event, victim);
    }

    /** Pays out every contract on the victim and announces it to the server. */
    private void settleBounties(Player victim, Player killer) {
        BountyService.Payout payout = plugin.bounties().settle(victim, killer);
        if (payout.isEmpty() || killer == null) {
            return;
        }

        // "Killed with the hammer" is read from the killer's main hand at the moment of death. It is
        // a cosmetic flag, so an approximate check is honest: it decides a sound and a lightning
        // effect, never the size of the payout.
        boolean stormKill = ItemTags.is(killer.getInventory().getItemInMainHand(), Mjolnir.ID);

        String line = "&b&lBOUNTY &8| &f" + killer.getName() + " &7collected &b" + payout.levels()
                + " levels &7for killing &f" + victim.getName()
                + (stormKill ? " &8(&7claimed with Mjölnir&8)" : "");
        Component message = Text.of(line);

        if (plugin.config().bounties.broadcast) {
            for (Player online : plugin.getServer().getOnlinePlayers()) {
                online.sendMessage(message);
            }
        } else {
            killer.sendMessage(message);
            victim.sendMessage(message);
        }

        Location where = victim.getLocation();
        if (plugin.config().effects.particles) {
            where.getWorld().spawnParticle(Particle.ELECTRIC_SPARK,
                    where.clone().add(0.0D, 1.0D, 0.0D), 30, 0.6D, 0.8D, 0.6D, 0.15D);
            where.getWorld().spawnParticle(Particle.END_ROD,
                    where.clone().add(0.0D, 1.0D, 0.0D), 12, 0.4D, 0.6D, 0.4D, 0.05D);
        }
        if (plugin.config().effects.sounds) {
            killer.playSound(stormKill ? STORM_KILL_SOUND : PAYOUT_SOUND);
        }
        if (stormKill) {
            where.getWorld().strikeLightningEffect(where);
            killer.sendMessage(Text.of("&7Mjölnir answered the contract."));
        }
        plugin.getLogger().info("Bounty paid: " + killer.getName() + " collected " + payout.levels()
                + " levels from " + payout.contracts() + " contract(s) on " + victim.getName()
                + (stormKill ? " (with Mjolnir)" : ""));
    }

    /**
     * Stamps the claim window on a dropped Mjölnir.
     *
     * <p>Without this the item would be liftable the instant the owner dies, which turns every kill
     * into an instant steal. With it, the hammer sits for the configured window and then chooses a
     * new owner - a deliberate, announced hand-over instead of a scramble.</p>
     */
    private void stampClaimWindow(PlayerDeathEvent event, Player victim) {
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

        victim.sendMessage(Component.text(
                "Mjölnir will lie unclaimed for " + (plugin.config().claimWindowMs / 1000L) + "s.",
                NamedTextColor.GRAY));
        plugin.disarm().clear(victim.getUniqueId());
        plugin.cooldowns().clear(victim.getUniqueId());
    }
}
