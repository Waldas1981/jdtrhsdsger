package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.StormArcs;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.service.StormDamage;
import dev.reliquary.service.StormMarks;
import dev.reliquary.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Storm Mark discharge: a marked enemy that dies arcs into everything around it.
 *
 * <p>This is what makes the marks a mechanic instead of a damage number. Hit a group, mark two of
 * them, kill one - the corpse detonates into lightning that damages the rest, and every kill like
 * that tops up the killer's Stormcharge. It rewards hitting the same target repeatedly instead of
 * spreading damage, which is the opposite of how a vanilla axe fight works.</p>
 *
 * <p>Deliberate limits, because an unbounded chain would clear a farm:</p>
 * <ul>
 *   <li>The discharge damage never marks, so it cannot cascade ({@link StormDamage#hurtWithoutMarking}).</li>
 *   <li>It needs a player killer: a mob kill or a fall does not discharge.</li>
 *   <li>The killer must be in a world where abilities are allowed, so the arc respects
 *       {@code disabled-worlds} like everything else.</li>
 * </ul>
 */
public final class MarkListener implements Listener {

    private static final Sound DISCHARGE_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.impact"), Sound.Source.PLAYER, 0.8f, 1.6f);

    private final ReliquaryPlugin plugin;

    public MarkListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        StormMarks.Mark mark = plugin.marks().remove(dead);
        if (mark == null) {
            return;
        }
        Player killer = dead.getKiller();
        if (killer == null || !plugin.canUseAbilities(killer)) {
            return;
        }
        if (!plugin.config().marks.dischargeEnabled || plugin.config().marks.dischargeDamage <= 0.0D) {
            return;
        }

        Location centre = dead.getLocation().add(0.0D, dead.getHeight() / 2.0D, 0.0D);
        double radius = plugin.config().marks.dischargeRadius;
        List<LivingEntity> nearby = StormArcs.nearby(centre, radius, killer);

        plugin.guard().enter();
        try {
            for (LivingEntity other : nearby) {
                if (other.equals(dead)) {
                    continue;
                }
                double damage = plugin.config().marks.dischargeDamage * mark.stacks() / 3.0D;
                StormDamage.hurtWithoutMarking(killer, other, Math.max(0.5D, damage));
                if (plugin.config().effects.particles) {
                    StormArcs.drawArc(centre, other.getLocation().add(0.0D, 1.0D, 0.0D), 10, 0.4D);
                }
            }
        } finally {
            plugin.guard().exit();
        }

        if (plugin.config().effects.particles) {
            StormArcs.drawRing(centre, radius, 32, Particle.ELECTRIC_SPARK);
        }
        if (plugin.config().effects.sounds) {
            killer.playSound(DISCHARGE_SOUND);
        }

        // A kill on marked prey feeds the passive - the hammer is rewarding its own combo.
        int stacks = mark.stacks();
        int bonus = Math.min(stacks, plugin.config().marks.dischargeCharge);
        if (bonus > 0) {
            ItemStack held = killer.getInventory().getItemInMainHand();
            if (ItemTags.is(held, Mjolnir.ID) && plugin.items().get(Mjolnir.ID) instanceof Mjolnir mjolnir) {
                for (int i = 0; i < bonus; i++) {
                    mjolnir.addCharge(killer, held, dead);
                }
                killer.getInventory().setItemInMainHand(held);
                killer.sendActionBar(Text.of("&bStorm Mark discharged &7- &f" + bonus
                        + " charge" + (bonus == 1 ? "" : "s") + " &7to Mjolnir"));
            }
        }
    }

    /** Marks belong to the person who placed them; they must not outlive that session. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.marks().clearFor(event.getPlayer().getUniqueId());
    }
}
