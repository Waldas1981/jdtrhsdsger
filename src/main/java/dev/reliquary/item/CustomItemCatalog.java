package dev.reliquary.item;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.impl.GenericItem;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads {@code items.yml} (bundled in the jar, saved to the data folder on first run) and turns every
 * row into a registered {@link GenericItem}.
 *
 * <p>The file is copied out on first start so an admin can edit it, and re-read on {@code /reliquary
 * reload}. Nothing here is a placeholder: a row that cannot be parsed is reported with its id and
 * skipped, so one typo costs one item instead of the whole set.</p>
 */
public final class CustomItemCatalog {

    private static final String RESOURCE = "items.yml";

    private final ReliquaryPlugin plugin;
    private final Map<String, CustomItemSpec> specs = new LinkedHashMap<>();

    public CustomItemCatalog(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    /** Copies the bundled file out (if missing) and loads it. Returns how many items were registered. */
    public int load(ItemRegistry registry) {
        specs.clear();
        File file = ensureFile();
        if (file == null) {
            return 0;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("items");
        int loaded = 0;
        int skipped = 0;
        if (root == null) {
            plugin.getLogger().warning("items.yml has no 'items:' section - the custom item set is empty.");
            return 0;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection row = root.getConfigurationSection(id);
            if (row == null) {
                skipped++;
                continue;
            }
            CustomItemSpec spec = parse(id.toLowerCase(Locale.ROOT), row);
            if (spec == null) {
                skipped++;
                continue;
            }
            specs.put(spec.id(), spec);
            registry.register(new GenericItem(plugin, spec));
            loaded++;
        }
        plugin.getLogger().info("Custom item set: " + loaded + " item(s) loaded"
                + (skipped > 0 ? ", " + skipped + " skipped (see warnings)" : "") + " from " + file.getName());
        return loaded;
    }

    private CustomItemSpec parse(String id, ConfigurationSection row) {
        String materialName = row.getString("material", "IRON_SWORD");
        Material material;
        try {
            material = Material.valueOf(materialName.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("items.yml: " + id + " has unknown material '" + materialName
                    + "' - using IRON_SWORD.");
            material = Material.IRON_SWORD;
        }
        String name = row.getString("name", "&f" + id);
        List<String> lore = new ArrayList<>(row.getStringList("lore"));
        String model = row.getString("model", "");
        String ability = row.getString("ability", "none");
        String rarity = row.getString("rarity", "COMMON");
        double damage = row.getDouble("damage", 0.0D);
        double radius = row.getDouble("radius", 4.0D);
        long cooldown = row.getLong("cooldown-ms", 5_000L);
        double bonus = row.getDouble("damage-bonus", 0.0D);
        if (material.isAir() || !material.isItem()) {
            plugin.getLogger().warning("items.yml: " + id + " uses " + material + " which is not an item.");
            return null;
        }
        return new CustomItemSpec(id, material, name, lore, model,
                CustomItemSpec.rarityOf(rarity), ability, damage,
                Math.max(0.5D, Math.min(radius, 32.0D)),
                Math.max(250L, Math.min(cooldown, 300_000L)), bonus);
    }

    /** Copies the jar's items.yml out once so it can be edited, then returns the file to read. */
    private File ensureFile() {
        File file = new File(plugin.getDataFolder(), RESOURCE);
        if (file.isFile()) {
            return file;
        }
        if (!plugin.getDataFolder().isDirectory() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().severe("Cannot create " + plugin.getDataFolder() + " - the custom item set will be empty.");
            return null;
        }
        try (InputStream in = plugin.getResource(RESOURCE)) {
            if (in == null) {
                plugin.getLogger().severe(RESOURCE + " is missing from the jar - this build is broken.");
                return null;
            }
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not write " + RESOURCE + " to the data folder: " + ex.getMessage());
            return null;
        }
        return file;
    }

    public Map<String, CustomItemSpec> specs() {
        return Map.copyOf(specs);
    }

    public CustomItemSpec byId(String id) {
        return id == null ? null : specs.get(id.toLowerCase(Locale.ROOT));
    }

    /** Spec for an ItemStack built by this plugin, or {@code null} for anything else. */
    public CustomItemSpec of(org.bukkit.inventory.ItemStack stack) {
        String id = ItemTags.id(stack);
        return id == null ? null : byId(id);
    }

    public int size() {
        return specs.size();
    }
}
