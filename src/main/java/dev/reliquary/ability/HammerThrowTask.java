package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.StormDamage;
import dev.reliquary.config.ReliquaryConfig;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Animated hammer throw.
 *
 * <p>The hammer is rendered as an {@link ItemDisplay} entity carrying the real item stack, so every
 * client sees the actual Mjölnir model flying - no packets, no client mods. It travels in a straight
 * line until it hits a block or a living entity (or reaches max range), then home-returns to the
 * thrower. The task cleans the display entity up on every exit path, including the thrower quitting.</p>
 */
public final class HammerThrowTask extends BukkitRunnable {

    private static final int MAX_TICKS = 200;
    private static final Set<HammerThrowTask> ACTIVE = ConcurrentHashMap.newKeySet();

    private final ReliquaryPlugin plugin;
    private final Player thrower;
    private final ItemDisplay display;
    private final Vector direction;
    private final ReliquaryConfig.ThrowSettings settings;
    /** Kept so the impact can shatter into shards of the actual thrown item. */
    private final ItemStack hammer;

    private double travelled;
    private boolean returning;
    private int ticks;
    private boolean cleanupDone;

    public HammerThrowTask(ReliquaryPlugin plugin, Player thrower, ItemStack hammer,
                           ReliquaryConfig.ThrowSettings settings) {
        this.plugin = plugin;
        this.thrower = thrower;
        this.settings = settings;
        this.hammer = hammer;
        this.direction = thrower.getEyeLocation().getDirection().clone().normalize();

        Location start = thrower.getEyeLocation().clone().add(direction.clone().multiply(0.6D))
                .subtract(0.0D, 0.2D, 0.0D);
        ACTIVE.add(this);
        this.display = thrower.getWorld().spawn(start, ItemDisplay.class, entity -> {
            entity.setItemStack(hammer);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
            entity.setTeleportDuration(1);
        });
    }

    @Override
    public void run() {
        if (cleanupDone) {
            cancel();
            return;
        }
        if (!thrower.isOnline() || !display.isValid() || ++ticks > MAX_TICKS) {
            dispose();
            return;
        }

        Location current = display.getLocation();
        current.setYaw(current.getYaw() + 45.0F); // spin

        if (!returning) {
            Location next = current.clone().add(direction.clone().multiply(settings.speed));
            travelled += settings.speed;

            if (!next.getBlock().isPassable()) {
                returning = true;
                next.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, next, 12, 0.3, 0.3, 0.3, 0.05);
            } else {
                display.teleport(next);
                current = next;
                drawTrail(next);
                LivingEntity hit = firstTarget(next);
                if (hit != null) {
                    strike(hit);
                    returning = true;
                }
            }

            if (travelled >= settings.range) {
                returning = true;
            }
        } else {
            Location hand = thrower.getEyeLocation().subtract(0.0D, 0.3D, 0.0D);
            if (current.getWorld() != hand.getWorld()
                    || current.distanceSquared(hand) < 2.25D) {
                dispose();
                return;
            }
            Vector step = hand.toVector().subtract(current.toVector()).normalize()
                    .multiply(settings.speed * 1.5D);
            display.teleport(current.clone().add(step));
        }
    }

    /** Spark trail behind the flying hammer - the reason a throw reads as an ability, not a glitch. */
    private void drawTrail(Location at) {
        var effects = plugin.config().effects;
        if (!effects.particles || effects.trailParticles <= 0) {
            return;
        }
        at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, effects.trailParticles,
                0.06D, 0.06D, 0.06D, 0.01D);
        if (ticks % 3 == 0) {
            at.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
    }

    private LivingEntity firstTarget(Location at) {
        for (Entity entity : at.getWorld().getNearbyEntities(at, 1.2D, 1.2D, 1.2D)) {
            if (entity.equals(thrower) || entity instanceof ItemDisplay || !(entity instanceof LivingEntity living)) {
                continue;
            }
            if (living.isDead() || !living.isValid()) {
                continue;
            }
            return living;
        }
        return null;
    }

    private void strike(LivingEntity target) {
        plugin.guard().enter();
        try {
            if (settings.damage > 0) {
                StormDamage.hurt(plugin, thrower, target, settings.damage);
            }
            if (settings.knockback > 0) {
                target.setVelocity(direction.clone().multiply(settings.knockback).setY(0.25D));
            }
            target.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, target.getLocation(), 20,
                    0.4D, 0.6D, 0.4D, 0.1D);
            double density = plugin.config().effects.fxDensity;
            ParticleFX.shards(target.getLocation().add(0.0D, 0.9D, 0.0D), hammer, 12, 0.4D, density);
            ParticleFX.torus(target.getLocation().add(0.0D, 0.9D, 0.0D), 1.2D, 28,
                    org.bukkit.Color.WHITE, org.bukkit.Color.fromRGB(0x128186), density);
            thrower.sendActionBar(Component.text("Mjölnir found its mark.", NamedTextColor.AQUA));
        } finally {
            plugin.guard().exit();
        }
    }

    private void dispose() {
        cleanupDone = true;
        ACTIVE.remove(this);
        if (display.isValid()) {
            display.remove();
        }
        cancel();
    }

    /** Called from the plugin on disable so no display entity is orphaned. */
    public void forceCleanup() {
        dispose();
    }

    /** True when this player has a hammer in the air right now. */
    public static boolean isFlying(Player player) {
        for (HammerThrowTask task : ACTIVE) {
            if (task.thrower.getUniqueId().equals(player.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Calls the hammer home early. Returns true when there was a throw to recall.
     *
     * <p>The throw never removed the item from the inventory (it flies as a display and the wielder
     * is disarmed instead), so recalling is: kill the flight, drop the disarm, and let the storm
     * sound do the rest.</p>
     */
    public static boolean recall(Player player, ReliquaryPlugin plugin) {
        boolean found = false;
        for (HammerThrowTask task : Set.copyOf(ACTIVE)) {
            if (task.thrower.getUniqueId().equals(player.getUniqueId())) {
                task.forceCleanup();
                found = true;
            }
        }
        if (found) {
            plugin.disarm().clear(player.getUniqueId());
        }
        return found;
    }

    /** Cancel every in-flight throw. Used from {@code onDisable}. */
    public static void cancelAll() {
        for (HammerThrowTask task : Set.copyOf(ACTIVE)) {
            task.forceCleanup();
        }
        ACTIVE.clear();
    }
}
