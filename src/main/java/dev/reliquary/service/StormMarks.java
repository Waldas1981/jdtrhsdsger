package dev.reliquary.service;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storm Marks: a debuff the plugin invented, so it is not a potion effect wearing a costume.
 *
 * <p>Nothing in Minecraft can express "this mob is electrically charged, takes extra damage from one
 * specific hammer, and detonates into an arc when it dies", so the state lives here instead of in a
 * {@code PotionEffect}. That matters on a survival server for three reasons:</p>
 *
 * <ul>
 *   <li>Potion effects are visible in the inventory, damageable by milk, and copied by /effect - a
 *       mark that is none of those things cannot be spoofed or washed off by accident.</li>
 *   <li>The bonus is applied by <em>this</em> plugin in its own damage path, so it stacks with vanilla
 *       strength/weakness instead of replacing them.</li>
 *   <li>It can be read for anything else in the plugin - Chain Lightning prefers marked targets, and
 *       a marked death discharges into an arc. One state, several behaviours.</li>
 * </ul>
 *
 * <p>Marks are volatile by design: they live in memory for a few seconds, are lazily pruned on the
 * first read after expiry, and never touch the world save. A restart losing a mark costs nothing.</p>
 */
public final class StormMarks {

    /** Immutable snapshot of one mark. Replaced (never mutated) so reads cannot see a half-state. */
    public record Mark(UUID source, int stacks, long expiresAt) {

        public boolean isExpired(long now) {
            return now >= expiresAt;
        }
    }

    private record Entry(LivingEntity target, UUID source, int stacks, long expiresAt) {

        Mark mark() {
            return new Mark(source, stacks, expiresAt);
        }
    }

    private final ReliquaryPlugin plugin;
    private final Map<UUID, Entry> marks = new ConcurrentHashMap<>();

    public StormMarks(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    private ReliquaryConfig.Marks cfg() {
        return plugin.config().marks;
    }

    // ------------------------------------------------------------------ writes

    /**
     * Adds a stack (up to the configured cap) and refreshes the duration.
     *
     * @return the stack count after the hit, or {@code 0} when marks are disabled
     */
    public int apply(LivingEntity target, UUID source) {
        ReliquaryConfig.Marks cfg = cfg();
        if (!cfg.enabled || target == null || !target.isValid()) {
            return 0;
        }
        long now = System.currentTimeMillis();
        Entry existing = marks.get(target.getUniqueId());
        int stacks = 1;
        if (existing != null && !existing.mark().isExpired(now)) {
            stacks = Math.min(cfg.maxStacks, existing.stacks() + 1);
        }
        marks.put(target.getUniqueId(), new Entry(target, source, stacks, now + cfg.durationMs));
        return stacks;
    }

    /** Removes a mark, returning what was there (used by the death discharge). */
    public Mark remove(LivingEntity target) {
        if (target == null) {
            return null;
        }
        Entry removed = marks.remove(target.getUniqueId());
        if (removed == null) {
            return null;
        }
        return removed.mark().isExpired(System.currentTimeMillis()) ? null : removed.mark();
    }

    /** Drops every mark belonging to a player (quit, world change, death). */
    public void clearFor(UUID playerId) {
        marks.values().removeIf(entry -> entry.source().equals(playerId));
    }

    public void clearAll() {
        marks.clear();
    }

    // ------------------------------------------------------------------ reads

    public int stacks(LivingEntity target) {
        if (target == null) {
            return 0;
        }
        Entry entry = marks.get(target.getUniqueId());
        if (entry == null) {
            return 0;
        }
        if (entry.mark().isExpired(System.currentTimeMillis()) || !entry.target().isValid()) {
            marks.remove(target.getUniqueId());
            return 0;
        }
        return entry.stacks();
    }

    public boolean isMarked(LivingEntity target) {
        return stacks(target) > 0;
    }

    /**
     * Damage multiplier for one hit against a marked target.
     *
     * <p>Capped so a mark is pressure, not a one-shot: at the default 8% per stack and 3 stacks the
     * multiplier is 1.24, which is felt but cannot replace the abilities.</p>
     */
    public double multiplier(LivingEntity target) {
        ReliquaryConfig.Marks cfg = cfg();
        if (!cfg.enabled) {
            return 1.0D;
        }
        int stacks = stacks(target);
        if (stacks <= 0) {
            return 1.0D;
        }
        return Math.min(cfg.maxMultiplier, 1.0D + cfg.damagePerStack * stacks);
    }

    /** Marks that are still live, for rendering and for {@code /reliquary debug}. */
    public List<Map.Entry<LivingEntity, Mark>> active() {
        long now = System.currentTimeMillis();
        List<Map.Entry<LivingEntity, Mark>> live = new ArrayList<>();
        for (Entry entry : marks.values()) {
            if (entry.mark().isExpired(now) || !entry.target().isValid()) {
                marks.remove(entry.target().getUniqueId());
                continue;
            }
            live.add(Map.entry(entry.target(), entry.mark()));
        }
        return live;
    }

    public int count() {
        return active().size();
    }

    /** One line per marked entity, for the debug command. */
    public String describe() {
        List<Map.Entry<LivingEntity, Mark>> live = active();
        if (live.isEmpty()) {
            return "marks: none";
        }
        StringBuilder builder = new StringBuilder("marks: " + live.size());
        for (Map.Entry<LivingEntity, Mark> entry : live) {
            builder.append(" | ").append(entry.getKey().getType())
                    .append(" x").append(entry.getValue().stacks())
                    .append(" (").append(Math.max(0L, entry.getValue().expiresAt()
                            - System.currentTimeMillis())).append("ms)");
        }
        return builder.toString();
    }
}
