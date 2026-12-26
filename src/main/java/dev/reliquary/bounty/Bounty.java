package dev.reliquary.bounty;

import java.util.UUID;

/**
 * One open contract: somebody paid levels for this player's head.
 *
 * <p>Immutable on purpose. A bounty's reward never changes after it is placed - the only mutations
 * are removal when it is claimed, cancelled or expires - so there is no way for a reward to be
 * duplicated by a concurrent edit.</p>
 *
 * @param id           unique contract id, used by {@code /bounty cancel}
 * @param target       the hunted player
 * @param targetName   their name when the bounty was placed (survives a rename)
 * @param placer       who put the levels up
 * @param placerName   their name when the bounty was placed
 * @param rewardLevels experience levels paid out to the killer
 * @param createdAt    epoch millis
 * @param expiresAt    epoch millis, or {@code 0} for "never expires"
 */
public record Bounty(UUID id, UUID target, String targetName, UUID placer, String placerName,
                     int rewardLevels, long createdAt, long expiresAt) {

    public boolean isExpired(long now) {
        return expiresAt > 0L && now >= expiresAt;
    }

    public boolean targets(UUID player) {
        return target.equals(player);
    }

    public long remainingMillis(long now) {
        return expiresAt <= 0L ? -1L : Math.max(0L, expiresAt - now);
    }
}
