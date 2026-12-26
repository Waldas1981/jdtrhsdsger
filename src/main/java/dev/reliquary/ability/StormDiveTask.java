package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.StormDamage;
import dev.reliquary.config.ReliquaryConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storm Dive: sneak in mid-air and fall like a hammer, exploding on impact.
 *
 * <p>The player keeps control of their own movement - the task only drives the vertical vector and
 * stops the moment the dive is over, so a cancelled task can never leave somebody being pushed
 * around. Every exit path (landing, water, quit, timeout) removes the task from {@link #ACTIVE},
 * so {@code /reload} cannot orphan it.</p>
 */
public final class StormDiveTask extends BukkitRunnable {

    private static final int MAX_TICKS = 100;               // 5 s, then give up and cancel
    private static final Set<UUID> ACTIVE = ConcurrentHashMap.newKeySet();

    private final ReliquaryPlugin plugin;
    private final Player player;
    private final ReliquaryConfig.Dive settings;
    private int ticks;

    public StormDiveTask(ReliquaryPlugin plugin, Player player, ReliquaryConfig.Dive settings) {
        this.plugin = plugin;
        this.player = player;
        this.settings = settings;
    }

    public static boolean isDiving(Player player) {
        return ACTIVE.contains(player.getUniqueId());
    }

    /** Never leave a dive running when the plugin is switched off. */
    public static void cancelAll() {
        ACTIVE.clear();
    }

    public static void cancel(Player player) {
        ACTIVE.remove(player.getUniqueId());
    }

    @Override
    public void run() {
        if (!player.isOnline() || player.isDead() || ++ticks > MAX_TICKS) {
            ACTIVE.remove(player.getUniqueId());
            cancel();
            return;
        }

        if (player.isOnGround() || player.isInWater() || player.isInsideVehicle()) {
            ACTIVE.remove(player.getUniqueId());
            impact();
            cancel();
            return;
        }

        ACTIVE.add(player.getUniqueId());
        Vector current = player.getVelocity();
        player.setVelocity(new Vector(current.getX() * 0.9D, -Math.abs(settings.speed), current.getZ() * 0.9D));

        if (plugin.config().effects.particles) {
            Location feet = player.getLocation().clone().add(0.0D, 0.2D, 0.0D);
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, feet, 4, 0.25D, 0.1D, 0.25D, 0.02D);
        }
    }

    private void impact() {
        Location centre = player.getLocation().clone().add(0.0D, 0.2D, 0.0D);
        var effects = plugin.config().effects;

        if (effects.particles) {
            StormArcs.drawRing(centre, settings.radius, 28, Particle.END_ROD);
            StormArcs.drawRing(centre, settings.radius * 0.6D, 18, Particle.ELECTRIC_SPARK);
            centre.getWorld().spawnParticle(Particle.SMOKE, centre, 24, 0.4D, 0.2D, 0.4D, 0.02D);
            double density = effects.fxDensity;
            ParticleFX.cone(centre.clone().add(0.0D, 2.4D, 0.0D), settings.radius, 2.2D, 60,
                    org.bukkit.Color.fromRGB(0x9FD8FF), org.bukkit.Color.fromRGB(0x1B1436), density);
            ParticleFX.torus(centre, settings.radius * 1.15D, 40,
                    org.bukkit.Color.fromRGB(0xFFFFFF), org.bukkit.Color.fromRGB(0x2A2A55), density);
        }

        plugin.guard().enter();
        try {
            for (LivingEntity living : StormArcs.nearby(centre, settings.radius, player)) {
                StormDamage.hurt(plugin, player, living, settings.damage);
            }
            StormArcs.shockwave(centre, settings.radius, settings.knockback, player);
        } finally {
            plugin.guard().exit();
        }

        player.sendActionBar(Component.text("Storm Dive!", NamedTextColor.AQUA));
    }
}
