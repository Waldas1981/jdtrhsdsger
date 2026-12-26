package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.service.DisplayRig;
import dev.reliquary.service.Spectacle;
import dev.reliquary.service.StormDamage;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ragnarök: you call the storm, and the storm answers.
 *
 * <p>This is the ability that has to <em>feel</em> like the end of the world, so it does not do one
 * thing - it changes five at once:</p>
 * <ol>
 *   <li>the caster's own client weather turns to midnight downpour ({@link Spectacle})</li>
 *   <li>a ring of six Mjölnir displays orbits the caster, bobbing and spinning, so the weapon is
 *       visibly the thing holding the storm up</li>
 *   <li>lightning strikes enemies on a cadence, each one arcing down from the sky with a drawn
 *       channel and a thunderclap</li>
 *   <li>a boss bar counts the storm down in the caster's face</li>
 *   <li>it ends with a simultaneous eight-point barrage and a shockwave, so the storm breaks
 *       rather than fizzles out</li>
 * </ol>
 *
 * <p>Balance: every strike goes through {@link StormDamage}, so the caster's own followers cannot be
 * hit by it twice, and the ability is time-boxed, cooldowned and permission-gated like everything
 * else. It does not create items, currency or blocks.</p>
 */
public final class RagnarokTask extends BukkitRunnable {

    private static final Set<RagnarokTask> LIVE = ConcurrentHashMap.newKeySet();

    private static final Color SPARK = Color.fromRGB(0x9FD8FF);
    private static final Color DEEP = Color.fromRGB(0x2A1E52);

    private final ReliquaryPlugin plugin;
    private final Player caster;
    private final ReliquaryConfig.Ragnarok settings;
    private final List<ItemDisplay> orbs = new ArrayList<>();
    private final ItemStack hammer;
    private BossBar bar;

    private int ticks;
    private int sinceStrike;

    public RagnarokTask(ReliquaryPlugin plugin, Player caster, ReliquaryConfig.Ragnarok settings) {
        this.plugin = plugin;
        this.caster = caster;
        this.settings = settings;
        this.hammer = plugin.items().get(dev.reliquary.item.impl.Mjolnir.ID)
                .create(caster.getUniqueId());
    }

    public static void begin(ReliquaryPlugin plugin, Player caster, ReliquaryConfig.Ragnarok settings) {
        RagnarokTask task = new RagnarokTask(plugin, caster, settings);
        LIVE.add(task);
        task.open();
        task.runTaskTimer(plugin, 0L, 2L);
    }

    public static boolean isActive(Player player) {
        for (RagnarokTask task : LIVE) {
            if (task.caster.getUniqueId().equals(player.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    public static void cancelAll() {
        for (RagnarokTask task : LIVE) {
            task.close();
            task.cancel();
        }
        LIVE.clear();
    }

    private void open() {
        Spectacle.stormSky(caster);
        Spectacle.announce(caster, "&bRAGNARÖK", "&7the sky is yours");
        Spectacle.thunder(plugin, caster, 1.4f);
        bar = Spectacle.gauge(caster, Component.text("RAGNARÖK", NamedTextColor.AQUA),
                BossBar.Color.RED);
        if (plugin.config().effects.particles) {
            StormArcs.shockwave(caster.getLocation(), 8.0D, 1.1D, caster);
            ParticleFX.torus(caster.getLocation().add(0.0D, 0.2D, 0.0D), 6.0D, 72, SPARK, DEEP,
                    plugin.config().effects.fxDensity);
        }
        if (settings.orbs > 0) {
            for (int i = 0; i < settings.orbs; i++) {
                orbs.add(DisplayRig.item(caster.getLocation(), hammer, 0.9F, 0.9F));
            }
        }
    }

    @Override
    public void run() {
        if (!caster.isOnline() || caster.isDead()) {
            close();
            cancel();
            return;
        }
        ticks += 2;
        double remaining = 1.0D - (ticks / (double) Math.max(1, settings.durationMs / 50L));
        if (bar != null) {
            bar.progress((float) Math.max(0.0D, Math.min(1.0D, remaining)));
            bar.name(Component.text("RAGNARÖK  ", NamedTextColor.AQUA)
                    .append(Component.text(Math.max(0, settings.durationMs - ticks * 50L) / 1000L + "s",
                            NamedTextColor.WHITE)));
        }

        orbit();
        if (plugin.config().effects.particles) {
            ambient();
        }

        sinceStrike += 2;
        int cadence = Math.max(4, 20 / Math.max(1, settings.strikesPerSecond));
        if (sinceStrike >= cadence) {
            sinceStrike = 0;
            strike();
        }

        if (ticks >= settings.durationMs / 50L) {
            finale();
            close();
            cancel();
        }
    }

    /** Six hammers orbiting the caster. The client interpolates between these poses. */
    private void orbit() {
        if (orbs.isEmpty()) {
            return;
        }
        Location centre = caster.getLocation();
        for (int i = 0; i < orbs.size(); i++) {
            ItemDisplay orb = orbs.get(i);
            if (orb == null || !orb.isValid()) {
                continue;
            }
            double angle = ticks * 0.09D + (Math.PI * 2 / orbs.size()) * i;
            double radius = 3.2D + Math.sin(ticks * 0.05D + i) * 0.5D;
            double y = 1.1D + Math.sin(ticks * 0.07D + i * 1.3D) * 0.7D;
            Location at = centre.clone().add(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
            at.setYaw((float) Math.toDegrees(-angle) + 90.0F);
            orb.teleport(at);
            DisplayRig.pose(orb, (float) Math.toDegrees(angle) + ticks * 6.0F, 0.9F, 0.0F);
            if (plugin.config().effects.particles) {
                orb.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 1, 0.05D, 0.05D, 0.05D, 0.0D);
            }
        }
    }

    /** The storm's texture: a ground ring, updrafts, and dust falling out of the sky. */
    private void ambient() {
        double density = plugin.config().effects.fxDensity;
        Location centre = caster.getLocation();
        StormArcs.drawRing(centre, 7.0D, 40, Particle.ELECTRIC_SPARK);
        ParticleFX.torus(centre.clone().add(0.0D, 0.15D, 0.0D), 7.0D, 56, SPARK, DEEP, density);
        for (int i = 0; i < 10; i++) {
            double angle = Math.random() * Math.PI * 2;
            double r = 1.0D + Math.random() * 6.0D;
            Location at = centre.clone().add(Math.cos(angle) * r, 6.0D + Math.random() * 6.0D,
                    Math.sin(angle) * r);
            centre.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0.0D, -0.35D, 0.0D, 0.01D);
        }
        if (ticks % 20 == 0) {
            centre.getWorld().spawnParticle(Particle.CLOUD, centre.clone().add(0.0D, 9.0D, 0.0D),
                    14, 5.0D, 0.6D, 5.0D, 0.02D);
        }
    }

    /** One strike: an enemy, a channel drawn from the sky, and a clap of thunder. */
    private void strike() {
        List<LivingEntity> targets = StormArcs.nearby(caster.getLocation(), settings.radius, caster);
        if (targets.isEmpty()) {
            return;
        }
        LivingEntity target = targets.get((int) (Math.random() * targets.size()));
        Location at = target.getLocation();
        plugin.guard().enter();
        try {
            StormDamage.hurt(plugin, caster, target, settings.damage);
        } finally {
            plugin.guard().exit();
        }
        at.getWorld().strikeLightningEffect(at);
        StormArcs.drawArc(at.clone().add(0.0D, 14.0D, 0.0D), at, 16, 0.45D);
        if (plugin.config().effects.particles) {
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            ParticleFX.torus(at.clone().add(0.0D, 0.2D, 0.0D), 2.4D, 24, SPARK, DEEP,
                    plugin.config().effects.fxDensity);
        }
        Spectacle.thunder(plugin, caster, 1.1f);
    }

    /** The break: eight points at once, a shockwave, and the text that tells you it is over. */
    private void finale() {
        Location centre = caster.getLocation();
        for (int i = 0; i < 8; i++) {
            double angle = (Math.PI * 2 / 8) * i;
            Location at = centre.clone().add(Math.cos(angle) * 6.0D, 0.0D, Math.sin(angle) * 6.0D);
            at.getWorld().strikeLightningEffect(at);
            for (LivingEntity entity : StormArcs.nearby(at, 2.6D, caster)) {
                plugin.guard().enter();
                try {
                    StormDamage.hurt(plugin, caster, entity, settings.damage * 0.75D);
                } finally {
                    plugin.guard().exit();
                }
            }
            StormArcs.drawArc(at.clone().add(0.0D, 12.0D, 0.0D), at, 10, 0.4D);
        }
        StormArcs.shockwave(centre, 12.0D, 1.6D, caster);
        if (plugin.config().effects.particles) {
            centre.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, centre, 3, 2.0D, 1.0D, 2.0D, 0.0D);
            ParticleFX.torus(centre.clone().add(0.0D, 0.4D, 0.0D), 10.0D, 96, SPARK, DEEP,
                    plugin.config().effects.fxDensity);
        }
        Spectacle.thunder(plugin, caster, 1.6f);
        Spectacle.announce(caster, "&bTHE SKY ANSWERS", "&7Ragnarök ends");
        // throw the nearest mobs upward - the storm's parting gift
        for (LivingEntity entity : StormArcs.nearby(centre, 8.0D, caster)) {
            Vector push = entity.getLocation().toVector().subtract(centre.toVector()).normalize()
                    .multiply(0.4D).setY(0.9D);
            entity.setVelocity(entity.getVelocity().add(push));
        }
    }

    /** Always safe to call twice: displays are discarded, the bar is hidden, the sky is restored. */
    private void close() {
        LIVE.remove(this);
        for (ItemDisplay orb : orbs) {
            DisplayRig.discard(orb);
        }
        orbs.clear();
        if (bar != null) {
            Spectacle.hide(caster, bar);
            bar = null;
        }
        Spectacle.restoreSky(caster);
    }

    /** A hammer display used by the caller's own inventory is not the item - it is only a puppet. */
    @SuppressWarnings("unused")
    private ItemStack puppetStack() {
        return hammer.getType() == Material.AIR ? new ItemStack(Material.MACE) : hammer;
    }
}
