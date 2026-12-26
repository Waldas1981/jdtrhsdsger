package dev.reliquary.item;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** A custom item the plugin can build. Add new items by implementing this and registering them. */
public interface ReliquaryItem {

    /** Stable id stored in the item data, e.g. "mjolnir". */
    String id();

    /**
     * Builds a fresh instance of the item.
     *
     * @param owner the player the item belongs to, or {@code null} for an unclaimed item
     */
    ItemStack create(UUID owner);
}
