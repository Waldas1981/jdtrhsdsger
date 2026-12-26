package dev.reliquary.config;

import dev.reliquary.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Immutable, validated snapshot of config.yml.
 *
 * <p>Every value is clamped into a sane range on load and out-of-range values are reported, so a
 * typo in the config produces a warning instead of a broken ability (or a division by zero).</p>
 */
public final class ReliquaryConfig {

    public final Set<String> disabledWorlds;
    public final ResourcePack resourcePack;
    public final Effects effects;
    public final long claimWindowMs;
    public final Mjolnir mjolnir;

    private ReliquaryConfig(Set<String> disabledWorlds, ResourcePack resourcePack, Effects effects,
                           long claimWindowMs, Mjolnir mjolnir) {
        this.disabledWorlds = disabledWorlds;
        this.resourcePack = resourcePack;
        this.effects = effects;
        this.claimWindowMs = claimWindowMs;
        this.mjolnir = mjolnir;
    }

    public static ReliquaryConfig load(FileConfiguration cfg, Logger log) {
        Set<String> worlds = new LinkedHashSet<>();
        for (String world : cfg.getStringList("disabled-worlds")) {
            if (world != null && !world.isBlank()) {
                worlds.add(world.toLowerCase(java.util.Locale.ROOT));
            }
        }

        Mjolnir mjolnir = Mjolnir.load(cfg, log);

        return new ReliquaryConfig(
                worlds,
                ResourcePack.load(cfg, log),
                Effects.load(cfg, log),
                clamp(log, "worthy.claim-window-ms", cfg.getLong("worthy.claim-window-ms", 60_000L), 0L, 604_800_000L),
                mjolnir);
    }

    public boolean abilitiesAllowedIn(String worldName) {
        return worldName != null && !disabledWorlds.contains(worldName.toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Cosmetics: particles and sounds. Both are client-side only, so a player on a potato can be
     * spared the particles without losing a single point of damage.
     */
    public static final class Effects {
        public final boolean particles;
        public final boolean sounds;
        public final int trailParticles;

        private Effects(boolean particles, boolean sounds, int trailParticles) {
            this.particles = particles;
            this.sounds = sounds;
            this.trailParticles = trailParticles;
        }

        static Effects load(FileConfiguration cfg, Logger log) {
            return new Effects(
                    cfg.getBoolean("effects.particles", true),
                    cfg.getBoolean("effects.sounds", true),
                    (int) clamp(log, "effects.trail-particles",
                            cfg.getInt("effects.trail-particles", 3), 0L, 16L));
        }
    }

    /**
     * Everything about getting the pack to the client.
     *
     * <p>The pack ships inside the jar, so the default is {@code embedded}: Reliquary starts its own
     * tiny HTTP server and advertises that url. Setting {@code resource-pack.url} switches to an
     * externally hosted pack instead, which is the right choice when the server cannot open a
     * second port (most managed hosts).</p>
     */
    public static final class ResourcePack {
        public final boolean enabled;
        public final String externalUrl;
        public final Component prompt;
        public final boolean force;
        public final boolean embedded;
        public final String bindAddress;
        public final int port;
        public final String publicHost;
        public final String path;

        private ResourcePack(boolean enabled, String externalUrl, Component prompt, boolean force,
                             boolean embedded, String bindAddress, int port, String publicHost, String path) {
            this.enabled = enabled;
            this.externalUrl = externalUrl;
            this.prompt = prompt;
            this.force = force;
            this.embedded = embedded;
            this.bindAddress = bindAddress;
            this.port = port;
            this.publicHost = publicHost;
            this.path = path;
        }

        static ResourcePack load(FileConfiguration cfg, Logger log) {
            boolean enabled = cfg.getBoolean("resource-pack.enabled", true);

            String external = cfg.getString("resource-pack.url", "");
            if (external == null) {
                external = "";
            }
            external = external.trim();
            if (!external.isEmpty() && !external.startsWith("https://")) {
                log.warning("resource-pack.url must start with https:// - clients reject it otherwise. "
                        + "Ignoring it and using the built-in pack server instead.");
                external = "";
            }

            boolean force = cfg.getBoolean("resource-pack.force", false);
            if (force) {
                log.warning("resource-pack.force is true: players who decline the pack are disconnected "
                        + "from the server. Set it to false unless the pack is genuinely required.");
            }

            String bind = cfg.getString("resource-pack.embedded.bind-address", "0.0.0.0");
            if (bind == null || bind.isBlank()) {
                bind = "0.0.0.0";
            }

            String publicHost = cfg.getString("resource-pack.embedded.public-host", "");
            String path = cfg.getString("resource-pack.embedded.path", "/reliquary/pack.zip");

            return new ResourcePack(
                    enabled,
                    external,
                    Text.of(cfg.getString("resource-pack.prompt", "")),
                    force,
                    cfg.getBoolean("resource-pack.embedded.enabled", true),
                    bind.trim(),
                    (int) clamp(log, "resource-pack.embedded.port",
                            cfg.getInt("resource-pack.embedded.port", 8123), 1L, 65_535L),
                    publicHost == null ? "" : publicHost.trim(),
                    path == null || path.isBlank() ? "/reliquary/pack.zip" : path.trim());
        }

        /** True when clients will be sent something, whatever the source. */
        public boolean deliverable() {
            return enabled && (!externalUrl.isBlank() || embedded);
        }
    }

    public static final class Mjolnir {
        public final boolean enabled;
        public final String model;
        public final String name;
        public final List<String> lore;
        public final double damageBonus;
        public final Stormcharge stormcharge;
        public final ThrowSettings throwSettings;
        public final Stormcall stormcall;

        private Mjolnir(boolean enabled, String model, String name, List<String> lore, double damageBonus,
                        Stormcharge stormcharge, ThrowSettings throwSettings, Stormcall stormcall) {
            this.enabled = enabled;
            this.model = model;
            this.name = name;
            this.lore = lore;
            this.damageBonus = damageBonus;
            this.stormcharge = stormcharge;
            this.throwSettings = throwSettings;
            this.stormcall = stormcall;
        }

        static Mjolnir load(FileConfiguration cfg, Logger log) {
            String base = "items.mjolnir.";
            List<String> lore = new ArrayList<>(cfg.getStringList(base + "lore"));

            Stormcharge charge = new Stormcharge(
                    (int) clamp(log, base + "stormcharge.hits-required",
                            cfg.getInt(base + "stormcharge.hits-required", 3), 1, 10),
                    clamp(log, base + "stormcharge.decay-ms",
                            cfg.getLong(base + "stormcharge.decay-ms", 8_000L), 0L, 600_000L),
                    clamp(log, base + "stormcharge.bonus-damage",
                            cfg.getDouble(base + "stormcharge.bonus-damage", 2.0D), 0.0D, 40.0D),
                    clamp(log, base + "stormcharge.radius",
                            cfg.getDouble(base + "stormcharge.radius", 2.0D), 0.5D, 8.0D));

            ThrowSettings throwSettings = new ThrowSettings(
                    clamp(log, base + "throw.cooldown-ms",
                            cfg.getLong(base + "throw.cooldown-ms", 7_000L), 500L, 600_000L),
                    clamp(log, base + "throw.range",
                            cfg.getDouble(base + "throw.range", 20.0D), 4.0D, 64.0D),
                    clamp(log, base + "throw.damage",
                            cfg.getDouble(base + "throw.damage", 6.0D), 0.0D, 40.0D),
                    clamp(log, base + "throw.knockback",
                            cfg.getDouble(base + "throw.knockback", 0.8D), 0.0D, 4.0D),
                    clamp(log, base + "throw.speed",
                            cfg.getDouble(base + "throw.speed", 1.4D), 0.4D, 4.0D),
                    clamp(log, base + "throw.disarmed-ms",
                            cfg.getLong(base + "throw.disarmed-ms", 3_000L), 0L, 60_000L));

            Stormcall stormcall = new Stormcall(
                    clamp(log, base + "stormcall.cooldown-ms",
                            cfg.getLong(base + "stormcall.cooldown-ms", 20_000L), 1_000L, 1_800_000L),
                    (int) clamp(log, base + "stormcall.range",
                            cfg.getInt(base + "stormcall.range", 24), 4, 64),
                    (int) clamp(log, base + "stormcall.telegraph-ticks",
                            cfg.getInt(base + "stormcall.telegraph-ticks", 20), 0, 200),
                    clamp(log, base + "stormcall.damage-players",
                            cfg.getDouble(base + "stormcall.damage-players", 3.0D), 0.0D, 40.0D),
                    clamp(log, base + "stormcall.damage-mobs",
                            cfg.getDouble(base + "stormcall.damage-mobs", 5.0D), 0.0D, 60.0D),
                    clamp(log, base + "stormcall.radius",
                            cfg.getDouble(base + "stormcall.radius", 3.0D), 0.5D, 10.0D),
                    cfg.getBoolean(base + "stormcall.require-open-sky", true),
                    cfg.getBoolean(base + "stormcall.ignite", false));

            return new Mjolnir(
                    cfg.getBoolean(base + "enabled", true),
                    cfg.getString(base + "model", "reliquary:mjolnir_3d"),
                    cfg.getString(base + "name", "&3Mjölnir"),
                    lore,
                    clamp(log, base + "damage-bonus", cfg.getDouble(base + "damage-bonus", 1.0D), 0.0D, 20.0D),
                    charge, throwSettings, stormcall);
        }
    }

    public static final class Stormcharge {
        public final int hitsRequired;
        public final long decayMs;
        public final double bonusDamage;
        public final double radius;

        Stormcharge(int hitsRequired, long decayMs, double bonusDamage, double radius) {
            this.hitsRequired = hitsRequired;
            this.decayMs = decayMs;
            this.bonusDamage = bonusDamage;
            this.radius = radius;
        }
    }

    public static final class ThrowSettings {
        public final long cooldownMs;
        public final double range;
        public final double damage;
        public final double knockback;
        public final double speed;
        public final long disarmedMs;

        ThrowSettings(long cooldownMs, double range, double damage, double knockback, double speed, long disarmedMs) {
            this.cooldownMs = cooldownMs;
            this.range = range;
            this.damage = damage;
            this.knockback = knockback;
            this.speed = speed;
            this.disarmedMs = disarmedMs;
        }
    }

    public static final class Stormcall {
        public final long cooldownMs;
        public final int range;
        public final int telegraphTicks;
        public final double damagePlayers;
        public final double damageMobs;
        public final double radius;
        public final boolean requireOpenSky;
        public final boolean ignite;

        Stormcall(long cooldownMs, int range, int telegraphTicks, double damagePlayers, double damageMobs,
                  double radius, boolean requireOpenSky, boolean ignite) {
            this.cooldownMs = cooldownMs;
            this.range = range;
            this.telegraphTicks = telegraphTicks;
            this.damagePlayers = damagePlayers;
            this.damageMobs = damageMobs;
            this.radius = radius;
            this.requireOpenSky = requireOpenSky;
            this.ignite = ignite;
        }
    }

    private static double clamp(Logger log, String path, double value, double min, double max) {
        if (Double.isNaN(value) || value < min || value > max) {
            log.warning("config " + path + " = " + value + " is outside [" + min + ", " + max + "], clamping");
            return Math.max(min, Math.min(max, value));
        }
        return value;
    }

    private static long clamp(Logger log, String path, long value, long min, long max) {
        if (value < min || value > max) {
            log.warning("config " + path + " = " + value + " is outside [" + min + ", " + max + "], clamping");
            return Math.max(min, Math.min(max, value));
        }
        return value;
    }
}
