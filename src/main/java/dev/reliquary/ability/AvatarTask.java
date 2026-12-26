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

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thunder Avatar: for a short while you <em>are</em> the storm.
 *
 * <p>Two shard displays sit behind the shoulders and sweep like wings - real geometry, so they read
 * as a silhouette change rather than a particle aura - while an electrical sheath plays around the
 * body and anything that comes close gets hit by the aura. Flight comes from the same
 * {@code FlightService} as Skyward, so it is taken back on expiry, on quit, on death and on disable
 * exactly like every other flight in the plugin.</p>
 *
 * <p>Balance: the aura only damages <em>other</em> entities (never the caster), it is capped in
 * radius and cadence, and the ability is time-boxed by config with a long cooldown. Nothing here
 * generates items or money.</p>
 */
public final class AvatarTask extends BukkitRunnable {

    private static final Set<AvatarTask> LIVE = ConcurrentHashMap.newKeySet();

    private final ReliquaryPlugin plugin;
    private final Player caster;
    private final ReliquaryConfig.Avatar settings;
    private final ItemDisplay[] wings = new ItemDisplay[2];
    private BossBar bar;

    private int ticks;

    private AvatarTask(ReliquaryPlugin plugin, Player caster, ReliquaryConfig.Avatar settings) {
        this.plugin = plugin;
        this.caster = caster;
        this.settings = settings;
    }

    public static void begin(ReliquaryPlugin plugin, Player caster, ReliquaryConfig.Avatar settings) {
        AvatarTask task = new AvatarTask(plugin, caster, settings);
        LIVE.add(task);
        task.open();
        task.runTaskTimer(plugin, 0L, 2L);
    }

    public static boolean isActive(Player player) {
        for (AvatarTask task : LIVE) {
            if (task.caster.getUniqueId().equals(player.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    public static void cancelAll() {
        for (AvatarTask task : LIVE) {
            task.close();
            task.cancel();
        }
        LIVE.clear();
    }

    private void open() {
        plugin.flight().grant(caster, settings.durationMs);
        Spectacle.announce(caster, "&bTHUNDER AVATAR", "&7the storm wears you");
        Spectacle.thunder(plugin, caster, 1.0f);
        bar = Spectacle.gauge(caster, Component.text("THUNDER AVATAR", NamedTextColor.AQUA),
                BossBar.Color.BLUE);
        ItemStack shard = new ItemStack(Material.AMETHYST_SHARD);
        Location base = caster.getLocation();
        wings[0] = DisplayRig.blade(base, shard, 2.6F, 0.35F);
        wings[1] = DisplayRig.blade(base, shard, 2.6F, 0.35F);
    }

    @Override
    public void run() {
        if (!caster.isOnline() || caster.isDead()) {
            close();
            cancel();
            return;
        }
        ticks += 2;
        double progress = 1.0D - (ticks / (double) Math.max(1, settings.durationMs / 50L));
        if (bar != null) {
            bar.progress((float) Math.max(0.0D, Math.min(1.0D, progress)));
        }

        poseWings();
        if (plugin.config().effects.particles) {
            sheath();
        }
        if (ticks % 10 == 0) {
            aura();
        }
        if (ticks >= settings.durationMs / 50L) {
            close();
            cancel();
        }
    }

    /** The wings: two stretched shards behind the shoulders, sweeping with the player's heading. */
    private void poseWings() {
        Location eye = caster.getEyeLocation();
        Vector back = eye.getDirection().clone().multiply(-0.55D).setY(0.0D);
        Vector right = new Vector(-eye.getDirection().getZ(), 0.0D, eye.getDirection().getX())
                .normalize().multiply(0.45D);
        double sweep = Math.sin(ticks * 0.12D) * 0.35D;
        for (int side = 0; side < 2; side++) {
            ItemDisplay wing = wings[side];
            if (wing == null || !wing.isValid()) {
                continue;
            }
            Vector offset = side == 0 ? right.clone().multiply(-1) : right.clone();
            Location at = eye.clone().add(back).add(offset).add(0.0D, 0.15D + sweep * 0.1D, 0.0D);
            at.setYaw(caster.getLocation().getYaw() + (side == 0 ? 35.0F : -35.0F));
            wing.teleport(at);
            DisplayRig.pose(wing, caster.getLocation().getYaw() + (side == 0 ? 20.0F : -20.0F),
                    1.0F + (float) sweep * 0.25F, (float) sweep * 0.2F);
        }
    }

    /** The sheath: electrical arcs crawling up the body and a haze at the feet. */
    private void sheath() {
        double density = plugin.config().effects.fxDensity;
        Location centre = caster.getLocation().add(0.0D, 1.0D, 0.0D);
        ParticleFX.helix(centre, 0.75D, 2.0D, 26, 2, Color.WHITE, Color.fromRGB(0x2A1E52), density);
        centre.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, centre, 6, 0.5D, 0.9D, 0.5D, 0.08D);
        if (ticks % 10 == 0) {
            ParticleFX.torus(caster.getLocation().add(0.0D, 0.15D, 0.0D), 1.6D, 30,
                    Color.fromRGB(0x9FD8FF), Color.fromRGB(0x2A1E52), density);
        }
    }

    /** The aura: everything hostile inside the radius takes a tick of damage. */
    private void aura() {
        for (LivingEntity entity : StormArcs.nearby(caster.getLocation(), settings.auraRadius, caster)) {
            plugin.guard().enter();
            try {
                StormDamage.hurt(plugin, caster, entity, settings.auraDamage);
            } finally {
                plugin.guard().exit();
            }
            StormArcs.drawArc(caster.getLocation().add(0.0D, 1.2D, 0.0D),
                    entity.getLocation().add(0.0D, 1.0D, 0.0D), 8, 0.25D);
        }
    }

    private void close() {
        LIVE.remove(this);
        for (int i = 0; i < wings.length; i++) {
            DisplayRig.discard(wings[i]);
            wings[i] = null;
        }
        if (bar != null) {
            Spectacle.hide(caster, bar);
            bar = null;
        }
        if (caster.isOnline()) {
            caster.sendActionBar(Component.text("The storm settles.", NamedTextColor.AQUA));
        }
    }
}
