package dev.reliquary.item;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/** Read/write helpers for the item data. All of them are null-safe on empty ItemStacks. */
public final class ItemTags {

    private ItemTags() {
    }

    public static String id(ItemStack stack) {
        return string(stack, ItemKeys.ID);
    }

    public static boolean is(ItemStack stack, String id) {
        return stack != null && id.equals(id(stack));
    }

    public static String owner(ItemStack stack) {
        return string(stack, ItemKeys.OWNER);
    }

    public static UUID ownerId(ItemStack stack) {
        String raw = owner(stack);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static void setOwner(ItemStack stack, UUID owner) {
        write(stack, meta -> meta.getPersistentDataContainer()
                .set(ItemKeys.OWNER, PersistentDataType.STRING, owner == null ? "" : owner.toString()));
    }

    public static long claimableAt(ItemStack stack) {
        return value(stack, ItemKeys.CLAIMABLE_AT, PersistentDataType.LONG, 0L);
    }

    public static void setClaimableAt(ItemStack stack, long epochMillis) {
        write(stack, meta -> meta.getPersistentDataContainer()
                .set(ItemKeys.CLAIMABLE_AT, PersistentDataType.LONG, epochMillis));
    }

    public static int charges(ItemStack stack) {
        return value(stack, ItemKeys.CHARGES, PersistentDataType.INTEGER, 0);
    }

    public static void setCharges(ItemStack stack, int charges) {
        write(stack, meta -> meta.getPersistentDataContainer()
                .set(ItemKeys.CHARGES, PersistentDataType.INTEGER, charges));
    }

    public static long chargedAt(ItemStack stack) {
        return value(stack, ItemKeys.CHARGED_AT, PersistentDataType.LONG, 0L);
    }

    public static void setChargedAt(ItemStack stack, long epochMillis) {
        write(stack, meta -> meta.getPersistentDataContainer()
                .set(ItemKeys.CHARGED_AT, PersistentDataType.LONG, epochMillis));
    }

    public static long getLong(ItemStack stack, NamespacedKey key) {
        return value(stack, key, PersistentDataType.LONG, 0L);
    }

    public static void setLong(ItemStack stack, NamespacedKey key, long value) {
        write(stack, meta -> meta.getPersistentDataContainer().set(key, PersistentDataType.LONG, value));
    }

    private static String string(ItemStack stack, NamespacedKey key) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        String value = meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        return value == null || value.isEmpty() ? null : value;
    }

    private static <T, Z> Z value(ItemStack stack, NamespacedKey key, PersistentDataType<T, Z> type, Z fallback) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return fallback;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return fallback;
        }
        Z value = meta.getPersistentDataContainer().get(key, type);
        return value == null ? fallback : value;
    }

    private static void write(ItemStack stack, java.util.function.Consumer<ItemMeta> mutation) {
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return;
        }
        mutation.accept(meta);
        stack.setItemMeta(meta);
    }

    /** Convenience for debug output. */
    public static String describe(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) {
            return "empty";
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack.getType() + " (no meta)";
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        return "type=" + stack.getType()
                + " id=" + id(stack)
                + " owner=" + owner(stack)
                + " charges=" + charges(stack)
                + " cd_throw=" + cooldownLeft(stack, "throw") + "ms"
                + " cd_stormcall=" + cooldownLeft(stack, "stormcall") + "ms"
                + " pdcKeys=" + pdc.getKeys().size();
    }

    private static long cooldownLeft(ItemStack stack, String ability) {
        long until = getLong(stack, ItemKeys.cooldown(ability));
        return Math.max(0L, until - System.currentTimeMillis());
    }
}
