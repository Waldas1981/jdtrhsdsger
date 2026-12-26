package dev.reliquary.item.impl;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.HammerThrowTask;
import dev.reliquary.ability.ParticleFX;
import dev.reliquary.ability.StormArcs;
import dev.reliquary.ability.StormDiveTask;
import dev.reliquary.ability.StormcallTask;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemKeys;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.ReliquaryItem;
import dev.reliquary.service.StormDamage;
import dev.reliquary.service.TimedFlags;
import dev.reliquary.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Vector;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Mjölnir: the Thor relic.
 *
 * <ul>
 *   <li><b>Stormcharge</b> (passive) - every landed melee hit adds a charge; at
 *       {@code hits-required} the next hit calls a visual lightning bolt and damages everything
 *       around the victim.</li>
 *   <li><b>Worthy</b> (passive) - only the owner may lift it; handled in the pickup listener.</li>
 *   <li><b>Hammer Throw</b> (right-click) - the hammer flies out, hits, and returns. The throw
 *       starts a disarm window, which is the counterplay.</li>
 *   <li><b>Stormcall</b> (sneak + right-click) - telegraphed lightning at a point that must have
 *       open sky above it, so it cannot be used to wreck somebody's base.</li>
 * </ul>
 */
public final class Mjolnir implements ReliquaryItem {

    public static final String ID = "mjolnir";
    public static final String ABILITY_THROW = "throw";
    public static final String ABILITY_STORMCALL = "stormcall";
    public static final String ABILITY_SKYWARD = "skyward";
    public static final String ABILITY_DASH = "dash";
    public static final String ABILITY_WARD = "ward";
    public static final String ABILITY_CHAIN = "chain";
    public static final String ABILITY_SLAM = "slam";
    public static final String ABILITY_LEAP = "leap";
    public static final String ABILITY_DIVE = "dive";
    public static final String ABILITY_SUMMON = "summon";
    public static final String ABILITY_RAGNAROK = "ragnarok";
    public static final String ABILITY_METEOR = "meteor";
    public static final String ABILITY_AVATAR = "avatar";

    private static final Sound THROW_SOUND =
            Sound.sound(Key.key("minecraft:item.trident.throw"), Sound.Source.PLAYER, 1.0f, 0.8f);
    private static final Sound CHARGE_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 0.6f, 1.6f);
    private static final Sound STORMCALL_SOUND =
            Sound.sound(Key.key("minecraft:block.beacon.activate"), Sound.Source.PLAYER, 0.8f, 1.4f);
    private static final Sound SKYWARD_SOUND =
            Sound.sound(Key.key("minecraft:item.trident.riptide_2"), Sound.Source.PLAYER, 0.9f, 1.2f);
    private static final Sound DASH_SOUND =
            Sound.sound(Key.key("minecraft:entity.phantom.flap"), Sound.Source.PLAYER, 1.0f, 1.6f);
    private static final Sound WARD_SOUND =
            Sound.sound(Key.key("minecraft:block.beacon.power_select"), Sound.Source.PLAYER, 0.9f, 1.5f);
    private static final Sound CHAIN_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.impact"), Sound.Source.PLAYER, 1.0f, 1.3f);
    private static final Sound SLAM_SOUND =
            Sound.sound(Key.key("minecraft:item.mace.smash_ground"), Sound.Source.PLAYER, 1.0f, 1.0f);
    private static final Sound LEAP_SOUND =
            Sound.sound(Key.key("minecraft:entity.wind_charge.wind_burst"), Sound.Source.PLAYER, 1.0f, 1.1f);
    private static final Sound DIVE_SOUND =
            Sound.sound(Key.key("minecraft:entity.ravager.roar"), Sound.Source.PLAYER, 0.8f, 1.4f);

    private static final Sound SUMMON_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 1.2f, 1.0f);
    private static final Sound RAGNAROK_SOUND =
            Sound.sound(Key.key("minecraft:entity.warden.sonic_boom"), Sound.Source.PLAYER, 1.0f, 0.8f);
    private static final Sound METEOR_SOUND =
            Sound.sound(Key.key("minecraft:entity.ender_dragon.growl"), Sound.Source.PLAYER, 1.0f, 0.6f);
    private static final Sound AVATAR_SOUND =
            Sound.sound(Key.key("minecraft:item.trident.thunder"), Sound.Source.PLAYER, 1.2f, 1.1f);

    private final ReliquaryPlugin plugin;

    public Mjolnir(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public ItemStack create(UUID owner) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;

        ItemStack stack = new ItemStack(Material.MACE);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            plugin.getLogger().severe("Could not read ItemMeta for MACE - item will be inert.");
            return stack;
        }

        meta.displayName(Text.of(cfg.name));

        List<Component> lore = new ArrayList<>();
        for (String line : cfg.lore) {
            lore.add(Text.of(line));
        }
        meta.lore(lore);

        meta.setRarity(ItemRarity.EPIC);
        meta.setEnchantmentGlintOverride(Boolean.TRUE);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

        // An empty model means "no resource pack on this server": leave the item_model component
        // off so the item simply looks like a vanilla mace. Without this, a client that has not
        // installed the pack renders the magenta/black missing-model texture instead.
        if (cfg.model == null || cfg.model.isBlank()) {
            plugin.getLogger().fine("items.mjolnir.model is empty - using the vanilla mace model");
        } else {
            NamespacedKey model = NamespacedKey.fromString(cfg.model);
            if (model == null) {
                plugin.getLogger().warning("items.mjolnir.model '" + cfg.model + "' is not a valid "
                        + "namespaced key (expected e.g. reliquary:mjolnir_3d). Falling back to the "
                        + "vanilla mace model.");
            } else {
                meta.setItemModel(model);
            }
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(ItemKeys.ID, PersistentDataType.STRING, ID);
        pdc.set(ItemKeys.CHARGES, PersistentDataType.INTEGER, 0);
        pdc.set(ItemKeys.CHARGED_AT, PersistentDataType.LONG, 0L);
        if (owner != null) {
            pdc.set(ItemKeys.OWNER, PersistentDataType.STRING, owner.toString());
        }

        stack.setItemMeta(meta);
        return stack;
    }

    // ------------------------------------------------------------------ abilities

    /** Right-click: throw the hammer. Returns false when the ability did not fire. */
    public boolean throwHammer(Player player, ItemStack stack) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;
        if (!cfg.enabled) {
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0) {
            player.sendActionBar(Component.text("Disarmed for " + seconds(disarmed) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ABILITY_THROW);
        if (remaining > 0) {
            player.sendActionBar(Component.text("Hammer Throw: " + seconds(remaining) + "s",
                    NamedTextColor.GRAY));
            return false;
        }

        plugin.cooldowns().start(player, stack, ABILITY_THROW, cfg.throwSettings.cooldownMs);
        plugin.disarm().disarm(player.getUniqueId(), cfg.throwSettings.disarmedMs);
        playSound(player, THROW_SOUND);
        if (plugin.config().effects.particles) {
            // a short swirl in the throwing hand so the launch has a visual tell as well as a sound
            Location hand = player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(0.5D))
                    .subtract(0.0D, 0.25D, 0.0D);
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, hand, 12, 0.18D, 0.18D, 0.18D, 0.04D);
            player.getWorld().spawnParticle(Particle.CRIT, hand, 6, 0.2D, 0.2D, 0.2D, 0.06D);
        }

        new HammerThrowTask(plugin, player, stack.clone(), cfg.throwSettings)
                .runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    /** Sneak + right-click: call lightning down on the aimed point. */
    public boolean stormcall(Player player, ItemStack stack) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;
        if (!cfg.enabled) {
            return false;
        }
        if (!player.hasPermission("reliquary.item.mjolnir.stormcall")) {
            player.sendActionBar(Component.text("You cannot call the storm.", NamedTextColor.RED));
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0) {
            player.sendActionBar(Component.text("Disarmed for " + seconds(disarmed) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ABILITY_STORMCALL);
        if (remaining > 0) {
            player.sendActionBar(Component.text("Stormcall: " + seconds(remaining) + "s",
                    NamedTextColor.GRAY));
            return false;
        }

        Location target = resolveTarget(player, cfg.stormcall.range);
        if (target == null || target.getWorld() == null) {
            player.sendActionBar(Component.text("No target in range.", NamedTextColor.GRAY));
            return false;
        }
        if (cfg.stormcall.requireOpenSky && !hasOpenSky(target)) {
            player.sendActionBar(Component.text("The storm needs open sky.", NamedTextColor.RED));
            return false;
        }

        plugin.cooldowns().start(player, stack, ABILITY_STORMCALL, cfg.stormcall.cooldownMs);
        playSound(player, STORMCALL_SOUND);
        if (plugin.config().effects.particles) {
            player.getWorld().spawnParticle(Particle.ENCHANT, player.getLocation().add(0.0D, 1.0D, 0.0D),
                    24, 0.6D, 0.9D, 0.6D, 0.6D);
        }

        new StormcallTask(plugin, player, target, cfg.stormcall).runTaskTimer(plugin, 1L, 2L);
        return true;
    }

    /**
     * F: temporary flight.
     *
     * <p>Uses real flight rather than levitation so the player can steer, and the flight is always
     * taken back by {@code FlightService} - on expiry, on quit, on death, on disable.</p>
     */
    public boolean skyward(Player player, ItemStack stack) {
        ReliquaryConfig.Skyward cfg = plugin.config().mjolnir.skyward;
        if (!ready(player, stack, ABILITY_SKYWARD, cfg.enabled)) {
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_SKYWARD, cfg.cooldownMs);
        plugin.flight().grant(player, cfg.durationMs);
        playSound(player, SKYWARD_SOUND);
        if (plugin.config().effects.particles) {
            player.getWorld().spawnParticle(Particle.END_ROD, player.getLocation(), 30, 0.4D, 0.6D, 0.4D, 0.05D);
        }
        player.sendActionBar(Component.text("Skyward for " + seconds(cfg.durationMs) + "s",
                NamedTextColor.AQUA));
        return true;
    }

    /** Sneak + F: a short forward blink with a moment of immunity. */
    public boolean dash(Player player, ItemStack stack) {
        ReliquaryConfig.Dash cfg = plugin.config().mjolnir.dash;
        if (!ready(player, stack, ABILITY_DASH, cfg.enabled)) {
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_DASH, cfg.cooldownMs);

        Vector direction = player.getEyeLocation().getDirection().clone();
        direction.setY(0);
        if (direction.lengthSquared() < 1.0E-4D) {
            direction = player.getLocation().getDirection().setY(0);
        }
        direction.normalize().multiply(cfg.speed).setY(0.22D);
        player.setVelocity(direction);

        plugin.flags().set(player.getUniqueId(), TimedFlags.DASH_IMMUNITY, cfg.invulnerableMs);
        plugin.flags().set(player.getUniqueId(), TimedFlags.FALL_IMMUNITY, Math.max(1_200L, cfg.invulnerableMs + 800L));
        playSound(player, DASH_SOUND);
        if (plugin.config().effects.particles) {
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, player.getLocation(), 20,
                    0.3D, 0.2D, 0.3D, 0.08D);
        }
        player.sendActionBar(Component.text("Thunder Dash", NamedTextColor.AQUA));
        return true;
    }

    /** Q: a damage-reduction window, implemented as its own multiplier rather than a potion. */
    public boolean ward(Player player, ItemStack stack) {
        ReliquaryConfig.Ward cfg = plugin.config().mjolnir.ward;
        if (!ready(player, stack, ABILITY_WARD, cfg.enabled)) {
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_WARD, cfg.cooldownMs);
        plugin.flags().set(player.getUniqueId(), TimedFlags.WARD, cfg.durationMs);
        playSound(player, WARD_SOUND);
        if (plugin.config().effects.particles) {
            StormArcs.drawRing(player.getLocation(), 1.2D, 20, Particle.END_ROD);
            player.getWorld().spawnParticle(Particle.ENCHANTED_HIT, player.getLocation().add(0.0D, 1.0D, 0.0D),
                    16, 0.5D, 0.8D, 0.5D, 0.05D);
        }
        player.sendActionBar(Component.text("Storm Ward: -" +
                Math.round((1.0D - cfg.damageMultiplier) * 100) + "% damage for "
                + seconds(cfg.durationMs) + "s", NamedTextColor.AQUA));
        return true;
    }

    /** Sneak + Q: lightning that hops between up to {@code max-targets} enemies, weakening each hop. */
    public boolean chainLightning(Player player, ItemStack stack) {
        ReliquaryConfig.Chain cfg = plugin.config().mjolnir.chain;
        if (!ready(player, stack, ABILITY_CHAIN, cfg.enabled)) {
            return false;
        }

        Location origin = player.getEyeLocation();
        List<LivingEntity> targets = StormArcs.nearby(player.getLocation(), cfg.radius, player);
        if (cfg.maxTargets > 0 && plugin.config().marks.chainPreference) {
            // Marked prey first: the chain is a finisher, so it should reach the target the player has
            // already been working on rather than whichever mob happens to be nearest. Stable sort, so
            // distance still decides between two marked or two unmarked targets.
            targets.sort(java.util.Comparator.comparing(target -> !plugin.marks().isMarked(target)));
        }
        if (targets.isEmpty()) {
            player.sendActionBar(Component.text("Nothing to chain to.", NamedTextColor.GRAY));
            return false;
        }

        plugin.cooldowns().start(player, stack, ABILITY_CHAIN, cfg.cooldownMs);
        playSound(player, CHAIN_SOUND);

        int hit = 0;
        Location from = origin;
        double damage = cfg.damage;
        plugin.guard().enter();
        try {
            for (LivingEntity target : targets) {
                if (hit >= cfg.maxTargets) {
                    break;
                }
                Location to = target.getLocation().clone().add(0.0D, 1.0D, 0.0D);
                if (plugin.config().effects.particles) {
                    StormArcs.drawArc(from, to, 14, 0.35D);
                }
                if (damage > 0) {
                    StormDamage.hurt(plugin, player, target, damage);
                }
                target.getWorld().strikeLightningEffect(target.getLocation());
                from = to;
                damage *= cfg.falloff;
                hit++;
                if (target.isDead()) {
                    continue;
                }
            }
        } finally {
            plugin.guard().exit();
        }

        player.sendActionBar(Component.text("Chain Lightning: " + hit + " target" + (hit == 1 ? "" : "s"),
                NamedTextColor.AQUA));
        return true;
    }

    /** Sneak + left-click: shockwave around whatever you just hit. */
    public boolean slam(Player player, ItemStack stack, LivingEntity victim) {
        ReliquaryConfig.Slam cfg = plugin.config().mjolnir.slam;
        if (!ready(player, stack, ABILITY_SLAM, cfg.enabled)) {
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_SLAM, cfg.cooldownMs);

        Location centre = victim.getLocation().clone().add(0.0D, 0.3D, 0.0D);
        plugin.guard().enter();
        try {
            for (LivingEntity living : StormArcs.nearby(centre, cfg.radius, player)) {
                if (living.getUniqueId().equals(victim.getUniqueId())) {
                    continue;
                }
                if (cfg.damage > 0) {
                    StormDamage.hurt(plugin, player, living, cfg.damage);
                }
            }
            StormArcs.shockwave(centre, cfg.radius, cfg.knockback, player);
        } finally {
            plugin.guard().exit();
        }

        playSound(player, SLAM_SOUND);
        if (plugin.config().effects.particles) {
            StormArcs.drawRing(centre, cfg.radius, 24, Particle.END_ROD);
            centre.getWorld().spawnParticle(Particle.SMOKE, centre, 18, 0.4D, 0.2D, 0.4D, 0.02D);
            double density = plugin.config().effects.fxDensity;
            // A dust torus that reads as the shockwave, plus shards of the hammer's own texture.
            ParticleFX.torus(centre, cfg.radius, 48, org.bukkit.Color.fromRGB(0x9FD8FF),
                    org.bukkit.Color.fromRGB(0x2A2A55), density);
            ParticleFX.shards(centre, stack, 14, 0.45D, density);
        }
        player.sendActionBar(Component.text("Ground Slam", NamedTextColor.AQUA));
        return true;
    }

    /** Sprint + right-click: a long jump that cannot kill you on landing. */
    public boolean leap(Player player, ItemStack stack) {
        ReliquaryConfig.Leap cfg = plugin.config().mjolnir.leap;
        if (!ready(player, stack, ABILITY_LEAP, cfg.enabled)) {
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_LEAP, cfg.cooldownMs);

        Vector direction = player.getEyeLocation().getDirection().clone();
        direction.setY(0);
        if (direction.lengthSquared() < 1.0E-4D) {
            direction = player.getLocation().getDirection().setY(0);
        }
        direction.normalize().multiply(cfg.forward).setY(cfg.upward);
        player.setVelocity(direction);
        plugin.flags().set(player.getUniqueId(), TimedFlags.FALL_IMMUNITY, cfg.noFallMs);

        playSound(player, LEAP_SOUND);
        if (plugin.config().effects.particles) {
            player.getWorld().spawnParticle(Particle.CLOUD, player.getLocation(), 16, 0.3D, 0.1D, 0.3D, 0.05D);
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, player.getLocation(), 10,
                    0.3D, 0.2D, 0.3D, 0.06D);
        }
        player.sendActionBar(Component.text("Ride the Storm", NamedTextColor.AQUA));
        return true;
    }

    /** Sneak while airborne: dive and explode on impact. */
    public boolean dive(Player player, ItemStack stack) {
        ReliquaryConfig.Dive cfg = plugin.config().mjolnir.dive;
        if (!ready(player, stack, ABILITY_DIVE, cfg.enabled)) {
            return false;
        }
        if (player.isOnGround() || player.isInWater() || player.isInsideVehicle()) {
            player.sendActionBar(Component.text("Storm Dive needs open air.", NamedTextColor.GRAY));
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_DIVE, cfg.cooldownMs);
        plugin.flags().set(player.getUniqueId(), TimedFlags.FALL_IMMUNITY, 6_000L);
        new StormDiveTask(plugin, player, cfg).runTaskTimer(plugin, 1L, 1L);
        playSound(player, DIVE_SOUND);
        player.sendActionBar(Component.text("Storm Dive!", NamedTextColor.AQUA));
        return true;
    }

    /**
     * Common gate for the button abilities: enabled, permission, world, disarm, cooldown.
     *
     * <p>Being disarmed after a throw blocks <em>every</em> ability, which is what makes the throw's
     * 3 s window real counterplay instead of a cosmetic number.</p>
     */
    /**
     * F when Mjolnir is not in hand: call it back.
     *
     * <p>The cooldown lives in {@code TimedFlags} rather than on the item, because the whole point is
     * that the item is somewhere else. A reclaim that is waiting on an item tag could be reset by
     * dropping the hammer, which is exactly the state this ability exists to get you out of.</p>
     */
    public boolean summon(Player player) {
        ReliquaryConfig.Summon cfg = plugin.config().mjolnir.summon;
        if (!cfg.enabled) {
            return false;
        }
        if (!player.hasPermission("reliquary.item.mjolnir.summon")) {
            player.sendActionBar(Component.text("You cannot summon Mjolnir.", NamedTextColor.RED));
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        if (plugin.flags().active(player.getUniqueId(), SUMMON_COOLDOWN)) {
            player.sendActionBar(Component.text("Mjolnir is still gathering.", NamedTextColor.GRAY));
            return false;
        }
        if (!dev.reliquary.ability.SummonTask.attempt(plugin, player, cfg)) {
            return false;
        }
        plugin.flags().set(player.getUniqueId(), SUMMON_COOLDOWN, cfg.cooldownMs);
        playSound(player, SUMMON_SOUND);
        return true;
    }

    /** Sprint + F: Ragnarok - the sky opens over the caster. */
    public boolean ragnarok(Player player, ItemStack stack) {
        ReliquaryConfig.Ragnarok cfg = plugin.config().mjolnir.ragnarok;
        if (!ready(player, stack, ABILITY_RAGNAROK, cfg.enabled)) {
            return false;
        }
        if (dev.reliquary.ability.RagnarokTask.isActive(player)) {
            player.sendActionBar(Component.text("The storm is already yours.", NamedTextColor.GRAY));
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_RAGNAROK, cfg.cooldownMs);
        playSound(player, RAGNAROK_SOUND);
        dev.reliquary.ability.RagnarokTask.begin(plugin, player, cfg);
        return true;
    }

    /** Sprint + Q: Meteor - Mjolnir falls out of the sky onto what you are looking at. */
    public boolean meteor(Player player, ItemStack stack) {
        ReliquaryConfig.Meteor cfg = plugin.config().mjolnir.meteor;
        if (!ready(player, stack, ABILITY_METEOR, cfg.enabled)) {
            return false;
        }
        Location impact = targetLocation(player, cfg.range);
        plugin.cooldowns().start(player, stack, ABILITY_METEOR, cfg.cooldownMs);
        playSound(player, METEOR_SOUND);
        dev.reliquary.ability.MeteorTask.begin(plugin, player, impact, cfg);
        player.sendActionBar(Component.text("Mjolnir falls.", NamedTextColor.AQUA));
        return true;
    }

    /** Sneak + Sprint + F: Avatar - wings, flight and a damage aura for a while. */
    public boolean avatar(Player player, ItemStack stack) {
        ReliquaryConfig.Avatar cfg = plugin.config().mjolnir.avatar;
        if (!ready(player, stack, ABILITY_AVATAR, cfg.enabled)) {
            return false;
        }
        if (dev.reliquary.ability.AvatarTask.isActive(player)) {
            player.sendActionBar(Component.text("You are already the storm.", NamedTextColor.GRAY));
            return false;
        }
        plugin.cooldowns().start(player, stack, ABILITY_AVATAR, cfg.cooldownMs);
        playSound(player, AVATAR_SOUND);
        dev.reliquary.ability.AvatarTask.begin(plugin, player, cfg);
        return true;
    }

    /** The block the player is aiming at, or a point along their look vector when they hit nothing. */
    private Location targetLocation(Player player, double range) {
        org.bukkit.block.Block block = player.getTargetBlockExact((int) Math.ceil(range));
        if (block != null) {
            return block.getLocation().add(0.5D, 1.0D, 0.5D);
        }
        return player.getEyeLocation()
                .add(player.getEyeLocation().getDirection().multiply(Math.min(range, 24.0D)));
    }

    private static final String SUMMON_COOLDOWN = "mjolnir-summon";

    private boolean ready(Player player, ItemStack stack, String ability, boolean enabled) {
        if (!enabled) {
            return false;
        }
        if (!player.hasPermission("reliquary.item.mjolnir." + ability)) {
            player.sendActionBar(Component.text("You cannot use " + ability + ".", NamedTextColor.RED));
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0) {
            player.sendActionBar(Component.text("Disarmed for " + seconds(disarmed) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ability);
        if (remaining > 0) {
            player.sendActionBar(Component.text(capitalise(ability) + ": " + seconds(remaining) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        return true;
    }

    private static String capitalise(String ability) {
        return ability.substring(0, 1).toUpperCase(Locale.ROOT) + ability.substring(1);
    }

    /**
     * Passive: called from the combat listener on a landed melee hit.
     *
     * @return true when the charge released (so the caller can update the action bar)
     */
    public boolean addCharge(Player attacker, ItemStack stack, LivingEntity victim) {
        ReliquaryConfig.Stormcharge cfg = plugin.config().mjolnir.stormcharge;
        long now = System.currentTimeMillis();

        boolean decayed = now - ItemTags.chargedAt(stack) > cfg.decayMs;
        int charges = decayed ? 0 : ItemTags.charges(stack);
        charges++;

        if (charges < cfg.hitsRequired) {
            ItemTags.setCharges(stack, charges);
            ItemTags.setChargedAt(stack, now);
            attacker.sendActionBar(Component.text("Stormcharge " + charges + "/" + cfg.hitsRequired,
                    NamedTextColor.AQUA));
            return false;
        }

        ItemTags.setCharges(stack, 0);
        ItemTags.setChargedAt(stack, now);

        World world = victim.getWorld();
        world.strikeLightningEffect(victim.getLocation());
        playSound(attacker, CHARGE_SOUND);
        if (plugin.config().effects.particles) {
            Location centre = victim.getLocation().add(0.0D, 0.9D, 0.0D);
            world.spawnParticle(Particle.ELECTRIC_SPARK, centre, 26, cfg.radius / 2, 0.7D, cfg.radius / 2, 0.25D);
            world.spawnParticle(Particle.ENCHANTED_HIT, centre, 18, 0.5D, 0.6D, 0.5D, 0.35D);
            double density = plugin.config().effects.fxDensity;
            // The release: a helix of storm light climbing out of the victim, and the hammer's own
            // texture shattering off it.
            ParticleFX.helix(victim.getLocation(), cfg.radius * 0.35D, 2.2D, 54, 3,
                    org.bukkit.Color.WHITE, org.bukkit.Color.fromRGB(0x128186), density);
            ParticleFX.shards(centre, stack, 18, 0.5D, density);
        }

        plugin.guard().enter();
        try {
            for (Entity entity : world.getNearbyEntities(victim.getLocation(), cfg.radius, cfg.radius, cfg.radius)) {
                if (entity.equals(attacker) || !(entity instanceof LivingEntity living) || living.equals(victim)) {
                    continue;
                }
                StormDamage.hurt(plugin, attacker, living, cfg.bonusDamage);
            }
            // the victim takes the bonus separately so the main hit's own damage is not doubled
            // when the charge releases on the killing blow
            if (!victim.isDead()) {
                StormDamage.hurt(plugin, attacker, victim, cfg.bonusDamage);
            }
        } finally {
            plugin.guard().exit();
        }
        attacker.sendActionBar(Component.text("Stormcharge released!", NamedTextColor.AQUA));
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private Location resolveTarget(Player player, int range) {
        Block block = player.getTargetBlockExact(range);
        if (block != null) {
            return block.getLocation().add(0.5D, 1.0D, 0.5D);
        }
        Location eye = player.getEyeLocation();
        Location fallback = eye.clone().add(eye.getDirection().multiply(range));
        return fallback.getBlockY() < player.getWorld().getMinHeight() ? null : fallback;
    }

    private boolean hasOpenSky(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return false;
        }
        int x = location.getBlockX();
        int z = location.getBlockZ();
        for (int y = location.getBlockY() + 1; y < world.getMaxHeight(); y++) {
            if (!world.getBlockAt(x, y, z).getType().isAir()) {
                return false;
            }
        }
        return true;
    }

    /** Every ability sound goes through here so {@code effects.sounds: false} really means silence. */
    private void playSound(Player player, Sound sound) {
        if (plugin.config().effects.sounds) {
            player.playSound(sound);
        }
    }

    private static String seconds(long millis) {
        return String.format(java.util.Locale.ROOT, "%.1f", millis / 1000.0D);
    }
}
