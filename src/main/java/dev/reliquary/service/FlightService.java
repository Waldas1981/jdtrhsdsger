package dev.reliquary.service;

import dev.reliquary.ReliquaryPlugin;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Temporary flight for the Skyward ability.
 *
 * <p>Grants real flight ({@code allowFlight} + {@code flying}) rather than levitation, because
 * levitation cannot be steered. It is always time-boxed and always taken back:</p>
 * <ul>
 *   <li>on expiry (a task, not a poll),</li>
 *   <li>on quit, death and plugin disable, so no player ever keeps flight they did not earn,</li>
 *   <li>creative and spectator players are left alone - their flight is not ours to revoke.</li>
 * </ul>
 */
public final class FlightService {

    private final ReliquaryPlugin plugin;
    /** Player -> the task that will take the flight back. */
    private final Map<UUID, BukkitTask> tasks = new ConcurrentHashMap<>();

    public FlightService(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    /** True when the flight this player has is ours (so revoking it is correct). */
    public boolean granted(UUID player) {
        return tasks.containsKey(player);
    }

    public void grant(Player player, long durationMs) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return; // already flies, and revoking later would be rude
        }
        cancel(player);
        player.setAllowFlight(true);
        player.setFlying(true);
        long ticks = Math.max(20L, durationMs / 50L);
        BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            tasks.remove(player.getUniqueId());
            revoke(player);
        }, ticks);
        tasks.put(player.getUniqueId(), task);
    }

    /** Takes the flight back if (and only if) we granted it. */
    public void revoke(Player player) {
        cancel(player);
        if (!player.isOnline()) {
            return;
        }
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            return;
        }
        player.setFlying(false);
        player.setAllowFlight(false);
    }

    /** Called on quit / death / disable. */
    public void revokeAll() {
        for (UUID uuid : tasks.keySet().toArray(new UUID[0])) {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null) {
                revoke(player);
            }
        }
        tasks.clear();
    }

    private void cancel(Player player) {
        BukkitTask existing = tasks.remove(player.getUniqueId());
        if (existing != null) {
            existing.cancel();
        }
    }
}
