package dev.reliquary.service;

import dev.reliquary.item.ItemKeys;
import dev.reliquary.item.ItemTags;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ability cooldowns that survive a relog.
 *
 * <p>Every cooldown is stored twice: in memory (fast path) and inside the item's
 * PersistentDataContainer (survives logout, server restart, and travels with the item if it is
 * traded). The effective expiry is the later of the two, so disconnecting cannot clear a cooldown
 * and a duplicated stack cannot dodge it either.</p>
 */
public final class CooldownService {

    private final Map<String, Long> memory = new ConcurrentHashMap<>();

    private static String key(UUID player, String ability) {
        return player + ":" + ability.toLowerCase(java.util.Locale.ROOT);
    }

    /** Milliseconds left on the cooldown, 0 when ready. */
    public long remainingMillis(Player player, ItemStack stack, String ability) {
        long now = System.currentTimeMillis();
        long fromItem = ItemTags.getLong(stack, ItemKeys.cooldown(ability));
        Long fromMemory = memory.get(key(player.getUniqueId(), ability));
        long until = Math.max(fromItem, fromMemory == null ? 0L : fromMemory);
        return Math.max(0L, until - now);
    }

    /** Starts a cooldown for the given ability on the item the player is holding. */
    public void start(Player player, ItemStack stack, String ability, long millis) {
        long until = System.currentTimeMillis() + millis;
        memory.put(key(player.getUniqueId(), ability), until);
        ItemTags.setLong(stack, ItemKeys.cooldown(ability), until);
        // the stack instance from getItemInMainHand is live in CraftBukkit, but writing it back is
        // explicit and guarantees the client sees the updated item data
        player.getInventory().setItemInMainHand(stack);
    }

    public void clear(UUID player) {
        memory.keySet().removeIf(entry -> entry.startsWith(player.toString()));
    }
}
