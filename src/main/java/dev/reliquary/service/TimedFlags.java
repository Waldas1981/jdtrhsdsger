package dev.reliquary.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short-lived per-player state: "this player is warded for 4 more seconds", "fall damage is off for
 * this dive", and so on.
 *
 * <p>Kept in one place so every timed effect has the same rules: it expires on its own (nobody has
 * to remember to clear it), and {@link #clear(UUID)} on quit/death wipes everything for that player
 * so a relog can never leave a stale ward or flight behind.</p>
 */
public final class TimedFlags {

    public static final String WARD = "ward";
    public static final String FALL_IMMUNITY = "fall-immunity";
    public static final String DASH_IMMUNITY = "dash-immunity";

    private final Map<UUID, Map<String, Long>> flags = new ConcurrentHashMap<>();

    public void set(UUID player, String flag, long millis) {
        if (millis <= 0) {
            return;
        }
        flags.computeIfAbsent(player, key -> new ConcurrentHashMap<>())
                .put(flag, System.currentTimeMillis() + millis);
    }

    public boolean active(UUID player, String flag) {
        Map<String, Long> mine = flags.get(player);
        if (mine == null) {
            return false;
        }
        Long until = mine.get(flag);
        if (until == null) {
            return false;
        }
        if (until <= System.currentTimeMillis()) {
            mine.remove(flag);
            return false;
        }
        return true;
    }

    public long remainingMillis(UUID player, String flag) {
        Map<String, Long> mine = flags.get(player);
        if (mine == null) {
            return 0L;
        }
        Long until = mine.get(flag);
        long left = until == null ? 0L : until - System.currentTimeMillis();
        return Math.max(0L, left);
    }

    /** Drops every flag for one player (quit, death, world change). */
    public void clear(UUID player) {
        flags.remove(player);
    }

    /** Drops one flag from everybody, used when the ability behind it is disabled on reload. */
    public void clearFlag(String flag) {
        for (Map<String, Long> mine : flags.values()) {
            mine.remove(flag);
        }
    }
}
