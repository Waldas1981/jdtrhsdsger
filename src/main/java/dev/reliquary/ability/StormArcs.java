package dev.reliquary.ability;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Shared geometry and particle work for the abilities that reach out and touch things. */
public final class StormArcs {

    private StormArcs() {
    }

    /** Living entities within {@code radius} of a point, nearest first, never the caster. */
    public static List<LivingEntity> nearby(Location centre, double radius, Player exclude) {
        World world = centre.getWorld();
        List<LivingEntity> found = new ArrayList<>();
        if (world == null) {
            return found;
        }
        for (Entity entity : world.getNearbyEntities(centre, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living) || living.isDead()) {
                continue;
            }
            if (exclude != null && (living.getUniqueId().equals(exclude.getUniqueId())
                    || living.equals(exclude.getVehicle()))) {
                continue;
            }
            found.add(living);
        }
        found.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(centre)));
        return found;
    }

    /** A jagged line of sparks between two points - the visual signature of chain lightning. */
    public static void drawArc(Location from, Location to, int points, double jitter) {
        World world = from.getWorld();
        if (world == null || to.getWorld() == null || !world.equals(to.getWorld())) {
            return;
        }
        double length = from.distance(to);
        int steps = Math.max(2, Math.min(points, (int) Math.ceil(length * 3)));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            Location point = from.clone().add(to.clone().subtract(from).multiply(t));
            point.add((Math.random() - 0.5) * jitter, (Math.random() - 0.5) * jitter,
                    (Math.random() - 0.5) * jitter);
            world.spawnParticle(Particle.ELECTRIC_SPARK, point, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            if (i % 3 == 0) {
                world.spawnParticle(Particle.END_ROD, point, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }

    /** Horizontal ring of particles, used for every shockwave in the kit. */
    public static void drawRing(Location centre, double radius, int points, Particle particle) {
        World world = centre.getWorld();
        if (world == null) {
            return;
        }
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2 / points) * i;
            Location point = centre.clone().add(Math.cos(angle) * radius, 0.15D, Math.sin(angle) * radius);
            world.spawnParticle(particle, point, 1, 0.0D, 0.0D, 0.0D, 0.02D);
        }
    }

    /** Pushes everything near {@code centre} away from it, with a vertical component so it reads. */
    public static void shockwave(Location centre, double radius, double strength, Player source) {
        for (LivingEntity living : nearby(centre, radius, source)) {
            Location from = centre.clone().subtract(living.getLocation());
            if (from.lengthSquared() < 0.01D) {
                continue;
            }
            var direction = from.toVector().normalize().multiply(strength);
            direction.setY(Math.max(direction.getY(), 0.35D));
            living.setVelocity(living.getVelocity().add(direction));
        }
    }
}
