package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.CustomItemSpec;
import dev.reliquary.service.StormDamage;
import dev.reliquary.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The five ability behaviours shared by the sixty data-driven items.
 *
 * <p>The hammer earns bespoke code for every one of its ten abilities. Sixty items cannot each get
 * bespoke code - that is how a plugin becomes unmaintainable - so the set is built from five
 * behaviours with parameters: {@code bolt} (aimed strike), {@code burst} (self-centred nova),
 * {@code rush} (charge through), {@code leech} (strike and heal), {@code zone} (lingering ground
 * effect). Each item in {@code items.yml} picks one and supplies its numbers, which means the whole
 * set is balanceable without a recompile.</p>
 *
 * <p>All damage goes through {@link StormDamage}, so every item in the set interacts with Storm
 * Marks, floating damage numbers and the discharge exactly like the hammer does. No item gets a
 * private damage path; that is the rule that keeps this from turning into sixty snowflakes.</p>
 */
public final class GenericAbilities {

    /** Cooldown key shared by all data items: their cooldown is per item stack, not per ability. */
    private static final String COOLDOWN = "generic";

    private static final Sound CAST = Sound.sound(Key.key("minecraft:entity.evoker.cast_spell"),
            Sound.Source.PLAYER, 0.8f, 1.2f);
    private static final Sound HIT = Sound.sound(Key.key("minecraft:entity.lightning_bolt.impact"),
            Sound.Source.PLAYER, 0.7f, 1.4f);

    /** Live zone effects, cancelled on disable so no task outlives the plugin. */
    private static final Set<ZoneTask> ZONES = ConcurrentHashMap.newKeySet();

    private GenericAbilities() {
    }

    public static boolean use(ReliquaryPlugin plugin, Player player, ItemStack stack, CustomItemSpec spec) {
        if (!spec.hasAbility()) {
            return false;
        }
        if (!player.hasPermission(spec.permission()) && !player.hasPermission("reliquary.item.set")) {
            player.sendActionBar(Text.of("&cYou lack " + spec.permission()));
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Text.of("&7Abilities are disabled in this world."));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0L) {
            player.sendActionBar(Text.of("&7Disarmed for &f" + (disarmed / 1000L) + "s"));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, COOLDOWN);
        if (remaining > 0L) {
            player.sendActionBar(Text.of("&7" + capitalise(spec.ability()) + " in &f"
                    + String.format(java.util.Locale.ROOT, "%.1f", remaining / 1000.0D) + "s"));
            return false;
        }

        boolean fired = switch (spec.ability().toLowerCase(java.util.Locale.ROOT)) {
            case "bolt" -> bolt(plugin, player, spec);
            case "burst" -> burst(plugin, player, spec);
            case "rush" -> rush(plugin, player, spec);
            case "leech" -> leech(plugin, player, spec);
            case "zone" -> zone(plugin, player, spec);
            default -> {
                player.sendActionBar(Text.of("&cUnknown ability '" + spec.ability() + "' in items.yml"));
                yield false;
            }
        };
        if (fired) {
            plugin.cooldowns().start(player, stack, COOLDOWN, spec.cooldownMs());
        }
        return fired;
    }

    // ------------------------------------------------------------------ behaviours

    /** Aimed strike: everything within {@code radius} of the point the player is looking at. */
    private static boolean bolt(ReliquaryPlugin plugin, Player player, CustomItemSpec spec) {
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        Location centre = eye.clone().add(direction.clone().multiply(Math.min(spec.radius(), 12.0D)));
        List<LivingEntity> targets = StormArcs.nearby(centre, 2.4D, player);
        if (targets.isEmpty()) {
            player.sendActionBar(Text.of("&7Nothing in the way."));
            return false;
        }
        cast(plugin, player, eye, centre, spec);
        LivingEntity first = targets.get(0);
        damage(plugin, player, first, spec.damage());
        for (int i = 1; i < Math.min(3, targets.size()); i++) {
            // a short chain hop so a pack of mobs all feel the hit, at 60% per hop
            damage(plugin, player, targets.get(i), spec.damage() * 0.6D);
            StormArcs.drawArc(first.getLocation(), targets.get(i).getLocation(), 8, 0.3D);
        }
        first.getWorld().strikeLightningEffect(first.getLocation());
        return true;
    }

    /** Nova: everything around the caster. */
    private static boolean burst(ReliquaryPlugin plugin, Player player, CustomItemSpec spec) {
        List<LivingEntity> targets = StormArcs.nearby(player.getLocation(), spec.radius(), player);
        cast(plugin, player, player.getEyeLocation(), player.getLocation(), spec);
        if (targets.isEmpty()) {
            player.sendActionBar(Text.of("&7" + capitalise(spec.ability()) + " (no targets)"));
            return true;
        }
        for (LivingEntity target : targets) {
            damage(plugin, player, target, spec.damage());
        }
        StormArcs.shockwave(player.getLocation(), spec.radius(), 0.7D, player);
        ParticleFX.torus(player.getLocation().add(0.0D, 0.4D, 0.0D), spec.radius(), 44,
                Color.WHITE, Color.fromRGB(0x3A2F6B), plugin.config().effects.fxDensity);
        player.sendActionBar(Text.of("&b" + capitalise(spec.ability()) + " &7- &f"
                + targets.size() + " target(s)"));
        return true;
    }

    /** Charge: launch forward and hit whatever is in the way. */
    private static boolean rush(ReliquaryPlugin plugin, Player player, CustomItemSpec spec) {
        Vector direction = player.getEyeLocation().getDirection().clone().setY(0.0D);
        if (direction.lengthSquared() < 1.0E-4D) {
            return false;
        }
        direction.normalize().multiply(Math.max(0.8D, spec.radius() * 0.18D)).setY(0.28D);
        player.setVelocity(direction);
        cast(plugin, player, player.getEyeLocation(), player.getEyeLocation(), spec);
        plugin.flags().set(player.getUniqueId(), dev.reliquary.service.TimedFlags.FALL_IMMUNITY, 2_000L);
        for (LivingEntity target : StormArcs.nearby(player.getLocation(), 2.6D, player)) {
            damage(plugin, player, target, spec.damage());
        }
        if (plugin.config().effects.particles) {
            ParticleFX.shards(player.getEyeLocation(), player.getInventory().getItemInMainHand(), 8, 0.3D,
                    plugin.config().effects.fxDensity);
        }
        return true;
    }

    /** Strike and heal for a fraction of the damage. */
    private static boolean leech(ReliquaryPlugin plugin, Player player, CustomItemSpec spec) {
        List<LivingEntity> targets = StormArcs.nearby(player.getLocation(), spec.radius(), player);
        if (targets.isEmpty()) {
            player.sendActionBar(Text.of("&7Nothing close enough to drain."));
            return false;
        }
        LivingEntity target = targets.get(0);
        cast(plugin, player, player.getEyeLocation(), target.getLocation(), spec);
        damage(plugin, player, target, spec.damage());
        double heal = Math.min(4.0D, spec.damage() * 0.4D);
        player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + heal));
        if (plugin.config().effects.particles) {
            target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0.0D, 1.0D, 0.0D),
                    3, 0.3D, 0.3D, 0.3D, 0.01D);
        }
        player.sendActionBar(Text.of("&dDrained &f" + String.format(java.util.Locale.ROOT, "%.1f", heal)
                + " &dhealth"));
        return true;
    }

    /** Lingering ground effect: three pulses over a second and a half. */
    private static boolean zone(ReliquaryPlugin plugin, Player player, CustomItemSpec spec) {
        cast(plugin, player, player.getEyeLocation(),
                player.getLocation().add(player.getEyeLocation().getDirection().multiply(2.0D)), spec);
        ZoneTask task = new ZoneTask(plugin, player, player.getLocation().clone(), spec);
        ZONES.add(task);
        task.runTaskTimer(plugin, 0L, 10L);
        player.sendActionBar(Text.of("&b" + capitalise(spec.ability()) + " &7- lingering field"));
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private static void cast(ReliquaryPlugin plugin, Player player, Location from, Location to,
                             CustomItemSpec spec) {
        if (plugin.config().effects.sounds) {
            player.playSound(CAST);
        }
        if (!plugin.config().effects.particles) {
            return;
        }
        double density = plugin.config().effects.fxDensity;
        StormArcs.drawArc(from, to, 12, 0.3D);
        ParticleFX.helix(to, 0.5D, 1.2D, 26, 2,
                Color.WHITE, Color.fromRGB(0x128186), density);
    }

    private static void damage(ReliquaryPlugin plugin, Player player, LivingEntity target, double amount) {
        plugin.guard().enter();
        try {
            StormDamage.hurt(plugin, player, target, amount);
        } finally {
            plugin.guard().exit();
        }
        if (plugin.config().effects.sounds) {
            player.playSound(HIT);
        }
    }

    private static String capitalise(String value) {
        return value == null || value.isEmpty() ? value
                : value.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + value.substring(1);
    }

    public static void cancelAll() {
        for (ZoneTask task : ZONES) {
            task.cancel();
        }
        ZONES.clear();
    }

    /** A persisted ground field. Three pulses, then it cleans itself up. */
    private static final class ZoneTask extends BukkitRunnable {

        private final ReliquaryPlugin plugin;
        private final Player caster;
        private final Location centre;
        private final CustomItemSpec spec;
        private final UUID casterId;
        private int pulses;

        private ZoneTask(ReliquaryPlugin plugin, Player caster, Location centre, CustomItemSpec spec) {
            this.plugin = plugin;
            this.caster = caster;
            this.centre = centre;
            this.spec = spec;
            this.casterId = caster.getUniqueId();
        }

        @Override
        public void run() {
            if (pulses++ >= 3 || !casterId.equals(caster.getUniqueId()) || !caster.isOnline()) {
                ZONES.remove(this);
                cancel();
                return;
            }
            if (!plugin.canUseAbilities(caster)) {
                return;
            }
            if (plugin.config().effects.particles) {
                ParticleFX.torus(centre.clone().add(0.0D, 0.3D, 0.0D), spec.radius(), 36,
                        Color.fromRGB(0x9FD8FF), Color.fromRGB(0x1B1436), plugin.config().effects.fxDensity);
            }
            for (LivingEntity target : StormArcs.nearby(centre, spec.radius(), caster)) {
                damage(plugin, caster, target, spec.damage());
            }
        }
    }
}
