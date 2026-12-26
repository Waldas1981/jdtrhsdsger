package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import net.kyori.adventure.key.Key;
import org.bukkit.Location;
import org.bukkit.Particle;
import net.kyori.adventure.sound.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.SplittableRandom;

/**
 * Sparks crawling over a hammer that is holding Stormcharge.
 *
 * <p>Stormcharge is the one ability with state you cannot see: the counter lives in the item's
 * PDC and only shows up as an action bar line for a second after a hit. A player who has not hit
 * anything for five seconds cannot tell whether their next strike releases the storm. This task is
 * the missing readout - the hammer visibly crackles, and it crackles harder as the counter fills,
 * so the state is legible without opening a menu or reading a number.</p>
 *
 * <p>It is a single repeating task for the whole server rather than one task per player: a hundred
 * players holding a hammer still means one scheduled task, and it exits after the first check when
 * particles are off.</p>
 */
public final class ChargedAuraTask implements Runnable {

    private final ReliquaryPlugin plugin;
    private final SplittableRandom random = new SplittableRandom();

    public ChargedAuraTask(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        ReliquaryConfig config = plugin.config();
        ReliquaryConfig.Effects effects = config.effects;
        if (!effects.particles || !effects.chargedAura) {
            return;
        }
        ReliquaryConfig.Stormcharge charge = config.mjolnir.stormcharge;
        long now = System.currentTimeMillis();

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!ItemTags.is(held, Mjolnir.ID)) {
                continue;
            }
            int charges = ItemTags.charges(held);
            if (charges <= 0 || now - ItemTags.chargedAt(held) > charge.decayMs) {
                continue; // stale counter: the charge has already decayed away
            }
            if (!plugin.canUseAbilities(player)) {
                continue;
            }

            // Roughly where the head of the hammer sits in the main hand.
            Location base = player.getLocation()
                    .add(0.0D, 1.05D, 0.0D)
                    .add(player.getLocation().getDirection().multiply(0.45D));
            int count = Math.min(4, charges);
            for (int i = 0; i < count; i++) {
                Location at = base.clone().add(
                        random.nextDouble(-0.28D, 0.28D),
                        random.nextDouble(-0.12D, 0.22D),
                        random.nextDouble(-0.28D, 0.28D));
                player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 1, 0.02D, 0.02D, 0.02D, 0.01D);
            }

            // One hit from release: announce it with a brighter spark and a low rumble.
            if (charges >= charge.hitsRequired - 1) {
                player.getWorld().spawnParticle(Particle.END_ROD, base, 2, 0.12D, 0.12D, 0.12D, 0.01D);
                if (random.nextInt(4) == 0) {
                    player.getWorld().spawnParticle(Particle.ENCHANT, base, 3, 0.2D, 0.2D, 0.2D, 0.05D);
                }
                if (effects.sounds && random.nextInt(3) == 0) {
                    player.playSound(Sound.sound(Key.key("minecraft:block.beacon.ambient"),
                            Sound.Source.PLAYER, 0.35f, 1.7f));
                }
            }
        }
    }
}
