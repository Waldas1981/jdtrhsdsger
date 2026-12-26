package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.StormDamage;
import dev.reliquary.config.ReliquaryConfig;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

/**
 * Telegraphed Stormcall.
 *
 * <p>The strike point is fixed the moment the ability fires and is drawn for
 * {@code telegraph-ticks} before the bolt lands, so a player who is paying attention can walk out
 * of it. Damage is split: mobs take the mob value, players take the player value, and the caster
 * is never damaged by their own storm.</p>
 */
public final class StormcallTask extends BukkitRunnable {

    private static final Sound STRIKE_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 1.3f, 0.9f);

    private final ReliquaryPlugin plugin;
    private final Player caster;
    private final Location target;
    private final ReliquaryConfig.Stormcall settings;
    private final World world;

    private int elapsed;

    public StormcallTask(ReliquaryPlugin plugin, Player caster, Location target,
                         ReliquaryConfig.Stormcall settings) {
        this.plugin = plugin;
        this.caster = caster;
        this.target = target.clone();
        this.settings = settings;
        this.world = target.getWorld();
    }

    @Override
    public void run() {
        if (world == null || !caster.isOnline()) {
            cancel();
            return;
        }

        elapsed += 2; // the task runs every 2 ticks
        if (elapsed < settings.telegraphTicks) {
            drawTelegraph();
            return;
        }

        strike();
        cancel();
    }

    private void drawTelegraph() {
        if (!plugin.config().effects.particles) {
            return;
        }
        // Two counter-rotating rings: one on the ground where the bolt will land, one tightening in
        // the air. The gap between the two is the warning a player can read and walk out of.
        double radius = 1.2D;
        int points = 14;
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2 / points) * i + elapsed * 0.15D;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(x, 0.2D, z),
                    1, 0.0D, 0.0D, 0.0D, 0.0D);

            double inner = radius * (0.45D + 0.35D * Math.sin(elapsed * 0.08D));
            double ax = Math.cos(-angle * 1.3D) * inner;
            double az = Math.sin(-angle * 1.3D) * inner;
            world.spawnParticle(Particle.END_ROD, target.clone().add(ax, 1.1D, az), 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        world.spawnParticle(Particle.CLOUD, target.clone().add(0.0D, 0.15D, 0.0D), 3, 0.5D, 0.05D, 0.5D, 0.01D);
        // a thin column of light climbing to the sky so the target can see it from a distance
        for (int y = 1; y <= 6; y++) {
            if (y % 2 == 0) {
                world.spawnParticle(Particle.END_ROD, target.clone().add(0.0D, y, 0.0D), 1, 0.05D, 0.0D, 0.05D, 0.0D);
            }
        }
    }

    private void strike() {
        world.strikeLightningEffect(target);
        if (plugin.config().effects.sounds) {
            caster.playSound(STRIKE_SOUND);
        }
        if (plugin.config().effects.particles) {
            // column where the bolt landed + a ring on the ground: the payoff frame of the ability
            for (int y = 0; y <= 8; y++) {
                world.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(0.0D, y, 0.0D),
                        3, 0.12D, 0.12D, 0.12D, 0.05D);
            }
            int points = 24;
            for (int i = 0; i < points; i++) {
                double angle = (Math.PI * 2 / points) * i;
                double x = Math.cos(angle) * settings.radius;
                double z = Math.sin(angle) * settings.radius;
                world.spawnParticle(Particle.END_ROD, target.clone().add(x, 0.1D, z),
                        1, 0.0D, 0.05D, 0.0D, 0.02D);
                world.spawnParticle(Particle.CRIT, target.clone().add(x * 0.6D, 0.5D, z * 0.6D),
                        1, 0.0D, 0.0D, 0.0D, 0.1D);
            }
            world.spawnParticle(Particle.SMOKE, target, 20, 0.4D, 0.4D, 0.4D, 0.02D);
        }

        if (settings.ignite) {
            // opt-in only: setting a fire is a griefing vector, so it is off in the default config
            target.getBlock().setType(org.bukkit.Material.FIRE, false);
        }

        plugin.guard().enter();
        try {
            for (Entity entity : world.getNearbyEntities(target, settings.radius, settings.radius, settings.radius)) {
                if (entity.equals(caster) || !(entity instanceof LivingEntity living) || living.isDead()) {
                    continue;
                }
                boolean isPlayer = living instanceof Player;
                double damage = isPlayer ? settings.damagePlayers : settings.damageMobs;
                if (damage > 0) {
                    StormDamage.hurt(plugin, caster, living, damage);
                }
                if (isPlayer) {
                    living.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 1, false, true, true));
                }
            }
        } finally {
            plugin.guard().exit();
        }

        caster.sendActionBar(Component.text("The storm answers.", NamedTextColor.AQUA));
    }
}
