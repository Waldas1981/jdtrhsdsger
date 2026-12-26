package dev.reliquary.bounty;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The bounty board: who has a price on their head, who paid it, and the payout when they die.
 *
 * <p>Everything here is paid for. Placing a bounty <em>removes</em> experience levels from the
 * player who places it and the payout is exactly those levels - the plugin never creates currency,
 * so bounties cannot be farmed by two alts passing levels back and forth (they can only be drained
 * by the expiry, or by a third player collecting). That is the whole reason a bounty system is safe
 * on a survival server and an economy plugin is not needed.</p>
 *
 * <p>State is persisted to {@code plugins/Reliquary/bounties.yml} immediately on every change, so a
 * crash or a {@code /stop} cannot lose a contract somebody paid for. The file is small (one entry per
 * open bounty) so the write is synchronous on purpose: an async save would need a snapshot and a
 * lock to be correct, and would save microseconds.</p>
 */
public final class BountyService {

    /** Outcome of {@link #place}, so the command can explain a refusal precisely. */
    public enum PlaceResult {
        OK, DISABLED, SELF, UNKNOWN_TARGET, EXEMPT, WRONG_WORLD, TOO_POOR, TOO_MANY, TOO_SOON
    }

    /** Detail of a payout, so the listener can announce it without re-reading the board. */
    public record Payout(int levels, int contracts, List<Bounty> settled) {

        public boolean isEmpty() {
            return contracts == 0;
        }
    }

    private final ReliquaryPlugin plugin;
    private final Map<UUID, Bounty> open = new LinkedHashMap<>();
    private final Map<UUID, Long> lastPlaced = new LinkedHashMap<>();

    public BountyService(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    private ReliquaryConfig.Bounties cfg() {
        return plugin.config().bounties;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "bounties.yml");
    }

    // ------------------------------------------------------------------ queries

    /** Every open bounty, newest first. */
    public List<Bounty> open() {
        long now = System.currentTimeMillis();
        List<Bounty> list = new ArrayList<>();
        for (Bounty bounty : open.values()) {
            if (!bounty.isExpired(now)) {
                list.add(bounty);
            }
        }
        list.sort(Comparator.comparingLong(Bounty::createdAt).reversed());
        return list;
    }

    /** Open bounties on one player, largest reward first. */
    public List<Bounty> forTarget(UUID target) {
        List<Bounty> list = new ArrayList<>();
        for (Bounty bounty : open()) {
            if (bounty.targets(target)) {
                list.add(bounty);
            }
        }
        list.sort(Comparator.comparingInt(Bounty::rewardLevels).reversed());
        return list;
    }

    /** Total levels waiting on a player's head. */
    public int totalFor(UUID target) {
        int total = 0;
        for (Bounty bounty : forTarget(target)) {
            total += bounty.rewardLevels();
        }
        return total;
    }

    /** Target uuid -> total reward, biggest first. The shape {@code /bounty list} renders. */
    public Map<UUID, Integer> leaderboard() {
        Map<UUID, Integer> totals = new LinkedHashMap<>();
        for (Bounty bounty : open()) {
            totals.merge(bounty.target(), bounty.rewardLevels(), Integer::sum);
        }
        List<Map.Entry<UUID, Integer>> entries = new ArrayList<>(totals.entrySet());
        entries.sort(Map.Entry.<UUID, Integer>comparingByValue().reversed());
        Map<UUID, Integer> sorted = new LinkedHashMap<>();
        for (Map.Entry<UUID, Integer> entry : entries) {
            sorted.put(entry.getKey(), entry.getValue());
        }
        return sorted;
    }

    public String nameOf(UUID target) {
        for (Bounty bounty : open.values()) {
            if (bounty.targets(target)) {
                return bounty.targetName();
            }
        }
        return target.toString();
    }

    public int openCountByPlacer(UUID placer) {
        int count = 0;
        for (Bounty bounty : open()) {
            if (bounty.placer().equals(placer)) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ mutations

    /**
     * Places a contract, taking the reward out of the placer's levels.
     *
     * <p>Every refusal is a named result rather than a silent no-op, because "nothing happened" is
     * the worst possible answer to a command a player just paid attention to.</p>
     */
    public PlaceResult place(Player placer, UUID targetId, String targetName, int levels) {
        ReliquaryConfig.Bounties cfg = cfg();
        if (!cfg.enabled) {
            return PlaceResult.DISABLED;
        }
        if (placer.getUniqueId().equals(targetId)) {
            return PlaceResult.SELF;
        }
        if (!cfg.allowInDisabledWorlds && !plugin.canUseAbilities(placer)) {
            return PlaceResult.WRONG_WORLD;
        }
        Player online = Bukkit.getPlayer(targetId);
        if (online != null && online.hasPermission("reliquary.bounty.exempt")) {
            return PlaceResult.EXEMPT;
        }
        if (levels < cfg.minLevels || levels > cfg.maxLevels) {
            return PlaceResult.TOO_MANY; // out of range, the command words the message
        }
        if (placer.getLevel() < levels) {
            return PlaceResult.TOO_POOR;
        }
        if (openCountByPlacer(placer.getUniqueId()) >= cfg.maxActivePerPlacer) {
            return PlaceResult.TOO_MANY;
        }
        long now = System.currentTimeMillis();
        Long last = lastPlaced.get(placer.getUniqueId());
        if (last != null && cfg.cooldownMs > 0L && now - last < cfg.cooldownMs) {
            return PlaceResult.TOO_SOON;
        }

        placer.giveExpLevels(-levels);
        long expiresAt = cfg.expirySeconds <= 0L ? 0L : now + cfg.expirySeconds * 1000L;
        Bounty bounty = new Bounty(UUID.randomUUID(), targetId, targetName, placer.getUniqueId(),
                placer.getName(), levels, now, expiresAt);
        open.put(bounty.id(), bounty);
        lastPlaced.put(placer.getUniqueId(), now);
        save();
        return PlaceResult.OK;
    }

    /**
     * Settles every contract on a dead player.
     *
     * <p>Called from the death listener with a MONITOR priority listener; all rewards are paid in
     * one go so a player with five contracts gets one message and one payout rather than five.</p>
     */
    public Payout settle(Player victim, Player killer) {
        if (!cfg().enabled || killer == null || killer.getUniqueId().equals(victim.getUniqueId())) {
            return new Payout(0, 0, List.of());
        }
        List<Bounty> settled = forTarget(victim.getUniqueId());
        if (settled.isEmpty()) {
            return new Payout(0, 0, List.of());
        }
        int total = 0;
        for (Bounty bounty : settled) {
            open.remove(bounty.id());
            total += bounty.rewardLevels();
        }
        killer.giveExpLevels(total);
        save();
        return new Payout(total, settled.size(), settled);
    }

    /** Admin removal. Returns the removed contract, or {@code null} if the id is unknown. */
    public Bounty cancel(UUID id) {
        Bounty removed = open.remove(id);
        if (removed != null) {
            save();
        }
        return removed;
    }

    /** Drops expired contracts, optionally refunding the placer. Called once a minute. */
    public int expire() {
        long now = System.currentTimeMillis();
        List<Bounty> dead = new ArrayList<>();
        for (Bounty bounty : open.values()) {
            if (bounty.isExpired(now)) {
                dead.add(bounty);
            }
        }
        for (Bounty bounty : dead) {
            open.remove(bounty.id());
            if (cfg().refundOnExpiry) {
                Player placer = Bukkit.getPlayer(bounty.placer());
                if (placer != null) {
                    placer.giveExpLevels(bounty.rewardLevels());
                    placer.sendMessage(dev.reliquary.util.Text.of(
                            "&7Your bounty on &f" + bounty.targetName() + " &7expired - &b"
                                    + bounty.rewardLevels() + " levels &7returned."));
                } else {
                    plugin.getLogger().info("Bounty on " + bounty.targetName() + " expired; placer "
                            + bounty.placerName() + " is offline so the " + bounty.rewardLevels()
                            + " levels were not refunded.");
                }
            }
        }
        if (!dead.isEmpty()) {
            save();
        }
        return dead.size();
    }

    // ------------------------------------------------------------------ persistence

    public void load() {
        open.clear();
        File file = file();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        List<Map<?, ?>> entries = yaml.getMapList("bounties");
        int skipped = 0;
        for (Map<?, ?> entry : entries) {
            try {
                Bounty bounty = new Bounty(
                        UUID.fromString(String.valueOf(entry.get("id"))),
                        UUID.fromString(String.valueOf(entry.get("target"))),
                        String.valueOf(entry.get("target-name")),
                        UUID.fromString(String.valueOf(entry.get("placer"))),
                        String.valueOf(entry.get("placer-name")),
                        ((Number) entry.get("reward-levels")).intValue(),
                        ((Number) entry.get("created-at")).longValue(),
                        ((Number) entry.get("expires-at")).longValue());
                open.put(bounty.id(), bounty);
            } catch (RuntimeException ex) {
                skipped++;
            }
        }
        if (skipped > 0) {
            plugin.getLogger().warning("bounties.yml: skipped " + skipped
                    + " unreadable entr" + (skipped == 1 ? "y" : "ies")
                    + " (edited by hand?). The readable ones were loaded.");
        }
        plugin.getLogger().info("Bounties loaded: " + open.size() + " open contract(s).");
    }

    /** Writes the board to disk atomically, so a crash mid-write cannot truncate it. */
    public void save() {
        File file = file();
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            plugin.getLogger().severe("Cannot create " + parent + " - bounties will not persist.");
            return;
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Bounty bounty : open.values()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", bounty.id().toString());
            entry.put("target", bounty.target().toString());
            entry.put("target-name", bounty.targetName());
            entry.put("placer", bounty.placer().toString());
            entry.put("placer-name", bounty.placerName());
            entry.put("reward-levels", bounty.rewardLevels());
            entry.put("created-at", bounty.createdAt());
            entry.put("expires-at", bounty.expiresAt());
            entries.add(entry);
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("bounties", entries);
        Path target = file.toPath();
        Path temp = file.toPath().resolveSibling(file.getName() + ".tmp");
        try {
            yaml.save(temp.toFile());
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save bounties.yml", ex);
        }
    }

    /** Re-reads the board from disk (used by {@code /reliquary reload}). */
    public void reload() {
        load();
    }

    /** Players who currently have a price on their head, for the tab completer. */
    public Set<String> knownTargets() {
        Set<String> names = new LinkedHashSet<>();
        for (Bounty bounty : open()) {
            names.add(bounty.targetName());
        }
        return names;
    }

    /** Resolves a name that may belong to an offline player, without blocking on a web lookup. */
    public OfflinePlayer resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline : null;
    }

    /** Debug helper: a one-line dump of the whole board. */
    public String describe() {
        StringBuilder builder = new StringBuilder("bounties=" + open.size());
        for (Bounty bounty : open()) {
            builder.append(" | ").append(bounty.targetName()).append(':').append(bounty.rewardLevels())
                    .append(" by ").append(bounty.placerName());
        }
        return builder.toString();
    }
}
