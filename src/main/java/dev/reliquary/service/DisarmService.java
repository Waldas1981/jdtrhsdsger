package dev.reliquary.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The window after a throw in which the wielder cannot use abilities.
 *
 * <p>Deliberately memory-only and short-lived: a disarm is a combat state, not item data, so it
 * should not follow the item around or survive a restart.</p>
 */
public final class DisarmService {

    private final Map<UUID, Long> until = new ConcurrentHashMap<>();

    public void disarm(UUID player, long millis) {
        if (millis <= 0) {
            return;
        }
        until.put(player, System.currentTimeMillis() + millis);
    }

    public long remainingMillis(UUID player) {
        Long at = until.get(player);
        if (at == null) {
            return 0L;
        }
        long left = at - System.currentTimeMillis();
        if (left <= 0) {
            until.remove(player);
            return 0L;
        }
        return left;
    }

    public void clear(UUID player) {
        until.remove(player);
    }
}
