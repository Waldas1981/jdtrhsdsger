package dev.reliquary.ability;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/**
 * Composite particle shapes - the difference between "Minecraft particles" and a VFX layer.
 *
 * <p>Vanilla ships one-shot puffs. What reads as a custom effect is <em>geometry</em> drawn out of
 * particles over time: a helix that climbs, a torus that expands, shards of the weapon's own texture.
 * Every method here places points along a curve and lets the client render them in one packet burst,
 * so a helix is a handful of spawnParticle calls, not a per-point task.</p>
 *
 * <p>Notes from building these (they are not obvious from the API):</p>
 * <ul>
 *   <li>{@code DUST_COLOR_TRANSITION} with a {@link Particle.DustTransition} is the only particle
 *       that changes colour along its lifetime - that is how a helix fades from storm-white at the
 *       bottom to black-blue at the top instead of being one flat colour.</li>
 *   <li>{@code ITEM} takes the ItemStack as its data and renders the item's own texture, so the
 *       hammer can shatter into pieces of <em>itself</em> on impact. It is the cheapest "custom
 *       model" effect a plugin has.</li>
 *   <li>Every count here is scaled by {@code effects.fx-density}, so a low-end client can run the same
 *       effects at a third of the particles instead of losing them.</li>
 * </ul>
 */
public final class ParticleFX {

    private ParticleFX() {
    }

    private static float size(double density) {
        return (float) Math.max(0.4D, Math.min(2.2D, 0.9D * density));
    }

    /**
     * A rising helix around {@code base}.
     *
     * @param points number of steps along the curve (each step is one dust particle)
     */
    public static void helix(Location base, double radius, double height, int points, int turns,
                             Color from, Color to, double density) {
        if (density <= 0.0D) {
            return;
        }
        World world = base.getWorld();
        if (world == null) {
            return;
        }
        int steps = Math.max(1, (int) Math.round(points * density));
        Particle.DustTransition transition = new Particle.DustTransition(from, to, size(density));
        for (int i = 0; i < steps; i++) {
            double t = (double) i / (double) steps;
            double angle = t * Math.PI * 2.0D * turns;
            double y = height * t;
            Location at = base.clone().add(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0.0D, 0.0D, 0.0D, 0.0D, transition);
        }
    }

    /** A flat ring that reads as a shockwave. */
    public static void torus(Location centre, double radius, int points, Color from, Color to,
                             double density) {
        if (density <= 0.0D) {
            return;
        }
        World world = centre.getWorld();
        if (world == null) {
            return;
        }
        int steps = Math.max(4, (int) Math.round(points * density));
        Particle.DustTransition transition = new Particle.DustTransition(from, to, size(density));
        for (int i = 0; i < steps; i++) {
            double angle = (Math.PI * 2.0D / steps) * i;
            Location at = centre.clone().add(Math.cos(angle) * radius, 0.0D, Math.sin(angle) * radius);
            world.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0.0D, 0.0D, 0.0D, 0.0D, transition);
        }
    }

    /**
     * A dome of dust over an area - used for telegraphs so the ground tells you where the hit lands.
     */
    public static void dome(Location centre, double radius, int points, Color colour, double density) {
        if (density <= 0.0D) {
            return;
        }
        World world = centre.getWorld();
        if (world == null) {
            return;
        }
        int steps = Math.max(4, (int) Math.round(points * density));
        Particle.DustOptions options = new Particle.DustOptions(colour, size(density));
        for (int i = 0; i < steps; i++) {
            double theta = (Math.PI * 2.0D / steps) * i;
            for (int ring = 1; ring <= 2; ring++) {
                double r = radius * (ring == 1 ? 1.0D : 0.55D);
                double y = radius * 0.22D * Math.sin(theta * 2.0D);
                Location at = centre.clone().add(Math.cos(theta) * r, y, Math.sin(theta) * r);
                world.spawnParticle(Particle.DUST, at, 1, 0.0D, 0.0D, 0.0D, 0.0D, options);
            }
        }
    }

    /**
     * Shards of an item's own texture flung outwards.
     *
     * <p>This is the impact effect: the hammer visibly breaks into pieces of the hammer. Because the
     * particle carries the ItemStack, it uses whatever model the client has installed, so it matches
     * the weapon in hand instead of looking like generic stone debris.</p>
     */
    public static void shards(Location centre, ItemStack stack, int count, double spread, double density) {
        if (density <= 0.0D || stack == null) {
            return;
        }
        World world = centre.getWorld();
        if (world == null) {
            return;
        }
        int amount = Math.max(1, (int) Math.round(count * density));
        world.spawnParticle(Particle.ITEM, centre, amount, spread, spread * 0.6D, spread, 0.12D, stack);
    }

    /** A downward cone of dust, for a dive or a slam landing. */
    public static void cone(Location apex, double radius, double height, int points, Color from,
                            Color to, double density) {
        if (density <= 0.0D) {
            return;
        }
        World world = apex.getWorld();
        if (world == null) {
            return;
        }
        int steps = Math.max(4, (int) Math.round(points * density));
        Particle.DustTransition transition = new Particle.DustTransition(from, to, size(density));
        for (int i = 0; i < steps; i++) {
            double t = (double) i / (double) steps;
            double r = radius * t;
            double angle = t * Math.PI * 6.0D;
            Location at = apex.clone().add(Math.cos(angle) * r, -height * t, Math.sin(angle) * r);
            world.spawnParticle(Particle.DUST_COLOR_TRANSITION, at, 1, 0.0D, 0.0D, 0.0D, 0.0D, transition);
        }
    }
}
