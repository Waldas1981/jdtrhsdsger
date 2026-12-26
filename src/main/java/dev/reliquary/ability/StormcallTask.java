package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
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
        double radius = 1.2D;
        int points = 12;
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2 / points) * i + elapsed * 0.15D;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(Particle.ELECTRIC_SPARK, target.clone().add(x, 0.2D, z), 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        world.spawnParticle(Particle.END_ROD, target, 2, 0.15D, 0.5D, 0.15D, 0.02D);
    }

    private void strike() {
        world.strikeLightningEffect(target);
        caster.playSound(STRIKE_SOUND);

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
                    living.damage(damage, caster);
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
