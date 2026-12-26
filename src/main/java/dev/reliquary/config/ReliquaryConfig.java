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
    public final Bounties bounties;
    public final Marks marks;

    private ReliquaryConfig(Set<String> disabledWorlds, ResourcePack resourcePack, Effects effects,
                           long claimWindowMs, Mjolnir mjolnir, Bounties bounties, Marks marks) {
        this.disabledWorlds = disabledWorlds;
        this.resourcePack = resourcePack;
        this.effects = effects;
        this.claimWindowMs = claimWindowMs;
        this.mjolnir = mjolnir;
        this.bounties = bounties;
        this.marks = marks;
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
                mjolnir,
                Bounties.load(cfg, log),
                Marks.load(cfg, log));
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
        /** Sparks crawling over the hammer while it holds a Stormcharge. */
        public final boolean chargedAura;
        public final int chargedAuraIntervalTicks;
        /** The boss-bar HUD showing Stormcharge and the five inputs a player actually watches. */
        public final boolean hud;
        public final int hudIntervalTicks;
        /** Spectral copies of the hammer orbiting the player while it holds a charge. */
        public final boolean ghostHammers;
        /** Floating damage numbers over whatever the hammer hits. */
        public final boolean damageNumbers;
        /** Multiplier on every composite particle effect (1.0 = normal, 0.4 = potato client). */
        public final double fxDensity;

        private Effects(boolean particles, boolean sounds, int trailParticles, boolean chargedAura,
                        int chargedAuraIntervalTicks, boolean hud, int hudIntervalTicks,
                        boolean ghostHammers, boolean damageNumbers, double fxDensity) {
            this.particles = particles;
            this.sounds = sounds;
            this.trailParticles = trailParticles;
            this.chargedAura = chargedAura;
            this.chargedAuraIntervalTicks = chargedAuraIntervalTicks;
            this.hud = hud;
            this.hudIntervalTicks = hudIntervalTicks;
            this.ghostHammers = ghostHammers;
            this.damageNumbers = damageNumbers;
            this.fxDensity = fxDensity;
        }

        static Effects load(FileConfiguration cfg, Logger log) {
            return new Effects(
                    cfg.getBoolean("effects.particles", true),
                    cfg.getBoolean("effects.sounds", true),
                    (int) clamp(log, "effects.trail-particles",
                            cfg.getInt("effects.trail-particles", 3), 0L, 16L),
                    cfg.getBoolean("effects.charged-aura", true),
                    (int) clamp(log, "effects.charged-aura-interval-ticks",
                            cfg.getInt("effects.charged-aura-interval-ticks", 10), 2L, 100L),
                    cfg.getBoolean("effects.hud", true),
                    (int) clamp(log, "effects.hud-interval-ticks",
                            cfg.getInt("effects.hud-interval-ticks", 20), 5L, 200L),
                    cfg.getBoolean("effects.ghost-hammers", true),
                    cfg.getBoolean("effects.damage-numbers", true),
                    clamp(log, "effects.fx-density",
                            cfg.getDouble("effects.fx-density", 1.0D), 0.0D, 3.0D));
        }
    }

    /**
     * Storm Marks: the plugin's own debuff, not a potion effect.
     *
     * <p>A marked target takes {@code damage-per-stack} more damage per stack from every Mjolnir hit,
     * up to {@code max-multiplier}, and a marked death discharges into {@code discharge-radius}. Marks
     * decay on their own after {@code duration-ms} - there is no way to remove one, which is the
     * point: you cannot milk a mark off, you can only outlast it.</p>
     */
    public static final class Marks {
        public final boolean enabled;
        public final int maxStacks;
        public final long durationMs;
        public final double damagePerStack;
        public final double maxMultiplier;
        public final boolean chainPreference;
        public final boolean dischargeEnabled;
        public final double dischargeRadius;
        public final double dischargeDamage;
        public final int dischargeCharge;

        private Marks(boolean enabled, int maxStacks, long durationMs, double damagePerStack,
                      double maxMultiplier, boolean chainPreference, boolean dischargeEnabled,
                      double dischargeRadius, double dischargeDamage, int dischargeCharge) {
            this.enabled = enabled;
            this.maxStacks = maxStacks;
            this.durationMs = durationMs;
            this.damagePerStack = damagePerStack;
            this.maxMultiplier = maxMultiplier;
            this.chainPreference = chainPreference;
            this.dischargeEnabled = dischargeEnabled;
            this.dischargeRadius = dischargeRadius;
            this.dischargeDamage = dischargeDamage;
            this.dischargeCharge = dischargeCharge;
        }

        static Marks load(FileConfiguration cfg, Logger log) {
            double perStack = clamp(log, "storm-marks.damage-per-stack",
                    cfg.getDouble("storm-marks.damage-per-stack", 0.08D), 0.0D, 1.0D);
            return new Marks(
                    cfg.getBoolean("storm-marks.enabled", true),
                    (int) clamp(log, "storm-marks.max-stacks",
                            cfg.getInt("storm-marks.max-stacks", 3), 1L, 10L),
                    clamp(log, "storm-marks.duration-ms",
                            cfg.getLong("storm-marks.duration-ms", 6_000L), 500L, 60_000L),
                    perStack,
                    clamp(log, "storm-marks.max-multiplier",
                            cfg.getDouble("storm-marks.max-multiplier", 1.35D), 1.0D, 3.0D),
                    cfg.getBoolean("storm-marks.chain-preference", true),
                    cfg.getBoolean("storm-marks.discharge-enabled", true),
                    clamp(log, "storm-marks.discharge-radius",
                            cfg.getDouble("storm-marks.discharge-radius", 4.0D), 1.0D, 12.0D),
                    clamp(log, "storm-marks.discharge-damage",
                            cfg.getDouble("storm-marks.discharge-damage", 3.0D), 0.0D, 20.0D),
                    (int) clamp(log, "storm-marks.discharge-charge",
                            cfg.getInt("storm-marks.discharge-charge", 1), 0L, 3L));
        }
    }

    /**
     * The bounty board. Every value is a balance knob and every one of them is enforced in
     * {@code BountyService}, not just read: min/max clamp what a player may offer, the cooldown and
     * the per-placer cap stop one player carpeting the board, and the expiry turns unclaimed
     * contracts into a levels sink instead of a permanent price on somebody's head.
     */
    public static final class Bounties {
        public final boolean enabled;
        public final int minLevels;
        public final int maxLevels;
        public final long expirySeconds;
        public final boolean refundOnExpiry;
        public final long cooldownMs;
        public final int maxActivePerPlacer;
        public final boolean broadcast;
        public final boolean allowInDisabledWorlds;

        private Bounties(boolean enabled, int minLevels, int maxLevels, long expirySeconds,
                         boolean refundOnExpiry, long cooldownMs, int maxActivePerPlacer,
                         boolean broadcast, boolean allowInDisabledWorlds) {
            this.enabled = enabled;
            this.minLevels = minLevels;
            this.maxLevels = maxLevels;
            this.expirySeconds = expirySeconds;
            this.refundOnExpiry = refundOnExpiry;
            this.cooldownMs = cooldownMs;
            this.maxActivePerPlacer = maxActivePerPlacer;
            this.broadcast = broadcast;
            this.allowInDisabledWorlds = allowInDisabledWorlds;
        }

        static Bounties load(FileConfiguration cfg, Logger log) {
            int min = (int) clamp(log, "bounties.min-levels", cfg.getInt("bounties.min-levels", 5), 1L, 100L);
            long max = clamp(log, "bounties.max-levels", cfg.getInt("bounties.max-levels", 30), min, 100L);
            return new Bounties(
                    cfg.getBoolean("bounties.enabled", true),
                    min,
                    (int) max,
                    clamp(log, "bounties.expiry-seconds",
                            cfg.getLong("bounties.expiry-seconds", 604_800L), 0L, 31_536_000L),
                    cfg.getBoolean("bounties.refund-on-expiry", false),
                    clamp(log, "bounties.cooldown-seconds",
                            cfg.getLong("bounties.cooldown-seconds", 30L), 0L, 86_400L) * 1000L,
                    (int) clamp(log, "bounties.max-active-per-placer",
                            cfg.getInt("bounties.max-active-per-placer", 3), 1L, 64L),
                    cfg.getBoolean("bounties.broadcast", true),
                    cfg.getBoolean("bounties.allow-in-disabled-worlds", false));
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
        public final boolean useSwapKey;
        public final boolean useDropKey;
        public final Skyward skyward;
        public final Dash dash;
        public final Ward ward;
        public final Chain chain;
        public final Slam slam;
        public final Leap leap;
        public final Dive dive;
        public final Summon summon;
        public final Ragnarok ragnarok;
        public final Meteor meteor;
        public final Avatar avatar;
        public final boolean wheelEnabled;

        private Mjolnir(boolean enabled, String model, String name, List<String> lore, double damageBonus,
                        Stormcharge stormcharge, ThrowSettings throwSettings, Stormcall stormcall,
                        boolean useSwapKey, boolean useDropKey, Skyward skyward, Dash dash, Ward ward,
                        Chain chain, Slam slam, Leap leap, Dive dive,
                        Summon summon, Ragnarok ragnarok, Meteor meteor, Avatar avatar,
                        boolean wheelEnabled) {
            this.enabled = enabled;
            this.model = model;
            this.name = name;
            this.lore = lore;
            this.damageBonus = damageBonus;
            this.stormcharge = stormcharge;
            this.throwSettings = throwSettings;
            this.stormcall = stormcall;
            this.useSwapKey = useSwapKey;
            this.useDropKey = useDropKey;
            this.skyward = skyward;
            this.dash = dash;
            this.ward = ward;
            this.chain = chain;
            this.slam = slam;
            this.leap = leap;
            this.dive = dive;
            this.summon = summon;
            this.ragnarok = ragnarok;
            this.meteor = meteor;
            this.avatar = avatar;
            this.wheelEnabled = wheelEnabled;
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
                    charge, throwSettings, stormcall,
                    cfg.getBoolean(base + "controls.use-swap-key", true),
                    cfg.getBoolean(base + "controls.use-drop-key", true),
                    Skyward.load(cfg, log, base),
                    Dash.load(cfg, log, base),
                    Ward.load(cfg, log, base),
                    Chain.load(cfg, log, base),
                    Slam.load(cfg, log, base),
                    Leap.load(cfg, log, base),
                    Dive.load(cfg, log, base),
                    Summon.load(cfg, log, base),
                    Ragnarok.load(cfg, log, base),
                    Meteor.load(cfg, log, base),
                    Avatar.load(cfg, log, base),
                    cfg.getBoolean(base + "wheel-enabled", true));
        }
    }

    /** Summon: call Mjolnir back into your hand (F when the hammer is not in hand). */
    public static final class Summon {
        public final boolean enabled;
        public final long cooldownMs;
        public final double range;

        private Summon(boolean enabled, long cooldownMs, double range) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.range = range;
        }

        static Summon load(FileConfiguration cfg, Logger log, String base) {
            return new Summon(
                    cfg.getBoolean(base + "summon.enabled", true),
                    clamp(log, base + "summon.cooldown-ms",
                            cfg.getLong(base + "summon.cooldown-ms", 10_000L), 500L, 600_000L),
                    clamp(log, base + "summon.range",
                            cfg.getDouble(base + "summon.range", 24.0D), 2.0D, 64.0D));
        }
    }

    /** Ragnarok: the sky opens. Sprint + F. */
    public static final class Ragnarok {
        public final boolean enabled;
        public final long cooldownMs;
        public final long durationMs;
        public final double radius;
        public final double damage;
        public final int strikesPerSecond;
        public final int orbs;

        private Ragnarok(boolean enabled, long cooldownMs, long durationMs, double radius,
                         double damage, int strikesPerSecond, int orbs) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.durationMs = durationMs;
            this.radius = radius;
            this.damage = damage;
            this.strikesPerSecond = strikesPerSecond;
            this.orbs = orbs;
        }

        static Ragnarok load(FileConfiguration cfg, Logger log, String base) {
            return new Ragnarok(
                    cfg.getBoolean(base + "ragnarok.enabled", true),
                    clamp(log, base + "ragnarok.cooldown-ms",
                            cfg.getLong(base + "ragnarok.cooldown-ms", 90_000L), 1_000L, 3_600_000L),
                    clamp(log, base + "ragnarok.duration-ms",
                            cfg.getLong(base + "ragnarok.duration-ms", 12_000L), 2_000L, 60_000L),
                    clamp(log, base + "ragnarok.radius",
                            cfg.getDouble(base + "ragnarok.radius", 18.0D), 3.0D, 48.0D),
                    clamp(log, base + "ragnarok.damage",
                            cfg.getDouble(base + "ragnarok.damage", 7.0D), 0.0D, 60.0D),
                    (int) clamp(log, base + "ragnarok.strikes-per-second",
                            cfg.getInt(base + "ragnarok.strikes-per-second", 2), 1, 10),
                    (int) clamp(log, base + "ragnarok.orbs",
                            cfg.getInt(base + "ragnarok.orbs", 6), 0, 12));
        }
    }

    /** Meteor: Mjolnir falls out of the sky. Sprint + Q. */
    public static final class Meteor {
        public final boolean enabled;
        public final long cooldownMs;
        public final double range;
        public final double height;
        public final double radius;
        public final double damage;
        public final int fallTicks;

        private Meteor(boolean enabled, long cooldownMs, double range, double height,
                       double radius, double damage, int fallTicks) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.range = range;
            this.height = height;
            this.radius = radius;
            this.damage = damage;
            this.fallTicks = fallTicks;
        }

        static Meteor load(FileConfiguration cfg, Logger log, String base) {
            return new Meteor(
                    cfg.getBoolean(base + "meteor.enabled", true),
                    clamp(log, base + "meteor.cooldown-ms",
                            cfg.getLong(base + "meteor.cooldown-ms", 30_000L), 1_000L, 1_800_000L),
                    clamp(log, base + "meteor.range",
                            cfg.getDouble(base + "meteor.range", 30.0D), 4.0D, 80.0D),
                    clamp(log, base + "meteor.height",
                            cfg.getDouble(base + "meteor.height", 40.0D), 8.0D, 96.0D),
                    clamp(log, base + "meteor.radius",
                            cfg.getDouble(base + "meteor.radius", 6.0D), 1.0D, 16.0D),
                    clamp(log, base + "meteor.damage",
                            cfg.getDouble(base + "meteor.damage", 14.0D), 0.0D, 80.0D),
                    (int) clamp(log, base + "meteor.fall-ticks",
                            cfg.getInt(base + "meteor.fall-ticks", 26), 6, 100));
        }
    }

    /** Avatar: wings, flight and a damage aura. Sneak + Sprint + F. */
    public static final class Avatar {
        public final boolean enabled;
        public final long cooldownMs;
        public final long durationMs;
        public final double auraRadius;
        public final double auraDamage;

        private Avatar(boolean enabled, long cooldownMs, long durationMs, double auraRadius,
                       double auraDamage) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.durationMs = durationMs;
            this.auraRadius = auraRadius;
            this.auraDamage = auraDamage;
        }

        static Avatar load(FileConfiguration cfg, Logger log, String base) {
            return new Avatar(
                    cfg.getBoolean(base + "avatar.enabled", true),
                    clamp(log, base + "avatar.cooldown-ms",
                            cfg.getLong(base + "avatar.cooldown-ms", 120_000L), 1_000L, 3_600_000L),
                    clamp(log, base + "avatar.duration-ms",
                            cfg.getLong(base + "avatar.duration-ms", 20_000L), 2_000L, 120_000L),
                    clamp(log, base + "avatar.aura-radius",
                            cfg.getDouble(base + "avatar.aura-radius", 5.0D), 1.0D, 16.0D),
                    clamp(log, base + "avatar.aura-damage",
                            cfg.getDouble(base + "avatar.aura-damage", 2.0D), 0.0D, 40.0D));
        }
    }

    /** Temp flight: F. */
    public static final class Skyward {
        public final boolean enabled;
        public final long cooldownMs;
        public final long durationMs;

        private Skyward(boolean enabled, long cooldownMs, long durationMs) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.durationMs = durationMs;
        }

        static Skyward load(FileConfiguration cfg, Logger log, String base) {
            return new Skyward(
                    cfg.getBoolean(base + "skyward.enabled", true),
                    clamp(log, base + "skyward.cooldown-ms",
                            cfg.getLong(base + "skyward.cooldown-ms", 45_000L), 1_000L, 3_600_000L),
                    clamp(log, base + "skyward.duration-ms",
                            cfg.getLong(base + "skyward.duration-ms", 6_000L), 500L, 60_000L));
        }
    }

    /** Forward blink: sneak + F. */
    public static final class Dash {
        public final boolean enabled;
        public final long cooldownMs;
        public final double speed;
        public final long invulnerableMs;

        private Dash(boolean enabled, long cooldownMs, double speed, long invulnerableMs) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.speed = speed;
            this.invulnerableMs = invulnerableMs;
        }

        static Dash load(FileConfiguration cfg, Logger log, String base) {
            return new Dash(
                    cfg.getBoolean(base + "dash.enabled", true),
                    clamp(log, base + "dash.cooldown-ms",
                            cfg.getLong(base + "dash.cooldown-ms", 8_000L), 500L, 3_600_000L),
                    clamp(log, base + "dash.speed",
                            cfg.getDouble(base + "dash.speed", 1.6D), 0.2D, 4.0D),
                    clamp(log, base + "dash.invulnerable-ms",
                            cfg.getLong(base + "dash.invulnerable-ms", 400L), 0L, 5_000L));
        }
    }

    /** Damage reduction window: Q. */
    public static final class Ward {
        public final boolean enabled;
        public final long cooldownMs;
        public final long durationMs;
        public final double damageMultiplier;

        private Ward(boolean enabled, long cooldownMs, long durationMs, double damageMultiplier) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.durationMs = durationMs;
            this.damageMultiplier = damageMultiplier;
        }

        static Ward load(FileConfiguration cfg, Logger log, String base) {
            return new Ward(
                    cfg.getBoolean(base + "ward.enabled", true),
                    clamp(log, base + "ward.cooldown-ms",
                            cfg.getLong(base + "ward.cooldown-ms", 25_000L), 500L, 3_600_000L),
                    clamp(log, base + "ward.duration-ms",
                            cfg.getLong(base + "ward.duration-ms", 5_000L), 200L, 120_000L),
                    clamp(log, base + "ward.damage-multiplier",
                            cfg.getDouble(base + "ward.damage-multiplier", 0.35D), 0.0D, 1.0D));
        }
    }

    /** Chained lightning: sneak + Q. */
    public static final class Chain {
        public final boolean enabled;
        public final long cooldownMs;
        public final double radius;
        public final int maxTargets;
        public final double damage;
        public final double falloff;

        private Chain(boolean enabled, long cooldownMs, double radius, int maxTargets,
                      double damage, double falloff) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.radius = radius;
            this.maxTargets = maxTargets;
            this.damage = damage;
            this.falloff = falloff;
        }

        static Chain load(FileConfiguration cfg, Logger log, String base) {
            return new Chain(
                    cfg.getBoolean(base + "chain.enabled", true),
                    clamp(log, base + "chain.cooldown-ms",
                            cfg.getLong(base + "chain.cooldown-ms", 12_000L), 500L, 3_600_000L),
                    clamp(log, base + "chain.radius",
                            cfg.getDouble(base + "chain.radius", 8.0D), 2.0D, 24.0D),
                    (int) clamp(log, base + "chain.max-targets",
                            cfg.getInt(base + "chain.max-targets", 3), 1L, 10L),
                    clamp(log, base + "chain.damage",
                            cfg.getDouble(base + "chain.damage", 4.0D), 0.0D, 30.0D),
                    clamp(log, base + "chain.falloff",
                            cfg.getDouble(base + "chain.falloff", 0.6D), 0.1D, 1.0D));
        }
    }

    /** Shockwave on a sneak-attack: sneak + left-click. */
    public static final class Slam {
        public final boolean enabled;
        public final long cooldownMs;
        public final double radius;
        public final double damage;
        public final double knockback;

        private Slam(boolean enabled, long cooldownMs, double radius, double damage, double knockback) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.radius = radius;
            this.damage = damage;
            this.knockback = knockback;
        }

        static Slam load(FileConfiguration cfg, Logger log, String base) {
            return new Slam(
                    cfg.getBoolean(base + "slam.enabled", true),
                    clamp(log, base + "slam.cooldown-ms",
                            cfg.getLong(base + "slam.cooldown-ms", 9_000L), 500L, 3_600_000L),
                    clamp(log, base + "slam.radius",
                            cfg.getDouble(base + "slam.radius", 4.0D), 1.0D, 12.0D),
                    clamp(log, base + "slam.damage",
                            cfg.getDouble(base + "slam.damage", 5.0D), 0.0D, 30.0D),
                    clamp(log, base + "slam.knockback",
                            cfg.getDouble(base + "slam.knockback", 0.8D), 0.0D, 4.0D));
        }
    }

    /** Long jump: sprint + right-click. */
    public static final class Leap {
        public final boolean enabled;
        public final long cooldownMs;
        public final double forward;
        public final double upward;
        public final long noFallMs;

        private Leap(boolean enabled, long cooldownMs, double forward, double upward, long noFallMs) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.forward = forward;
            this.upward = upward;
            this.noFallMs = noFallMs;
        }

        static Leap load(FileConfiguration cfg, Logger log, String base) {
            return new Leap(
                    cfg.getBoolean(base + "leap.enabled", true),
                    clamp(log, base + "leap.cooldown-ms",
                            cfg.getLong(base + "leap.cooldown-ms", 7_000L), 500L, 3_600_000L),
                    clamp(log, base + "leap.forward",
                            cfg.getDouble(base + "leap.forward", 1.2D), 0.1D, 4.0D),
                    clamp(log, base + "leap.upward",
                            cfg.getDouble(base + "leap.upward", 1.0D), 0.1D, 3.0D),
                    clamp(log, base + "leap.no-fall-ms",
                            cfg.getLong(base + "leap.no-fall-ms", 4_000L), 0L, 30_000L));
        }
    }

    /** Meteor fall: sneak in mid-air. */
    public static final class Dive {
        public final boolean enabled;
        public final long cooldownMs;
        public final double speed;
        public final double radius;
        public final double damage;
        public final double knockback;

        private Dive(boolean enabled, long cooldownMs, double speed, double radius,
                     double damage, double knockback) {
            this.enabled = enabled;
            this.cooldownMs = cooldownMs;
            this.speed = speed;
            this.radius = radius;
            this.damage = damage;
            this.knockback = knockback;
        }

        static Dive load(FileConfiguration cfg, Logger log, String base) {
            return new Dive(
                    cfg.getBoolean(base + "dive.enabled", true),
                    clamp(log, base + "dive.cooldown-ms",
                            cfg.getLong(base + "dive.cooldown-ms", 10_000L), 500L, 3_600_000L),
                    clamp(log, base + "dive.speed",
                            cfg.getDouble(base + "dive.speed", 1.4D), 0.2D, 4.0D),
                    clamp(log, base + "dive.radius",
                            cfg.getDouble(base + "dive.radius", 4.0D), 1.0D, 12.0D),
                    clamp(log, base + "dive.damage",
                            cfg.getDouble(base + "dive.damage", 7.0D), 0.0D, 40.0D),
                    clamp(log, base + "dive.knockback",
                            cfg.getDouble(base + "dive.knockback", 0.9D), 0.0D, 4.0D));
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
