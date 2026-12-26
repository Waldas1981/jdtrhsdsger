package dev.reliquary.item.impl;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.CustomItemSpec;
import dev.reliquary.item.ItemKeys;
import dev.reliquary.item.ReliquaryItem;
import dev.reliquary.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A data-driven Reliquary item: everything about it comes from {@link CustomItemSpec}.
 *
 * <p>Identity is the item's {@code reliquary:id} tag, exactly like the hammer, so a renamed diamond
 * sword cannot imitate one and a real one keeps working whatever a player calls it.</p>
 */
public final class GenericItem implements ReliquaryItem {

    private final ReliquaryPlugin plugin;
    private final CustomItemSpec spec;

    public GenericItem(ReliquaryPlugin plugin, CustomItemSpec spec) {
        this.plugin = plugin;
        this.spec = spec;
    }

    public CustomItemSpec spec() {
        return spec;
    }

    @Override
    public String id() {
        return spec.id();
    }

    @Override
    public ItemStack create(UUID owner) {
        Material material = spec.material() == null ? Material.IRON_SWORD : spec.material();
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            plugin.getLogger().warning("No ItemMeta for " + material + " (item " + spec.id() + ")");
            return stack;
        }

        meta.displayName(Text.of(spec.name()));
        List<Component> lore = new ArrayList<>();
        for (String line : spec.lore()) {
            lore.add(Text.of(line));
        }
        meta.lore(lore);
        meta.setRarity(spec.rarity());
        meta.setEnchantmentGlintOverride(spec.rarity() == org.bukkit.inventory.ItemRarity.EPIC);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        // An empty model means "no pack": leave item_model off so the client shows the vanilla item
        // instead of the missing-model texture.
        if (spec.model() != null && !spec.model().isBlank()) {
            NamespacedKey model = NamespacedKey.fromString(spec.model());
            if (model == null) {
                plugin.getLogger().warning("Item " + spec.id() + " has an invalid model id '"
                        + spec.model() + "' - falling back to the vanilla look.");
            } else {
                meta.setItemModel(model);
            }
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(ItemKeys.ID, PersistentDataType.STRING, spec.id());
        if (owner != null) {
            pdc.set(ItemKeys.OWNER, PersistentDataType.STRING, owner.toString());
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
