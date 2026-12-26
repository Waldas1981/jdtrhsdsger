package dev.reliquary.item;

import org.bukkit.NamespacedKey;

/**
 * Every persistent key the plugin uses.
 *
 * <p>All item identity and state lives in the item's {@code PersistentDataContainer}, never in the
 * display name. A vanilla mace renamed to "Mjölnir" therefore does nothing at all, and a real
 * Mjölnir keeps working no matter what a player calls it.</p>
 */
public final class ItemKeys {

    /** Item id, e.g. "mjolnir". Absent on anything the plugin did not create. */
    public static final NamespacedKey ID = key("id");
    /** UUID of the player Mjölnir considers worthy. */
    public static final NamespacedKey OWNER = key("owner");
    /** Stormcharge stack, 0..hits-required. */
    public static final NamespacedKey CHARGES = key("charges");
    /** Epoch millis of the last charge gained, used for decay. */
    public static final NamespacedKey CHARGED_AT = key("charged_at");
    /** Epoch millis after which anybody may lift the item again. */
    public static final NamespacedKey CLAIMABLE_AT = key("claimable_at");

    private ItemKeys() {
    }

    /**
     * Cooldown key for one ability. Stored on the item, so logging out cannot reset it and the
     * cooldown travels with the item if it is traded.
     */
    public static NamespacedKey cooldown(String ability) {
        return key("cd_" + ability.toLowerCase(java.util.Locale.ROOT));
    }

    private static NamespacedKey key(String value) {
        NamespacedKey key = NamespacedKey.fromString("reliquary:" + value);
        if (key == null) {
            throw new IllegalStateException("Invalid namespaced key: reliquary:" + value);
        }
        return key;
    }
}
