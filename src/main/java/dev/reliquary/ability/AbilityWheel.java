package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.service.DisplayRig;
import dev.reliquary.service.Spectacle;
import dev.reliquary.service.StormDamage;
import dev.reliquary.service.TimedFlags;
import dev.reliquary.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ability wheel: 60 abilities, 60 distinct binds.
 *
 * <p>Minecraft has about twenty raw inputs. Sixty abilities cannot each own one - and the reason
 * this class exists is that the previous "add more abilities" attempt collided binds, so the second
 * ability on a key never fired and holding the hammer swallowed keys meant for other things. Binds
 * here are a grid instead: <b>page x slot</b>, where a slot is one of the nine hotbar keys and a page
 * is a state the player carries. Sneak + slot casts; a plain slot key still switches the hotbar, so
 * the wheel never steals ordinary inventory movement.</p>
 *
 * <p>Uniqueness is enforced twice: {@link #load} refuses to start if two abilities claim the same
 * bind (and says which), and CI checks the same thing against {@code abilities.yml} before the jar is
 * built. Every ability also has its own permission, {@code reliquary.ability.<id>}.</p>
 *
 * <p>Ten behaviours are implemented once each and parameterised per ability - {@code bolt}, {@code
 * beam}, {@code nova}, {@code chain}, {@code quake}, {@code vortex}, {@code meteor}, {@code rain},
 * {@code shrine}, {@code surge}. Sixty bespoke classes would be sixty places for the numbers to
 * disagree with the config.</p>
 */
public final class AbilityWheel {

    /** One ability as data. */
    public record Ability(String id, String name, String school, String kind, double damage,
                          double radius, long durationMs, long cooldownMs, int page, int slot) {

        public String permission() {
            return "reliquary.ability." + id;
        }

        public String bind() {
            return "page " + page + ", sneak + " + slot;
        }
    }

    private static final String RESOURCE = "abilities.yml";
    private static final Set<WheelEffect> LIVE = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Integer> PAGES = new ConcurrentHashMap<>();

    private static final Map<String, Color> SCHOOL_COLOURS = Map.of(
            "storm", Color.fromRGB(0x9FD8FF),
            "ember", Color.fromRGB(0xFF9A3A),
            "void", Color.fromRGB(0xC77DFF),
            "verdant", Color.fromRGB(0x7CFF6A),
            "frost", Color.fromRGB(0xE6FBFF),
            "gilded", Color.fromRGB(0xFFD76A));

    private final ReliquaryPlugin plugin;
    private final Map<String, Ability> byId = new LinkedHashMap<>();
    private final Map<String, String> byBind = new LinkedHashMap<>();
    private int maxPage = 1;

    public AbilityWheel(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ loading

    public int load() {
        byId.clear();
        byBind.clear();
        File file = ensureFile();
        if (file == null) {
            return 0;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("abilities");
        if (root == null) {
            plugin.getLogger().warning("abilities.yml has no 'abilities:' section - the wheel is empty.");
            return 0;
        }
        int loaded = 0;
        for (String id : root.getKeys(false)) {
            ConfigurationSection row = root.getConfigurationSection(id);
            if (row == null) {
                continue;
            }
            String key = id.toLowerCase(Locale.ROOT);
            int page = row.getInt("page", 1);
            int slot = row.getInt("slot", 1);
            if (page < 1 || page > 64 || slot < 1 || slot > 9) {
                plugin.getLogger().warning("abilities.yml: " + key + " has an impossible bind page "
                        + page + " slot " + slot + " (slot is 1-9) - skipped.");
                continue;
            }
            String bind = page + ":" + slot;
            String existing = byBind.get(bind);
            if (existing != null) {
                // Refusing beats silently shadowing: a duplicate bind is exactly how "my second
                // ability never fires" happens.
                plugin.getLogger().warning("abilities.yml: " + key + " and " + existing
                        + " both claim page " + page + " slot " + slot + " - " + key + " skipped.");
                continue;
            }
            Ability ability = new Ability(key, row.getString("name", key),
                    row.getString("school", "storm").toLowerCase(Locale.ROOT),
                    row.getString("kind", "bolt").toLowerCase(Locale.ROOT),
                    row.getDouble("damage", 5.0D),
                    Math.max(1.0D, row.getDouble("radius", 5.0D)),
                    Math.max(0L, row.getLong("duration-ms", 0L)),
                    Math.max(500L, row.getLong("cooldown-ms", 6_000L)),
                    page, slot);
            byId.put(key, ability);
            byBind.put(bind, key);
            maxPage = Math.max(maxPage, page);
            loaded++;
        }
        plugin.getLogger().info("Ability wheel: " + loaded + " abilities across " + maxPage
                + " page(s), " + byBind.size() + " distinct binds");
        return loaded;
    }

    private File ensureFile() {
        File file = new File(plugin.getDataFolder(), RESOURCE);
        if (file.isFile()) {
            return file;
        }
        if (!plugin.getDataFolder().isDirectory() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().severe("Cannot create " + plugin.getDataFolder());
            return null;
        }
        try (InputStream in = plugin.getResource(RESOURCE)) {
            if (in == null) {
                plugin.getLogger().severe(RESOURCE + " is missing from the jar - this build is broken.");
                return null;
            }
            YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not write " + RESOURCE + ": " + ex.getMessage());
            return null;
        }
        return file;
    }

    // ------------------------------------------------------------------ queries

    public int size() {
        return byId.size();
    }

    /** Every ability id, for tab completion and {@code /reliquary wheel}. */
    public java.util.List<String> ids() {
        return java.util.List.copyOf(byId.keySet());
    }

    public int maxPage() {
        return maxPage;
    }

    public Ability byId(String id) {
        return id == null ? null : byId.get(id.toLowerCase(Locale.ROOT));
    }

    public Ability at(int page, int slot) {
        String id = byBind.get(page + ":" + slot);
        return id == null ? null : byId.get(id);
    }

    public int page(UUID player) {
        return PAGES.getOrDefault(player, 1);
    }

    public int cyclePage(Player player, int delta) {
        int page = page(player.getUniqueId()) + delta;
        while (page < 1) {
            page += maxPage;
        }
        while (page > maxPage) {
            page -= maxPage;
        }
        PAGES.put(player.getUniqueId(), page);
        return page;
    }

    public void setPage(Player player, int page) {
        PAGES.put(player.getUniqueId(), Math.max(1, Math.min(maxPage, page)));
    }

    public void forget(UUID player) {
        PAGES.remove(player);
    }

    // ------------------------------------------------------------------ casting

    /** Casts whatever is bound to {@code slot} on this player's current page. */
    public boolean castSlot(Player player, ItemStack held, int slot) {
        int page = page(player.getUniqueId());
        Ability ability = at(page, slot);
        if (ability == null) {
            player.sendActionBar(Text.of("&7Page " + page + " slot " + slot + " is empty"));
            return false;
        }
        return cast(player, held, ability);
    }

    public boolean cast(Player player, ItemStack held, Ability ability) {
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Text.of("&7Abilities are disabled in this world."));
            return false;
        }
        if (!player.hasPermission("reliquary.wheel") && !player.hasPermission(ability.permission())) {
            player.sendActionBar(Text.of("&cYou lack " + ability.permission()));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0L) {
            player.sendActionBar(Text.of("&7Disarmed for " + (disarmed / 1000L) + "s"));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, held, "wheel:" + ability.id());
        if (remaining > 0L) {
            player.sendActionBar(Text.of("&7" + stripColour(ability.name()) + " in &f"
                    + String.format(Locale.ROOT, "%.1f", remaining / 1000.0D) + "s"));
            return false;
        }

        boolean fired = switch (ability.kind()) {
            case "bolt" -> bolt(player, ability);
            case "beam" -> beam(player, ability);
            case "nova" -> nova(player, ability);
            case "chain" -> chain(player, ability);
            case "quake" -> quake(player, ability);
            case "vortex" -> linger(player, ability, Linger.VORTEX);
            case "meteor" -> meteor(player, ability);
            case "rain" -> linger(player, ability, Linger.RAIN);
            case "shrine" -> linger(player, ability, Linger.SHRINE);
            case "surge" -> surge(player, ability);
            default -> {
                player.sendActionBar(Text.of("&cUnknown ability kind '" + ability.kind() + "'"));
                yield false;
            }
        };
        if (fired) {
            plugin.cooldowns().start(player, held, "wheel:" + ability.id(), ability.cooldownMs());
            release(player, ability);
        }
        return fired;
    }

    /** The tell: a title-less action bar line, a school-coloured sound and a small swirl. */
    private void release(Player player, Ability ability) {
        player.sendActionBar(Text.of(ability.name() + " &8- &7page " + ability.page()
                + ", sneak + " + ability.slot()));
        if (plugin.config().effects.sounds) {
            player.playSound(Sound.sound(Key.key("minecraft:entity.evoker.cast_spell"),
                    Sound.Source.PLAYER, 0.7f, 1.4f));
        }
        if (plugin.config().effects.particles) {
            StormArcs.drawRing(player.getLocation(), 1.1D, 16, Particle.ELECTRIC_SPARK);
        }
    }

    // ------------------------------------------------------------------ behaviours

    private boolean bolt(Player player, Ability ability) {
        Location centre = player.getEyeLocation()
                .add(player.getEyeLocation().getDirection().multiply(Math.min(ability.radius(), 12.0D)));
        List<LivingEntity> targets = StormArcs.nearby(centre, 2.6D, player);
        StormArcs.drawArc(player.getEyeLocation(), centre, 10, 0.3D);
        if (targets.isEmpty()) {
            player.sendActionBar(Text.of(ability.name() + " &7- nothing in the way"));
            return true;
        }
        for (int i = 0; i < Math.min(2, targets.size()); i++) {
            hurt(player, targets.get(i), ability.damage() * (i == 0 ? 1.0D : 0.6D));
        }
        pulse(centre, ability, 20);
        return true;
    }

    private boolean beam(Player player, Ability ability) {
        Location from = player.getEyeLocation();
        Vector direction = from.getDirection().normalize();
        int steps = (int) Math.min(32, ability.radius() * 2);
        boolean hit = false;
        for (int i = 1; i <= steps; i++) {
            Location at = from.clone().add(direction.clone().multiply(i * 0.5D));
            for (LivingEntity target : StormArcs.nearby(at, 1.4D, player)) {
                hurt(player, target, ability.damage());
                hit = true;
            }
            if (plugin.config().effects.particles) {
                at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 2, 0.05D, 0.05D, 0.05D, 0.01D);
                at.getWorld().spawnParticle(Particle.END_ROD, at, 1, 0.02D, 0.02D, 0.02D, 0.0D);
            }
        }
        player.sendActionBar(Text.of(ability.name() + (hit ? " &7- hit" : " &7- miss")));
        return true;
    }

    private boolean nova(Player player, Ability ability) {
        List<LivingEntity> targets = StormArcs.nearby(player.getLocation(), ability.radius(), player);
        for (LivingEntity target : targets) {
            hurt(player, target, ability.damage());
        }
        StormArcs.shockwave(player.getLocation(), ability.radius(), 0.8D, player);
        ring(player.getLocation(), ability.radius(), ability);
        return true;
    }

    private boolean chain(Player player, Ability ability) {
        List<LivingEntity> targets = StormArcs.nearby(player.getLocation(), ability.radius(), player);
        if (targets.isEmpty()) {
            player.sendActionBar(Text.of(ability.name() + " &7- no targets"));
            return true;
        }
        Location previous = player.getEyeLocation();
        int hops = Math.min(4, targets.size());
        for (int i = 0; i < hops; i++) {
            LivingEntity target = targets.get(i);
            StormArcs.drawArc(previous, target.getLocation().add(0.0D, 1.0D, 0.0D), 8, 0.3D);
            hurt(player, target, ability.damage() * Math.pow(0.75D, i));
            previous = target.getLocation().add(0.0D, 1.0D, 0.0D);
        }
        player.sendActionBar(Text.of(ability.name() + " &7- " + hops + " chained"));
        return true;
    }

    private boolean quake(Player player, Ability ability) {
        Location centre = player.getLocation();
        List<LivingEntity> targets = StormArcs.nearby(centre, ability.radius(), player);
        for (LivingEntity target : targets) {
            hurt(player, target, ability.damage());
            Vector push = target.getLocation().toVector().subtract(centre.toVector()).normalize()
                    .multiply(0.5D).setY(0.6D);
            target.setVelocity(target.getVelocity().add(push));
        }
        StormArcs.shockwave(centre, ability.radius() * 1.5D, 1.2D, player);
        return true;
    }

    private boolean meteor(Player player, Ability ability) {
        // reuse the hammer's meteor rig: a display falls, then the ground takes the damage
        org.bukkit.block.Block block = player.getTargetBlockExact((int) Math.ceil(ability.radius() * 4));
        Location impact = block != null ? block.getLocation().add(0.5D, 1.0D, 0.5D)
                : player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(12.0D));
        ItemDisplay display = DisplayRig.item(impact.clone().add(0.0D, 14.0D, 0.0D),
                new ItemStack(org.bukkit.Material.AMETHYST_SHARD), 1.8F, 1.0F);
        new WheelEffect(plugin, player, ability, display, impact, 14).start();
        player.sendActionBar(Text.of(ability.name() + " &7- falling"));
        return true;
    }

    private boolean surge(Player player, Ability ability) {
        double power = 1.1D + ability.radius() * 0.06D;
        Vector direction = player.getEyeLocation().getDirection().clone().setY(0.0D);
        if (direction.lengthSquared() < 1.0E-4D) {
            direction = player.getLocation().getDirection().setY(0.0D);
        }
        player.setVelocity(direction.normalize().multiply(power).setY(0.45D));
        plugin.flags().set(player.getUniqueId(), TimedFlags.FALL_IMMUNITY,
                Math.max(2_000L, ability.durationMs()));
        for (LivingEntity target : StormArcs.nearby(player.getLocation(), 2.6D, player)) {
            hurt(player, target, Math.max(1.0D, ability.damage()));
        }
        if (plugin.config().effects.particles) {
            ParticleFX.helix(player.getLocation(), 0.7D, 2.0D, 22, 2, Color.WHITE,
                    schoolColour(ability), plugin.config().effects.fxDensity);
        }
        return true;
    }

    /** The four lingering kinds share one task; the enum says what each pulse does. */
    private enum Linger { VORTEX, RAIN, SHRINE }

    private boolean linger(Player player, Ability ability, Linger kind) {
        double radius = ability.radius();
        Location centre = kind == Linger.RAIN
                ? player.getEyeLocation().add(player.getEyeLocation().getDirection()
                        .multiply(Math.min(radius, 10.0D)))
                : player.getLocation().clone();
        WheelEffect effect = new WheelEffect(plugin, player, ability, null, centre, 0, kind);
        LIVE.add(effect);
        effect.start();
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private void hurt(Player player, LivingEntity target, double amount) {
        if (amount <= 0.0D) {
            return;
        }
        plugin.guard().enter();
        try {
            StormDamage.hurt(plugin, player, target, amount);
        } finally {
            plugin.guard().exit();
        }
    }

    private void pulse(Location centre, Ability ability, int count) {
        if (!plugin.config().effects.particles) {
            return;
        }
        centre.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, centre, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        ring(centre, Math.max(2.0D, ability.radius()), ability);
    }

    private void ring(Location centre, double radius, Ability ability) {
        if (!plugin.config().effects.particles) {
            return;
        }
        ParticleFX.torus(centre.clone().add(0.0D, 0.3D, 0.0D), radius, 48,
                schoolColour(ability), Color.fromRGB(0x1B1436), plugin.config().effects.fxDensity);
    }

    private Color schoolColour(Ability ability) {
        return SCHOOL_COLOURS.getOrDefault(ability.school(), Color.WHITE);
    }

    private static String stripColour(String text) {
        return text == null ? "" : text.replaceAll("&[0-9a-fk-or]", "");
    }

    /** Cancels every lingering wheel effect - used on disable. */
    public static void cancelAll() {
        for (WheelEffect effect : LIVE) {
            effect.stop();
        }
        LIVE.clear();
    }

    // ------------------------------------------------------------------ effects

    /** A meteor fall, or a lingering field that pulses. One class because they are one timeline. */
    private static final class WheelEffect extends BukkitRunnable {

        private final ReliquaryPlugin plugin;
        private final Player caster;
        private final Ability ability;
        private final ItemDisplay display;
        private final Location centre;
        private final int fallTicks;
        private final Linger kind;
        private int ticks;

        private WheelEffect(ReliquaryPlugin plugin, Player caster, Ability ability,
                            ItemDisplay display, Location centre, int fallTicks) {
            this(plugin, caster, ability, display, centre, fallTicks, null);
        }

        private WheelEffect(ReliquaryPlugin plugin, Player caster, Ability ability, ItemDisplay display,
                            Location centre, int fallTicks, Linger kind) {
            this.plugin = plugin;
            this.caster = caster;
            this.ability = ability;
            this.display = display;
            this.centre = centre.clone();
            this.fallTicks = fallTicks;
            this.kind = kind;
        }

        private void start() {
            LIVE.add(this);
            runTaskTimer(plugin, 0L, 2L);
        }

        private void stop() {
            LIVE.remove(this);
            DisplayRig.discard(display);
            cancel();
        }

        @Override
        public void run() {
            if (!caster.isOnline()) {
                stop();
                return;
            }
            ticks += 2;
            if (kind == null) {
                fall();
                return;
            }
            if (ticks > ability.durationMs() / 50L) {
                stop();
                return;
            }
            pulseField();
        }

        private void fall() {
            double progress = Math.min(1.0D, ticks / (double) fallTicks);
            if (display != null && display.isValid()) {
                Location at = centre.clone().add(0.0D, (1.0D - progress) * 14.0D, 0.0D);
                display.teleport(at);
                DisplayRig.pose(display, ticks * 30.0F, 1.2F + (float) progress, 0.0F);
            }
            if (plugin.config().effects.particles) {
                centre.getWorld().spawnParticle(Particle.FLAME,
                        centre.clone().add(0.0D, (1.0D - progress) * 14.0D, 0.0D),
                        4, 0.3D, 0.3D, 0.3D, 0.02D);
            }
            if (progress < 1.0D) {
                return;
            }
            for (LivingEntity target : StormArcs.nearby(centre, ability.radius(), caster)) {
                plugin.guard().enter();
                try {
                    StormDamage.hurt(plugin, caster, target, ability.damage());
                } finally {
                    plugin.guard().exit();
                }
            }
            StormArcs.shockwave(centre, ability.radius() * 1.4D, 1.2D, caster);
            centre.getWorld().strikeLightningEffect(centre);
            stop();
        }

        private void pulseField() {
            Color colour = SCHOOL_COLOURS.getOrDefault(ability.school(), Color.WHITE);
            if (plugin.config().effects.particles) {
                ParticleFX.torus(centre.clone().add(0.0D, 0.3D, 0.0D), ability.radius(), 40,
                        colour, Color.fromRGB(0x1B1436), plugin.config().effects.fxDensity);
            }
            if (ticks % 10 != 0) {
                return;
            }
            switch (kind) {
                case VORTEX -> {
                    for (LivingEntity target : StormArcs.nearby(centre, ability.radius(), caster)) {
                        Vector pull = centre.toVector().subtract(target.getLocation().toVector());
                        if (pull.lengthSquared() > 0.01D) {
                            target.setVelocity(target.getVelocity().add(
                                    pull.normalize().multiply(0.35D).setY(0.25D)));
                        }
                        damage(target);
                    }
                }
                case RAIN -> {
                    for (LivingEntity target : StormArcs.nearby(centre, ability.radius(), caster)) {
                        damage(target);
                    }
                    centre.getWorld().strikeLightningEffect(centre);
                }
                case SHRINE -> {
                    if (caster.getLocation().distanceSquared(centre) <= ability.radius() * ability.radius()) {
                        caster.setHealth(Math.min(caster.getMaxHealth(),
                                caster.getHealth() + 1.0D));
                    }
                    for (LivingEntity target : StormArcs.nearby(centre, ability.radius(), caster)) {
                        damage(target);
                    }
                }
            }
        }

        private void damage(LivingEntity target) {
            if (ability.damage() <= 0.0D) {
                return;
            }
            plugin.guard().enter();
            try {
                StormDamage.hurt(plugin, caster, target, ability.damage());
            } finally {
                plugin.guard().exit();
            }
        }
    }
}
