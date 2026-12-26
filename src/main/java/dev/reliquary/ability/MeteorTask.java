package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.service.DisplayRig;
import dev.reliquary.service.Spectacle;
import dev.reliquary.service.StormDamage;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Meteor: Mjölnir tears down out of the sky and lands where you are looking.
 *
 * <p>Three phases, because an impact with no fall is just a damage number:</p>
 * <ol>
 *   <li><b>Descent</b> - a hammer display falls from {@code height} blocks up, growing as it nears
 *       the ground (a perspective cheat that reads as speed), trailing fire and sparks, with the sky
 *       rumbling louder each half-second</li>
 *   <li><b>Impact</b> - shockwave, crater ring, lightning channel from the sky, damage in radius</li>
 *   <li><b>Return</b> - the display arcs back toward the caster and vanishes into their hand</li>
 * </ol>
 */
public final class MeteorTask extends BukkitRunnable {

    private static final Set<MeteorTask> LIVE = ConcurrentHashMap.newKeySet();

    private final ReliquaryPlugin plugin;
    private final Player caster;
    private final Location impact;
    private final ReliquaryConfig.Meteor settings;
    private final double startY;

    private ItemDisplay display;
    private int ticks;

    public MeteorTask(ReliquaryPlugin plugin, Player caster, Location impact,
                      ReliquaryConfig.Meteor settings) {
        this.plugin = plugin;
        this.caster = caster;
        this.impact = impact.clone();
        this.settings = settings;
        this.startY = impact.getY() + settings.height;
    }

    public static void begin(ReliquaryPlugin plugin, Player caster, Location impact,
                             ReliquaryConfig.Meteor settings) {
        MeteorTask task = new MeteorTask(plugin, caster, impact, settings);
        LIVE.add(task);
        task.runTaskTimer(plugin, 0L, 1L);
    }

    public static void cancelAll() {
        for (MeteorTask task : LIVE) {
            task.close();
            task.cancel();
        }
        LIVE.clear();
    }

    @Override
    public void run() {
        if (!caster.isOnline()) {
            close();
            cancel();
            return;
        }
        int fallTicks = settings.fallTicks;
        if (ticks == 0) {
            Location spawn = impact.clone().add(0.0D, startY - impact.getY(), 0.0D);
            display = DisplayRig.item(spawn, hammer(), 2.6F, 1.0F);
            Spectacle.thunder(plugin, caster, 0.6f);
            Spectacle.announce(caster, "&bMJÖLNIR", "&7falling");
        }

        if (ticks < fallTicks) {
            double progress = ticks / (double) fallTicks;
            double y = startY - (startY - impact.getY()) * (progress * progress);
            Location at = impact.clone().add(0.0D, y - impact.getY(), 0.0D);
            float scale = 1.6F + (float) (progress * 1.4F);
            if (display != null && display.isValid()) {
                display.teleport(at);
                DisplayRig.pose(display, ticks * 26.0F, scale, 0.0F);
            }
            if (plugin.config().effects.particles) {
                at.getWorld().spawnParticle(Particle.FLAME, at, 8, 0.35D, 0.35D, 0.35D, 0.02D);
                at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 10, 0.5D, 0.5D, 0.5D, 0.12D);
                // DRAGON_BREATH requires a Float data argument in this API. It threw
                // "missing required data class java.lang.Float" on every tick in production, so the
                // comet tail uses data-free particles instead.
                at.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, at, 4, 0.3D, 0.3D, 0.3D, 0.01D);
            }
            if (ticks % 5 == 0) {
                Spectacle.thunder(plugin, caster, 0.4f + (float) progress);
            }
            ticks++;
            return;
        }

        impact();
        close();
        cancel();
    }

    private void impact() {
        List<LivingEntity> targets = StormArcs.nearby(impact, settings.radius, caster);
        for (LivingEntity target : targets) {
            plugin.guard().enter();
            try {
                StormDamage.hurt(plugin, caster, target, settings.damage);
            } finally {
                plugin.guard().exit();
            }
        }
        impact.getWorld().strikeLightningEffect(impact);
        StormArcs.drawArc(impact.clone().add(0.0D, 16.0D, 0.0D), impact, 18, 0.5D);
        StormArcs.shockwave(impact, settings.radius * 1.6D, 1.5D, caster);
        if (plugin.config().effects.particles) {
            double density = plugin.config().effects.fxDensity;
            impact.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, impact, 2, 0.5D, 0.3D, 0.5D, 0.0D);
            ParticleFX.torus(impact.clone().add(0.0D, 0.3D, 0.0D), settings.radius, 64,
                    Color.fromRGB(0xFFD79A), Color.fromRGB(0x3A1B12), density);
            ParticleFX.helix(impact.clone().add(0.0D, 0.2D, 0.0D), 0.8D, 5.0D, 40, 3,
                    Color.WHITE, Color.fromRGB(0x9FD8FF), density);
        }
        Spectacle.thunder(plugin, caster, 1.6f);
        Spectacle.announce(caster, "&bIMPACT", "&7" + targets.size() + " caught in the fall");
    }

    private org.bukkit.inventory.ItemStack hammer() {
        return plugin.items().get(dev.reliquary.item.impl.Mjolnir.ID).create(caster.getUniqueId());
    }

    private void close() {
        LIVE.remove(this);
        DisplayRig.discard(display);
        display = null;
    }
}
