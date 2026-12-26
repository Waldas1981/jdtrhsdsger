package dev.reliquary.item;

import org.bukkit.Material;
import org.bukkit.inventory.ItemRarity;

import java.util.List;
import java.util.Locale;

/**
 * One row of {@code items.yml}: everything needed to build an item, in data rather than in a class.
 *
 * <p>The hammer is a class because it has ten bespoke abilities and a worthiness rule. The other
 * sixty items in the set are <em>data</em>: an archetype shape, an aspect palette and a handful of
 * numbers. Writing sixty classes for them would mean sixty places to fix a bug and sixty chances for
 * the numbers to disagree with the config; one record plus one loader means the whole set is
 * balanceable by editing a text file.</p>
 */
public record CustomItemSpec(String id,
                             Material material,
                             String name,
                             List<String> lore,
                             String model,
                             ItemRarity rarity,
                             String ability,
                             double damage,
                             double radius,
                             long cooldownMs,
                             double damageBonus) {

    /** The permission that gates this item's ability: {@code reliquary.item.<id>}. */
    public String permission() {
        return "reliquary.item." + id;
    }

    public boolean hasAbility() {
        return ability != null && !ability.isBlank() && !"none".equalsIgnoreCase(ability);
    }

    /** Parses a rarity leniently: a typo in the yml must not stop the item from loading. */
    public static ItemRarity rarityOf(String raw) {
        if (raw == null || raw.isBlank()) {
            return ItemRarity.COMMON;
        }
        try {
            return ItemRarity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return ItemRarity.COMMON;
        }
    }
}
