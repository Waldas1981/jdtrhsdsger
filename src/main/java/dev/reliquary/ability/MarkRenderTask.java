package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.StormMarks;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;

import java.util.Map;

/**
 * Draws Storm Marks over marked entities as a slow ring of sparks.
 *
 * <p>This is the only thing that tells a player their target is marked, and it is drawn rather than
 * applied as a vanilla effect on purpose (see {@link StormMarks}): no potion icon, no particle that a
 * resource pack can hide, and nothing that shows up in the target's own inventory.</p>
 *
 * <p>The ring rotates because the angle is derived from the wall clock, so every player sees the
 * same mark in the same place at the same time - two players fighting the same mob do not see two
 * different rings. One spark per stack, so the ring literally counts the stacks for you.</p>
 */
public final class MarkRenderTask implements Runnable {

    private final ReliquaryPlugin plugin;

    public MarkRenderTask(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        if (!plugin.config().effects.particles || !plugin.config().marks.enabled) {
            return;
        }
        double phase = (System.currentTimeMillis() % 4_000L) / 4_000.0D * Math.PI * 2.0D;

        for (Map.Entry<LivingEntity, StormMarks.Mark> entry : plugin.marks().active()) {
            LivingEntity target = entry.getKey();
            Location base = target.getLocation().add(0.0D, target.getHeight() + 0.25D, 0.0D);
            int stacks = Math.max(1, entry.getValue().stacks());
            for (int i = 0; i < stacks; i++) {
                double angle = phase + (Math.PI * 2.0D / stacks) * i;
                double radius = 0.42D;
                Location at = base.clone().add(Math.cos(angle) * radius, 0.0D, Math.sin(angle) * radius);
                target.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 1, 0.0D, 0.02D, 0.0D, 0.0D);
            }
            if (stacks >= plugin.config().marks.maxStacks) {
                target.getWorld().spawnParticle(Particle.END_ROD, base, 1, 0.05D, 0.05D, 0.05D, 0.0D);
            }
        }
    }

    /** Kept out of the loop above so the HUD can reuse the same wording for the player's target. */
    public static Component label(StormMarks.Mark mark) {
        return Component.text("x" + mark.stacks());
    }
}
